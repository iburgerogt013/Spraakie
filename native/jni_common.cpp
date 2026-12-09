#include "jni_common.h"

#include "ggml.h"
#include "ggml-backend.h"
#include "llama.h"
#include "whisper.h"

#include <atomic>

namespace spraakie {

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
