#pragma once

#include <jni.h>
#include <android/log.h>
#include <string>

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

} // namespace spraakie
