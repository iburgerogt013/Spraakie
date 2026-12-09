// Desktop audio file decoding to the app's format: 16 kHz, mono, 16-bit little-endian PCM.
//
// 1. miniaudio (MIT-0/public domain): WAV, MP3, FLAC and Ogg Vorbis on every OS; it downmixes and
//    resamples itself.
// 2. The operating system's own decoders for everything else, notably m4a/AAC (voice memos):
//    Media Foundation on Windows, ExtAudioFile (AudioToolbox) on macOS.
// Linux has no system decoder; the Kotlin side then tries ffmpeg if it is installed.
//
// Android uses MediaCodec instead and does not build this file.

// System headers first: miniaudio includes <windows.h> itself, and stb_vorbis leaves short macros
// (such as R) behind that would break the Media Foundation headers.
#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <mferror.h>
#endif

#ifdef __APPLE__
#include <AudioToolbox/AudioToolbox.h>
#include <CoreFoundation/CoreFoundation.h>
#endif

#include "jni_common.h"

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

#define STB_VORBIS_HEADER_ONLY
#include "extras/stb_vorbis.c"
#define MA_NO_DEVICE_IO
#define MA_NO_ENCODING
#define MA_NO_ENGINE
#define MA_NO_NODE_GRAPH
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_GENERATION
#define MINIAUDIO_IMPLEMENTATION
#include "miniaudio.h"
#undef STB_VORBIS_HEADER_ONLY
#include "extras/stb_vorbis.c"


namespace {

constexpr int kRate = 16000;

enum Result { OK = 0, UNSUPPORTED = 1, IO_ERROR = 2, CANCELLED = 3 };

struct Progress {
    JNIEnv * env;
    jobject callback;
    jmethodID method;
    float last = -1.0f;

    // Returns false when the user cancelled (or Java threw).
    bool report(float fraction) {
        if (fraction - last < 0.01f && fraction < 1.0f) return true;
        last = fraction;
        const jboolean keep = env->CallBooleanMethod(callback, method, (jfloat) fraction);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return keep == JNI_TRUE;
    }
};

#ifdef _WIN32
std::wstring to_wide(JNIEnv * env, jstring s) {
    const jchar * chars = env->GetStringChars(s, nullptr);
    std::wstring out(reinterpret_cast<const wchar_t *>(chars), env->GetStringLength(s));
    env->ReleaseStringChars(s, chars);
    return out;
}
#endif

FILE * open_output(JNIEnv * env, jstring path) {
#ifdef _WIN32
    return _wfopen(to_wide(env, path).c_str(), L"wb");
#else
    return std::fopen(spraakie::to_utf8(env, path).c_str(), "wb");
#endif
}

// Streaming linear resampler + downmix for the system decoders (miniaudio converts by itself).
struct Converter {
    int rate;
    int channels;
    double pos = 0.0;
    float prev = 0.0f;
    bool has_prev = false;
    std::vector<int16_t> out;

    void push(const int16_t * interleaved, size_t frames) {
        std::vector<float> mono(frames);
        for (size_t f = 0; f < frames; ++f) {
            int acc = 0;
            for (int c = 0; c < channels; ++c) acc += interleaved[f * channels + c];
            mono[f] = (float) acc / (float) channels;
        }
        if (rate == kRate) {
            for (float v : mono) out.push_back((int16_t) v);
            return;
        }
        const double step = (double) rate / kRate;
        const size_t offset = has_prev ? 1 : 0;
        const size_t length = frames + offset;
        auto sample = [&](size_t i) { return (offset == 1 && i == 0) ? prev : mono[i - offset]; };
        while (pos + 1 < (double) length) {
            const size_t i = (size_t) pos;
            const float frac = (float) (pos - (double) i);
            const float v = sample(i) * (1 - frac) + sample(i + 1) * frac;
            out.push_back((int16_t) std::max(-32768.0f, std::min(32767.0f, v)));
            pos += step;
        }
        pos -= (double) (length - 1);
        if (frames > 0) {
            prev = mono[frames - 1];
            has_prev = true;
        }
    }

