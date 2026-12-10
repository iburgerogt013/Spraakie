// JNI bridge for llama.cpp: on-device text generation used for summaries.

#include "jni_common.h"
#include "jni_devices.h"
#include "gguf.h"
#include "llama.h"

#include <algorithm>
#include <atomic>
#include <string>
#include <vector>

namespace {

struct LlamaHandle {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    llama_batch_ext * batch = nullptr;
    int n_batch = 512;
    bool gpu = false;
    bool npu = false;
    std::atomic<bool> abort{false};
};

enum class Accel { CPU, GPU, NPU };

// Called from compute threads: must not touch JNI.
bool should_abort(void * user_data) {
    return static_cast<LlamaHandle *>(user_data)->abort.load();
}

std::vector<llama_token> tokenize(const llama_vocab * vocab, const std::string & text, bool add_special) {
    int n = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, add_special, true);
    if (n <= 0) {
        return {};
    }
    std::vector<llama_token> tokens((size_t) n);
    const int got = llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), tokens.data(), n, add_special, true);
    if (got < 0) {
        return {};
    }
    tokens.resize((size_t) got);
    return tokens;
}

std::string token_to_piece(const llama_vocab * vocab, llama_token token) {
    char buf[256];
    int n = llama_token_to_piece(vocab, token, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big((size_t) -n, '\0');
        n = llama_token_to_piece(vocab, token, big.data(), (int32_t) big.size(), 0, false);
        return n < 0 ? std::string() : big.substr(0, (size_t) n);
    }
    return std::string(buf, (size_t) n);
}

// Formats system + user message with the requested chat template.
// `tmpl_name` may be a built-in template name (e.g. "chatml", "gemma", "llama3");
// empty means "use the template embedded in the model".
bool format_prompt(const LlamaHandle * h, const std::string & tmpl_name,
                   const std::string & system, const std::string & user, std::string & out) {
    std::vector<llama_chat_message> msgs;
    if (!system.empty()) msgs.push_back({"system", system.c_str()});
    msgs.push_back({"user", user.c_str()});

    auto apply = [&](const char * tmpl) -> bool {
        std::vector<char> buf(system.size() * 2 + user.size() * 2 + 1024);
        int n = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        if (n > (int) buf.size()) {
            buf.resize((size_t) n);
            n = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        }
        if (n < 0) return false;
        out.assign(buf.data(), (size_t) n);
        return true;
    };

    if (!tmpl_name.empty() && apply(tmpl_name.c_str())) return true;
    const char * embedded = llama_model_chat_template(h->model, nullptr);
    if (embedded != nullptr && apply(embedded)) return true;
    LOGW("llama: chat template not recognised, falling back to chatml");
    return apply("chatml");
}

int decode(LlamaHandle * h, const llama_token * tokens, int n_tokens, llama_pos pos0, bool logits_last) {
    for (int start = 0; start < n_tokens; start += h->n_batch) {
        const int n = std::min(h->n_batch, n_tokens - start);
        llama_batch_ext_clear(h->batch);
        for (int i = 0; i < n; ++i) {
            const int32_t idx = llama_batch_ext_add_token(h->batch, 0, tokens[start + i]);
            if (idx < 0) return -100 + idx;
            const llama_pos pos = pos0 + start + i;
            llama_batch_ext_set_pos(h->batch, idx, &pos);
        }
        if (logits_last && start + n == n_tokens) {
            llama_batch_ext_set_output_logits(h->batch, n - 1, true);
        }
        const int rc = llama_process(h->ctx, LLAMA_PROCESS_TYPE_DECODE, h->batch);
        if (rc != 0) return rc;
        if (h->abort.load()) return 2;
    }
    return 0;
}

// Architectures whose layers the NPU driver's compiler cannot build (gated delta net, e.g. Qwen3.5;
// OpenVINO would need its 100 MB in-plugin compiler for them): these run on the GPU or the CPU.
bool npu_supports(const std::string & path) {
    gguf_init_params params{/* .no_alloc = */ true, /* .ctx = */ nullptr};
    gguf_context * g = gguf_init_from_file(path.c_str(), params);
    if (g == nullptr) return false;
    std::string arch;
    const int64_t key = gguf_find_key(g, "general.architecture");
    if (key >= 0 && gguf_get_kv_type(g, key) == GGUF_TYPE_STRING) arch = gguf_get_val_str(g, key);
    gguf_free(g);
    for (const char * unsupported : {"qwen35", "qwen35moe", "qwen3next"}) {
        if (arch == unsupported) {
            LOGI("llama: %s models do not run on the NPU", arch.c_str());
            return false;
        }
    }
    return true;
}

