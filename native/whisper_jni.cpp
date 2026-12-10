// JNI bridge for whisper.cpp: on-device speech-to-text.

#include "jni_common.h"
#include "jni_devices.h"
#include "whisper.h"

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <vector>

namespace {

struct WhisperHandle {
    whisper_context * ctx = nullptr;
    bool gpu = false;
    bool coreml = false;
    bool openvino = false;
    std::atomic<bool> abort{false};
};

struct CallbackData {
    JNIEnv * env = nullptr;
    jobject callback = nullptr;
    jmethodID on_progress = nullptr;
    jmethodID on_segment = nullptr;
    WhisperHandle * handle = nullptr;
    bool java_failed = false;
    bool words = false;  // report one "segment" per word, with token timestamps
};

// Reads raw 16-bit little-endian mono PCM at 16 kHz and converts to float [-1, 1].
bool read_pcm16(const std::string & path, std::vector<float> & out) {
    FILE * f = fopen(path.c_str(), "rb");
    if (!f) {
        return false;
    }
    std::vector<int16_t> buf(16000);
    size_t n;
    while ((n = fread(buf.data(), sizeof(int16_t), buf.size(), f)) > 0) {
        for (size_t i = 0; i < n; ++i) {
            out.push_back((float) buf[i] / 32768.0f);
        }
    }
    fclose(f);
    return true;
}

// Sends one piece of text to Kotlin. Returns false when the Java callback threw.
bool emit(CallbackData * cb, const std::string & text, int64_t t0_ms, int64_t t1_ms) {
    jbyteArray bytes = spraakie::to_bytes(cb->env, text);
    cb->env->CallVoidMethod(cb->callback, cb->on_segment, bytes, (jlong) t0_ms, (jlong) t1_ms);
    cb->env->DeleteLocalRef(bytes);
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionDescribe();
        cb->env->ExceptionClear();
        cb->java_failed = true;
        cb->handle->abort = true;
        return false;
    }
    return true;
}

// Splits a segment into words using token timestamps (for matching words to speakers).
// A token that starts with a space begins a new word; punctuation sticks to the previous word.
bool emit_words(CallbackData * cb, whisper_context * ctx, int segment) {
    const whisper_token eot = whisper_token_eot(ctx);
    std::string word;
    int64_t w0 = -1, w1 = -1;
    const int n_tokens = whisper_full_n_tokens(ctx, segment);
    for (int j = 0; j < n_tokens; ++j) {
        const whisper_token_data data = whisper_full_get_token_data(ctx, segment, j);
        if (data.id >= eot) continue;  // special and timestamp tokens
        const char * piece = whisper_full_get_token_text(ctx, segment, j);
        if (piece == nullptr || *piece == '\0') continue;
        if (piece[0] == ' ' && !word.empty()) {
            if (!emit(cb, word, w0 * 10, w1 * 10)) return false;
            word.clear();
            w0 = -1;
        }
        word += piece;
        if (w0 < 0) w0 = data.t0;
        w1 = std::max(data.t1, w0);
    }
    if (!word.empty()) return emit(cb, word, w0 * 10, w1 * 10);
    return true;
}

void on_new_segment(whisper_context * ctx, whisper_state * /*state*/, int n_new, void * user_data) {
    auto * cb = static_cast<CallbackData *>(user_data);
    if (cb->java_failed) return;
    const int n_segments = whisper_full_n_segments(ctx);
    for (int i = std::max(0, n_segments - n_new); i < n_segments; ++i) {
        if (cb->words) {
            if (!emit_words(cb, ctx, i)) return;
            continue;
        }
        const char * text = whisper_full_get_segment_text(ctx, i);
        const int64_t t0 = whisper_full_get_segment_t0(ctx, i) * 10; // centiseconds -> ms
        const int64_t t1 = whisper_full_get_segment_t1(ctx, i) * 10;
        if (!emit(cb, text ? text : "", t0, t1)) return;
    }
}