    bool flush_to(FILE * f) {
        const bool ok = out.empty() || std::fwrite(out.data(), sizeof(int16_t), out.size(), f) == out.size();
        out.clear();
        return ok;
    }
};

int decode_miniaudio(JNIEnv * env, jstring in, FILE * out, Progress & progress) {
    ma_decoder_config config = ma_decoder_config_init(ma_format_s16, 1, kRate);
    ma_decoder decoder;
#ifdef _WIN32
    const ma_result opened = ma_decoder_init_file_w(to_wide(env, in).c_str(), &config, &decoder);
#else
    const ma_result opened = ma_decoder_init_file(spraakie::to_utf8(env, in).c_str(), &config, &decoder);
#endif
    if (opened != MA_SUCCESS) return UNSUPPORTED;

    ma_uint64 total = 0;
    ma_decoder_get_length_in_pcm_frames(&decoder, &total); // 0 when unknown (e.g. Vorbis)
    std::vector<int16_t> buffer(kRate / 2);
    ma_uint64 done = 0;
    int result = OK;
    while (true) {
        ma_uint64 read = 0;
        const ma_result r = ma_decoder_read_pcm_frames(&decoder, buffer.data(), buffer.size(), &read);
        if (read > 0 && std::fwrite(buffer.data(), sizeof(int16_t), (size_t) read, out) != read) {
            result = IO_ERROR;
            break;
        }
        done += read;
        if (total > 0 && !progress.report((float) done / (float) total)) {
            result = CANCELLED;
            break;
        }
        if (r != MA_SUCCESS || read == 0) break; // MA_AT_END or an error after partial data
    }
    ma_decoder_uninit(&decoder);
    return result;
}

#ifdef _WIN32
int decode_media_foundation(JNIEnv * env, jstring in, FILE * out, Progress & progress) {
    const HRESULT com = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    if (FAILED(MFStartup(MF_VERSION, MFSTARTUP_LITE))) {
        if (SUCCEEDED(com)) CoUninitialize();
        return UNSUPPORTED;
    }
    int result = UNSUPPORTED;
    IMFSourceReader * reader = nullptr;
    IMFMediaType * partial = nullptr;
    IMFMediaType * actual = nullptr;
    const std::wstring path = to_wide(env, in);
    do {
        if (FAILED(MFCreateSourceReaderFromURL(path.c_str(), nullptr, &reader))) break;
        reader->SetStreamSelection((DWORD) MF_SOURCE_READER_ALL_STREAMS, FALSE);
        reader->SetStreamSelection((DWORD) MF_SOURCE_READER_FIRST_AUDIO_STREAM, TRUE);
        if (FAILED(MFCreateMediaType(&partial))) break;
        partial->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Audio);
        partial->SetGUID(MF_MT_SUBTYPE, MFAudioFormat_PCM);
        partial->SetUINT32(MF_MT_AUDIO_BITS_PER_SAMPLE, 16);
        if (FAILED(reader->SetCurrentMediaType((DWORD) MF_SOURCE_READER_FIRST_AUDIO_STREAM, nullptr, partial))) break;
        if (FAILED(reader->GetCurrentMediaType((DWORD) MF_SOURCE_READER_FIRST_AUDIO_STREAM, &actual))) break;
        UINT32 rate = 0, channels = 0;
        actual->GetUINT32(MF_MT_AUDIO_SAMPLES_PER_SECOND, &rate);
        actual->GetUINT32(MF_MT_AUDIO_NUM_CHANNELS, &channels);
        if (rate == 0 || channels == 0) break;

        LONGLONG duration = 0; // 100 ns units
        PROPVARIANT var;
        PropVariantInit(&var);
        if (SUCCEEDED(reader->GetPresentationAttribute((DWORD) MF_SOURCE_READER_MEDIASOURCE, MF_PD_DURATION, &var))) {
            duration = (LONGLONG) var.uhVal.QuadPart;
        }
        PropVariantClear(&var);

        Converter conv{(int) rate, (int) channels};
        result = OK;
        while (true) {
            DWORD flags = 0;
            LONGLONG timestamp = 0;
            IMFSample * sample = nullptr;
            if (FAILED(reader->ReadSample((DWORD) MF_SOURCE_READER_FIRST_AUDIO_STREAM, 0, nullptr, &flags, &timestamp, &sample))) {
                result = UNSUPPORTED;
                break;
            }
            if (sample) {
                IMFMediaBuffer * buffer = nullptr;
                if (SUCCEEDED(sample->ConvertToContiguousBuffer(&buffer))) {
                    BYTE * data = nullptr;
                    DWORD length = 0;
                    if (SUCCEEDED(buffer->Lock(&data, nullptr, &length))) {
                        conv.push(reinterpret_cast<const int16_t *>(data), length / (2 * channels));
                        buffer->Unlock();
                    }
                    buffer->Release();
                }
                sample->Release();
                if (!conv.flush_to(out)) {
                    result = IO_ERROR;
                    break;
                }
                if (duration > 0 && !progress.report((float) timestamp / (float) duration)) {
                    result = CANCELLED;
                    break;
                }
            }
            if (flags & MF_SOURCE_READERF_ENDOFSTREAM) break;
        }
    } while (false);
    if (actual) actual->Release();
    if (partial) partial->Release();
    if (reader) reader->Release();
    MFShutdown();
    if (SUCCEEDED(com)) CoUninitialize();
    return result;
}
#endif