// Runs a short prompt and one generated token, so the NPU builds its programs now: a model the NPU
// cannot run fails here, at load time, instead of in the middle of a summary.
bool warm_up(LlamaHandle * h) {
    std::vector<llama_token> tokens = tokenize(h->vocab, "Hallo", true);
    if (tokens.empty()) return false;
    int rc = decode(h, tokens.data(), (int) tokens.size(), 0, false);
    if (rc == 0) {
        const llama_token next = tokens.back();
        rc = decode(h, &next, 1, (llama_pos) tokens.size(), false);
    }
    llama_memory_clear(llama_get_memory(h->ctx), true);
    if (rc != 0) LOGW("llama: the NPU could not run the model (code %d)", rc);
    return rc == 0;
}

void free_handle(LlamaHandle * h) {
    if (h == nullptr) return;
    if (h->batch) llama_batch_ext_free(h->batch);
    if (h->ctx) llama_free(h->ctx);
    if (h->model) llama_model_free(h->model);
    delete h;
}

} // namespace

// Loads the model and creates a context: all layers on the NPU or on the GPU(s), or entirely on the
// CPU. The devices are always named explicitly, so the GPU and the NPU are never mixed.
// Returns nullptr on failure.
static LlamaHandle * load(const std::string & path, int n_ctx, int n_threads, Accel accel) {
    llama_model_params mparams = llama_model_default_params();
    std::vector<ggml_backend_dev_t> devices;
    if (accel == Accel::NPU) devices.push_back(spraakie::npu_device());
    if (accel == Accel::GPU) devices = spraakie::gpu_devices();
    devices.push_back(nullptr);
    const bool use_gpu = accel != Accel::CPU;
    mparams.devices = devices.data(); // CPU: none, so nothing runs elsewhere, not even single operations
    mparams.n_gpu_layers = use_gpu ? -1 : 0; // all layers
    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    if (model == nullptr) return nullptr;

    auto * h = new LlamaHandle();
    h->model = model;
    h->vocab = llama_model_get_vocab(model);
    h->gpu = accel == Accel::GPU;
    h->npu = accel == Accel::NPU;

    const int trained = llama_model_n_ctx_train(model);
    const int ctx_size = trained > 0 ? std::min(n_ctx, trained) : n_ctx;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = (uint32_t) ctx_size;
    cparams.n_batch = (uint32_t) h->n_batch;
    cparams.n_ubatch = (uint32_t) h->n_batch;
    cparams.n_threads = std::max(1, n_threads);
    cparams.n_threads_batch = std::max(1, n_threads);
    if (!use_gpu) cparams.op_offload = false;
    h->ctx = llama_init_from_model(model, cparams);
    if (h->ctx == nullptr) {
        llama_model_free(model);
        delete h;
        return nullptr;
    }
    llama_set_abort_callback(h->ctx, should_abort, h);
    h->batch = llama_batch_ext_init(h->ctx);
    if (accel == Accel::NPU && !warm_up(h)) {
        free_handle(h);
        return nullptr;
    }
    return h;
}