void on_progress(whisper_context * /*ctx*/, whisper_state * /*state*/, int progress, void * user_data) {
    auto * cb = static_cast<CallbackData *>(user_data);
    if (cb->java_failed) return;
    cb->env->CallVoidMethod(cb->callback, cb->on_progress, (jint) progress);
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionDescribe();
        cb->env->ExceptionClear();
        cb->java_failed = true;
        cb->handle->abort = true;
    }
}

bool on_encoder_begin(whisper_context * /*ctx*/, whisper_state * /*state*/, void * user_data) {
    auto * handle = static_cast<WhisperHandle *>(user_data);
    return !handle->abort.load();
}

// Called from compute threads: must not touch JNI.
bool should_abort(void * user_data) {
    auto * handle = static_cast<WhisperHandle *>(user_data);
    return handle->abort.load();
}

} // namespace

static whisper_context * init_context(const std::string & path, whisper_context_params & cparams) {
    whisper_context * ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    if (ctx == nullptr && cparams.use_gpu) {
        LOGW("whisper: could not load %s on the GPU, using the CPU", path.c_str());
        cparams.use_gpu = false;
        ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    }
    return ctx;
}

#ifdef SPRAAKIE_OPENVINO
// Sets up the OpenVINO encoder (Intel NPU) and encodes 30 seconds of silence, so the NPU compiles its
// program now and an encoder the NPU cannot run is found at load time. False: not usable.
static bool use_openvino_encoder(whisper_context * ctx, const std::string & encoder, const std::string & cache) {
    // SPRAAKIE_OPENVINO_ENCODER_DEVICE (tests only): another OpenVINO device, e.g. CPU.
    const char * test_device = std::getenv("SPRAAKIE_OPENVINO_ENCODER_DEVICE");
    if (!spraakie::openvino_npu() && test_device == nullptr) return false;
    const char * device = test_device != nullptr ? test_device : "NPU";
    const int n_mels = whisper_model_n_mels(ctx);
    spraakie::openvino_encoder_set_mels(n_mels);
    if (whisper_ctx_init_openvino_encoder(ctx, encoder.c_str(), device, cache.empty() ? nullptr : cache.c_str()) != 0) {
        return false;
    }
    spraakie::openvino_encoder_take_failed();
    std::vector<float> silence((size_t) n_mels * 3000, 0.0f);
    const bool ok = whisper_set_mel(ctx, silence.data(), 3000, n_mels) == 0 && whisper_encode(ctx, 0, 1) == 0 &&
                    !spraakie::openvino_encoder_take_failed();
    if (!ok) LOGW("whisper: the OpenVINO encoder %s does not run on %s", encoder.c_str(), device);
    return ok;
}
#endif

