// String helpers shared by the JNI libraries (libspraakie and libspraakie-diarize).
#include "jni_common.h"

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

} // namespace spraakie