#ifdef __APPLE__
int decode_audio_toolbox(JNIEnv * env, jstring in, FILE * out, Progress & progress) {
    const std::string path = spraakie::to_utf8(env, in);
    CFURLRef url = CFURLCreateFromFileSystemRepresentation(
        nullptr, reinterpret_cast<const UInt8 *>(path.c_str()), (CFIndex) path.size(), false);
    if (!url) return UNSUPPORTED;
    ExtAudioFileRef file = nullptr;
    const OSStatus opened = ExtAudioFileOpenURL(url, &file);
    CFRelease(url);
    if (opened != noErr || !file) return UNSUPPORTED;

    // ExtAudioFile converts to the client format itself (including resampling).
    AudioStreamBasicDescription client = {};
    client.mSampleRate = kRate;
    client.mFormatID = kAudioFormatLinearPCM;
    client.mFormatFlags = kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked;
    client.mBytesPerPacket = 2;
    client.mFramesPerPacket = 1;
    client.mBytesPerFrame = 2;
    client.mChannelsPerFrame = 1;
    client.mBitsPerChannel = 16;
    if (ExtAudioFileSetProperty(file, kExtAudioFileProperty_ClientDataFormat, sizeof(client), &client) != noErr) {
        ExtAudioFileDispose(file);
        return UNSUPPORTED;
    }
    SInt64 fileFrames = 0;
    UInt32 size = sizeof(fileFrames);
    ExtAudioFileGetProperty(file, kExtAudioFileProperty_FileLengthFrames, &size, &fileFrames);
    AudioStreamBasicDescription fileFormat = {};
    size = sizeof(fileFormat);
    ExtAudioFileGetProperty(file, kExtAudioFileProperty_FileDataFormat, &size, &fileFormat);
    const double expected = fileFormat.mSampleRate > 0 ? (double) fileFrames * kRate / fileFormat.mSampleRate : 0.0;

    std::vector<int16_t> buffer(kRate / 2);
    double done = 0;
    int result = OK;
    while (true) {
        AudioBufferList list;
        list.mNumberBuffers = 1;
        list.mBuffers[0].mNumberChannels = 1;
        list.mBuffers[0].mDataByteSize = (UInt32) (buffer.size() * sizeof(int16_t));
        list.mBuffers[0].mData = buffer.data();
        UInt32 frames = (UInt32) buffer.size();
        if (ExtAudioFileRead(file, &frames, &list) != noErr) {
            result = UNSUPPORTED;
            break;
        }
        if (frames == 0) break;
        if (std::fwrite(buffer.data(), sizeof(int16_t), frames, out) != frames) {
            result = IO_ERROR;
            break;
        }
        done += frames;
        if (expected > 0 && !progress.report((float) std::min(1.0, done / expected))) {
            result = CANCELLED;
            break;
        }
    }
    ExtAudioFileDispose(file);
    return result;
}
#endif

} // namespace

/**
 * Decodes [input] into [output] (16 kHz mono PCM16). Returns 0 ok, 1 unsupported format,
 * 2 I/O error, 3 cancelled. callback.onProgress(fraction) returns false to cancel.
 */
extern "C" JNIEXPORT jint JNICALL
Java_nl_spraakie_audio_NativeAudioDecoder_nativeDecode(
        JNIEnv * env, jobject /*thiz*/, jstring input, jstring output, jobject callback) {
    jclass cls = env->GetObjectClass(callback);
    Progress progress{env, callback, env->GetMethodID(cls, "onProgress", "(F)Z")};
    env->DeleteLocalRef(cls);
    if (!progress.method) return IO_ERROR;

    FILE * out = open_output(env, output);
    if (!out) return IO_ERROR;
    int result = decode_miniaudio(env, input, out, progress);
#ifdef _WIN32
    if (result == UNSUPPORTED) {
        std::fseek(out, 0, SEEK_SET);
        result = decode_media_foundation(env, input, out, progress);
    }
#endif
#ifdef __APPLE__
    if (result == UNSUPPORTED) {
        std::fseek(out, 0, SEEK_SET);
        result = decode_audio_toolbox(env, input, out, progress);
    }
#endif
    std::fclose(out);
    if (result == OK) progress.report(1.0f);
    return result;
}