// openvino_encoder: the model's OpenVINO (ONNX) encoder for the Intel NPU, or null.
extern "C" JNIEXPORT jlong JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeLoad(JNIEnv * env, jobject /*thiz*/, jstring model_path, jboolean use_gpu,
                                                 jstring openvino_encoder, jstring openvino_cache) {
    const std::string path = spraakie::to_utf8(env, model_path);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.flash_attn = true;
    const int gpu = use_gpu ? spraakie::whisper_gpu_index() : -1;
    cparams.use_gpu = gpu >= 0;
    cparams.gpu_device = std::max(gpu, 0);
    if (cparams.use_gpu) spraakie::prepare_whisper_gpu(gpu);

    spraakie::take_coreml_loaded();
    whisper_context * ctx = init_context(path, cparams);
    if (ctx == nullptr) {
        LOGE("whisper: failed to load model %s", path.c_str());
        return 0;
    }
    auto * handle = new WhisperHandle();
    handle->coreml = spraakie::take_coreml_loaded();
#ifdef SPRAAKIE_OPENVINO
    if (openvino_encoder != nullptr) {
        const std::string encoder = spraakie::to_utf8(env, openvino_encoder);
        const std::string cache = openvino_cache != nullptr ? spraakie::to_utf8(env, openvino_cache) : "";
        handle->openvino = use_openvino_encoder(ctx, encoder, cache);
        if (!handle->openvino) {
            // The encoder stays attached to the context: start again without it.
            whisper_free(ctx);
            ctx = init_context(path, cparams);
            if (ctx == nullptr) {
                delete handle;
                return 0;
            }
        }
    }
#else
    (void) openvino_encoder;
    (void) openvino_cache;
#endif
    handle->ctx = ctx;
    handle->gpu = cparams.use_gpu;
    return reinterpret_cast<jlong>(handle);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeUsesOpenVino(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(ptr);
    return handle != nullptr && handle->openvino;
}

// Whether the OpenVINO encoder failed since the last call (whisper.cpp then has no valid audio encoding).
extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeTakeOpenVinoFailed(JNIEnv * /*env*/, jobject /*thiz*/) {
#ifdef SPRAAKIE_OPENVINO
    return spraakie::openvino_encoder_take_failed() ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeUsesCoreMl(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(ptr);
    return handle != nullptr && handle->coreml;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeUsesGpu(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(ptr);
    return handle != nullptr && handle->gpu;
}

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeFree(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(ptr);
    if (handle == nullptr) return;
    whisper_free(handle->ctx);
    delete handle;
}

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeAbort(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(ptr);
    if (handle != nullptr) {
        handle->abort = true;
    }
}

// Returns 0 on success, 1 when aborted, negative on error.
extern "C" JNIEXPORT jint JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeTranscribe(
        JNIEnv * env, jobject /*thiz*/,
        jlong ptr, jstring pcm_path, jstring language, jint n_threads, jboolean beam_search,
        jboolean word_timestamps, jobject callback) {
    auto * handle = reinterpret_cast<WhisperHandle *>(ptr);
    if (handle == nullptr || handle->ctx == nullptr) {
        return -1;
    }
    handle->abort = false;

    std::vector<float> samples;
    if (!read_pcm16(spraakie::to_utf8(env, pcm_path), samples)) {
        LOGE("whisper: cannot read audio");
        return -2;
    }
    if (samples.size() < 16000 / 4) {
        // Less than 250 ms of audio: nothing meaningful to transcribe.
        return 0;
    }

    const std::string lang = spraakie::to_utf8(env, language);

    jclass cb_class = env->GetObjectClass(callback);
    CallbackData cb;
    cb.env = env;
    cb.callback = callback;
    cb.on_progress = env->GetMethodID(cb_class, "onProgress", "(I)V");
    cb.on_segment = env->GetMethodID(cb_class, "onSegment", "([BJJ)V");
    cb.handle = handle;
    cb.words = word_timestamps;
    env->DeleteLocalRef(cb_class);
    if (cb.on_progress == nullptr || cb.on_segment == nullptr) {
        return -3;
    }

    whisper_full_params params = whisper_full_default_params(
            beam_search ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, (int) n_threads);
    params.language = lang.empty() ? "auto" : lang.c_str();
    params.detect_language = false;
    params.translate = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_special = false;
    params.print_timestamps = false;
    params.no_timestamps = false;
    params.suppress_blank = true;
    params.token_timestamps = word_timestamps;
    if (beam_search) {
        params.beam_search.beam_size = 5;
    }
    params.new_segment_callback = on_new_segment;
    params.new_segment_callback_user_data = &cb;
    params.progress_callback = on_progress;
    params.progress_callback_user_data = &cb;
    params.encoder_begin_callback = on_encoder_begin;
    params.encoder_begin_callback_user_data = handle;
    params.abort_callback = should_abort;
    params.abort_callback_user_data = handle;

    LOGI("whisper: transcribing %.1f s on the %s%s", samples.size() / 16000.0, handle->gpu ? "GPU" : "CPU",
         handle->openvino ? " + NPU encoder" : handle->coreml ? " + Neural Engine" : "");
    const int rc = whisper_full(handle->ctx, params, samples.data(), (int) samples.size());
    LOGI("whisper: done (%d)", rc);
    if (handle->abort.load()) {
        return cb.java_failed ? -4 : 1;
    }
    if (rc != 0) {
        LOGE("whisper_full failed: %d", rc);
        return -5;
    }
    return 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_WhisperNative_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(whisper_print_system_info());
}
