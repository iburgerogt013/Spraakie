#include "jni_common.h"

#include "ggml.h"
#include "ggml-backend.h"
#include "llama.h"
#include "whisper.h"

#include <atomic>

namespace spraakie {

std::string to_utf8(JNIEnv * env, jstring str) {
    if (str == nullptr) {
        return {};
    }
    jclass string_class = env->GetObjectClass(str);
    jmethodID get_bytes = env->GetMethodID(string_class, "getBytes", "(Ljava/lang/String;)[B");
    jstring charset = env->NewStringUTF("UTF-8");
    auto bytes = (jbyteArray) env->CallObjectMethod(str, get_bytes, charset);
    env->DeleteLocalRef(charset);
    env->DeleteLocalRef(string_class);
    if (bytes == nullptr) {
        return {};
    }
    const jsize len = env->GetArrayLength(bytes);
    std::string out((size_t) len, '\0');
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte *>(out.data()));
    env->DeleteLocalRef(bytes);
    return out;
}

jbyteArray to_bytes(JNIEnv * env, const std::string & s) {
    jbyteArray arr = env->NewByteArray((jsize) s.size());
    if (arr != nullptr && !s.empty()) {
        env->SetByteArrayRegion(arr, 0, (jsize) s.size(), reinterpret_cast<const jbyte *>(s.data()));
    }
    return arr;
}

size_t complete_utf8_prefix(const std::string & s) {
    const size_t n = s.size();
    // Look back at most 3 bytes for the start of a multi-byte sequence.
    for (size_t back = 1; back <= 4 && back <= n; ++back) {
        const auto c = (unsigned char) s[n - back];
        if ((c & 0xC0) == 0x80) {
            continue; // continuation byte, keep looking for the lead byte
        }
        size_t need = 1;
        if ((c & 0xE0) == 0xC0) need = 2;
        else if ((c & 0xF0) == 0xE0) need = 3;
        else if ((c & 0xF8) == 0xF0) need = 4;
        return back >= need ? n : n - back;
    }
    return n;
}

static void android_log_callback(ggml_log_level level, const char * text, void * /*user_data*/) {
    int prio = ANDROID_LOG_DEBUG;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR: prio = ANDROID_LOG_ERROR; break;
        case GGML_LOG_LEVEL_WARN:  prio = ANDROID_LOG_WARN;  break;
        case GGML_LOG_LEVEL_INFO:  prio = ANDROID_LOG_INFO;  break;
        default: break;
    }
    if (prio >= ANDROID_LOG_INFO) {
        __android_log_print(prio, SPRAAKIE_TAG, "%s", text);
    }
}

} // namespace spraakie

static std::atomic<bool> g_initialized{false};

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeInit(JNIEnv * env, jobject /*thiz*/, jstring native_lib_dir) {
    if (g_initialized.exchange(true)) {
        return;
    }
    llama_log_set(spraakie::android_log_callback, nullptr);
    whisper_log_set(spraakie::android_log_callback, nullptr);

    const std::string dir = spraakie::to_utf8(env, native_lib_dir);
    LOGI("Loading ggml backends from %s", dir.c_str());
    ggml_backend_load_all_from_path(dir.c_str());
    llama_backend_init();

    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        LOGI("ggml device %zu: %s (%s)", i, ggml_backend_dev_name(dev), ggml_backend_dev_description(dev));
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(llama_print_system_info());
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeLlamaVersion(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(SPRAAKIE_LLAMA_VERSION);
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeWhisperVersion(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(SPRAAKIE_WHISPER_VERSION);
}