extern "C" JNIEXPORT jlong JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeLoad(JNIEnv * env, jobject /*thiz*/, jstring model_path, jint n_ctx, jint n_threads,
                                               jboolean use_gpu, jboolean use_npu) {
    const std::string path = spraakie::to_utf8(env, model_path);
    LlamaHandle * h = nullptr;
    // NPU first, then GPU, then CPU: each step down when the previous one cannot load the model
    // (unsupported, or not enough memory).
    if (use_npu && spraakie::npu_device() != nullptr && npu_supports(path)) {
        h = load(path, (int) n_ctx, (int) n_threads, Accel::NPU);
        if (h == nullptr) LOGW("llama: could not load %s on the NPU", path.c_str());
    }
    if (h == nullptr && use_gpu && spraakie::gpu_available()) {
        h = load(path, (int) n_ctx, (int) n_threads, Accel::GPU);
        if (h == nullptr) LOGW("llama: could not load %s on the GPU", path.c_str());
    }
    if (h == nullptr) {
        h = load(path, (int) n_ctx, (int) n_threads, Accel::CPU);
    }
    if (h == nullptr) {
        LOGE("llama: failed to load model %s", path.c_str());
        return 0;
    }
    LOGI("llama: model loaded on the %s", h->npu ? "NPU" : h->gpu ? "GPU" : "CPU");
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeUsesGpu(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    return h != nullptr && h->gpu;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeUsesNpu(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    return h != nullptr && h->npu;
}

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeFree(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    free_handle(reinterpret_cast<LlamaHandle *>(ptr));
}

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeAbort(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    if (h != nullptr) h->abort = true;
}

extern "C" JNIEXPORT jint JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeContextSize(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    return h == nullptr ? 0 : (jint) llama_n_ctx(h->ctx);
}

extern "C" JNIEXPORT jint JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeCountTokens(JNIEnv * env, jobject /*thiz*/, jlong ptr, jstring text) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    if (h == nullptr) return -1;
    return (jint) tokenize(h->vocab, spraakie::to_utf8(env, text), false).size();
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeDescription(JNIEnv * env, jobject /*thiz*/, jlong ptr) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    if (h == nullptr) return env->NewStringUTF("");
    char buf[256];
    llama_model_desc(h->model, buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

// Generates a reply. Tokens are streamed to callback.onToken(byte[]) as complete UTF-8 chunks.
// Returns 0 on success, 1 when aborted, 3 when the prompt does not fit, negative on error.
extern "C" JNIEXPORT jint JNICALL
Java_nl_spraakie_engine_LlamaNative_nativeGenerate(
        JNIEnv * env, jobject /*thiz*/, jlong ptr,
        jstring j_system, jstring j_user, jstring j_template, jstring j_assistant_prefix,
        jint max_tokens, jfloat temperature, jobject callback) {
    auto * h = reinterpret_cast<LlamaHandle *>(ptr);
    if (h == nullptr) return -1;
    h->abort = false;

    jclass cb_class = env->GetObjectClass(callback);
    jmethodID on_token = env->GetMethodID(cb_class, "onToken", "([B)V");
    env->DeleteLocalRef(cb_class);
    if (on_token == nullptr) return -2;

    std::string prompt;
    if (!format_prompt(h, spraakie::to_utf8(env, j_template), spraakie::to_utf8(env, j_system),
                       spraakie::to_utf8(env, j_user), prompt)) {
        return -3;
    }
    prompt += spraakie::to_utf8(env, j_assistant_prefix);

    const std::vector<llama_token> tokens = tokenize(h->vocab, prompt, true);
    const int n_ctx = (int) llama_n_ctx(h->ctx);
    if (tokens.empty()) return -4;
    if ((int) tokens.size() + max_tokens > n_ctx) {
        LOGW("llama: prompt (%zu tokens) + %d does not fit in context %d", tokens.size(), (int) max_tokens, n_ctx);
        return 3;
    }

    llama_memory_clear(llama_get_memory(h->ctx), true);

    LOGI("llama: generating from %zu tokens on the %s", tokens.size(), h->npu ? "NPU" : h->gpu ? "GPU" : "CPU");
    int rc = decode(h, tokens.data(), (int) tokens.size(), 0, true);
    if (h->abort.load()) return 1;
    if (rc != 0) {
        LOGE("llama: prompt decode failed: %d", rc);
        return -5;
    }

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(h->vocab), 64, 1.1f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string pending;
    llama_pos pos = (llama_pos) tokens.size();
    int result = 0;
    for (int i = 0; i < max_tokens; ++i) {
        if (h->abort.load()) { result = 1; break; }

        llama_token tok = llama_sampler_sample(smpl, h->ctx, -1);
        if (llama_vocab_is_eog(h->vocab, tok)) break;

        pending += token_to_piece(h->vocab, tok);
        const size_t ready = spraakie::complete_utf8_prefix(pending);
        if (ready > 0) {
            jbyteArray bytes = spraakie::to_bytes(env, pending.substr(0, ready));
            env->CallVoidMethod(callback, on_token, bytes);
            env->DeleteLocalRef(bytes);
            pending.erase(0, ready);
            if (env->ExceptionCheck()) {
                env->ExceptionDescribe();
                env->ExceptionClear();
                result = -6;
                break;
            }
        }

        if (pos + 1 >= n_ctx) break;
        rc = decode(h, &tok, 1, pos, true);
        pos += 1;
        if (h->abort.load()) { result = 1; break; }
        if (rc != 0) {
            LOGE("llama: decode failed: %d", rc);
            result = -7;
            break;
        }
    }
    llama_sampler_free(smpl);
    return result;
}
