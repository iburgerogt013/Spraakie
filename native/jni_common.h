#pragma once

#include <jni.h>
#include <string>
#include <vector>

#include "ggml-backend.h"

#ifdef __ANDROID__
#include <android/log.h>
#else
// Desktop (Windows, Linux, macOS): log to stderr with the same macros and priorities.
#include <cstdio>
enum { ANDROID_LOG_DEBUG = 3, ANDROID_LOG_INFO = 4, ANDROID_LOG_WARN = 5, ANDROID_LOG_ERROR = 6 };
#define __android_log_print(prio, tag, ...) \
    (std::fprintf(stderr, "[%s] ", tag), std::fprintf(stderr, __VA_ARGS__), std::fputc('\n', stderr), 0)
#endif

#define SPRAAKIE_TAG "SpraakieNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  SPRAAKIE_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  SPRAAKIE_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, SPRAAKIE_TAG, __VA_ARGS__)

namespace spraakie {

// Converts a Java string to UTF-8 (handles characters outside the BMP correctly).
std::string to_utf8(JNIEnv * env, jstring str);

// Creates a Java byte[] with the given bytes; Kotlin decodes it as UTF-8.
jbyteArray to_bytes(JNIEnv * env, const std::string & s);

// Length of the longest prefix of `s` that does not end in an incomplete UTF-8 sequence.
size_t complete_utf8_prefix(const std::string & s);

// The GPUs llama should use (as llama.cpp picks by default, without the NPU); empty when none.
std::vector<ggml_backend_dev_t> gpu_devices();

// The NPU (Hexagon on Snapdragon phones) when it was loaded and a session on it opens; else nullptr.
ggml_backend_dev_t npu_device();

// True when nativeInit loaded the GPU backends (acceleration not switched off) and found a GPU.
bool gpu_available();

// Index of the GPU whisper should use, counted over GPU + integrated GPU devices as whisper does:
// the first dedicated GPU if there is one, else the first integrated GPU. -1 when there is none.
int whisper_gpu_index();

// True when whisper loaded a Core ML encoder (Neural Engine) since the last call; resets the flag.
bool take_coreml_loaded();

} // namespace spraakie
