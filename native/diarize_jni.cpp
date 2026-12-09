// Speaker diarization ("who spoke when") on the device, via the sherpa-onnx C API.
//
// Lives in its own library (libspraakie-diarize.so) so that the speech and language features keep
// working even if the diarization runtime cannot be loaded on a device.
//
// sherpa-onnx cannot interrupt a running diarization (it ignores the progress callback's return
// value), so cancellation is handled on the Kotlin side by abandoning the call. Progress is kept in
// an atomic and polled from Kotlin: the sherpa-onnx callback may run on internal worker threads,
// where calling into the JVM is not allowed.

#include "jni_common.h"
#include "third_party/sherpa-onnx/c-api.h"

#include <atomic>
#include <cstdio>
#include <algorithm>
#include <cstring>
#include <mutex>
#include <vector>

namespace {

struct Diarizer {
    const SherpaOnnxOfflineSpeakerDiarization * sd = nullptr;
    SherpaOnnxOfflineSpeakerDiarizationConfig config{};
    std::string segmentation_model;
    std::string embedding_model;
    std::atomic<int> progress{0};
    std::mutex busy;  // one diarization at a time per handle
};

int32_t on_progress(int32_t done, int32_t total, void * arg) {
    auto * d = static_cast<Diarizer *>(arg);
    if (total > 0) d->progress.store(static_cast<int>(100LL * done / total));
    return 0;
}

// Reads samples [first, first + count) of a 16 kHz mono PCM16 (little endian) file into floats in
// [-1, 1]. count < 0 reads to the end of the file.
bool read_pcm16(const std::string & path, int64_t first, int64_t count, std::vector<float> & out) {
    FILE * f = std::fopen(path.c_str(), "rb");
    if (!f) return false;
    std::fseek(f, 0, SEEK_END);
    const long bytes = std::ftell(f);
    if (bytes < 0) { std::fclose(f); return false; }
    const int64_t total = static_cast<int64_t>(bytes) / 2;
    first = std::max<int64_t>(0, std::min(first, total));
    const int64_t available = total - first;
    const size_t n = static_cast<size_t>(count < 0 ? available : std::min(count, available));
    std::fseek(f, static_cast<long>(first * 2), SEEK_SET);
    try {
        out.resize(n);
    } catch (const std::bad_alloc &) {
        std::fclose(f);
        return false;
    }
    std::vector<int16_t> buf(1 << 16);
    size_t pos = 0;
    while (pos < n) {
        const size_t want = std::min(buf.size(), n - pos);
        const size_t got = std::fread(buf.data(), sizeof(int16_t), want, f);
        if (got == 0) break;
        for (size_t i = 0; i < got; ++i) out[pos + i] = static_cast<float>(buf[i]) / 32768.0f;
        pos += got;
    }
    std::fclose(f);
    out.resize(pos);
    return true;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeCreate(
        JNIEnv * env, jobject /*thiz*/, jstring segmentation_model, jstring embedding_model, jint threads) {
    auto * d = new Diarizer();
    d->segmentation_model = spraakie::to_utf8(env, segmentation_model);
    d->embedding_model = spraakie::to_utf8(env, embedding_model);

    auto & c = d->config;
    std::memset(&c, 0, sizeof(c));
    c.segmentation.pyannote.model = d->segmentation_model.c_str();
    c.segmentation.num_threads = threads;
    c.segmentation.provider = "cpu";
    c.embedding.model = d->embedding_model.c_str();
    c.embedding.num_threads = threads;
    c.embedding.provider = "cpu";
    c.clustering.num_clusters = -1;
    c.clustering.threshold = 0.7f;
    c.min_duration_on = 0.3f;
    c.min_duration_off = 0.5f;

    d->sd = SherpaOnnxCreateOfflineSpeakerDiarization(&c);
    if (!d->sd) {
        LOGE("diarization: failed to create (segmentation=%s, embedding=%s)",
             d->segmentation_model.c_str(), d->embedding_model.c_str());
        delete d;
        return 0;
    }
    return reinterpret_cast<jlong>(d);
}

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeFree(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * d = reinterpret_cast<Diarizer *>(ptr);
    if (!d) return;
    {
        // Waits for a run that Kotlin abandoned (cancelled) to finish before freeing.
        std::lock_guard<std::mutex> lock(d->busy);
        SherpaOnnxDestroyOfflineSpeakerDiarization(d->sd);
        d->sd = nullptr;
    }
    delete d;
}

extern "C" JNIEXPORT jint JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeProgress(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * d = reinterpret_cast<Diarizer *>(ptr);
    return d ? d->progress.load() : 0;
}

/**
 * Diarizes samples [firstSample, firstSample + numSamples) of the file (numSamples < 0: to the end).
 * Returns [start0, end0, speaker0, start1, end1, speaker1, ...] sorted by start time, with times in
 * seconds from the start of the file, or null on error. numSpeakers <= 0 means "detect
 * automatically" using threshold.
 */
extern "C" JNIEXPORT jfloatArray JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeDiarize(
        JNIEnv * env, jobject /*thiz*/, jlong ptr, jstring pcm_path, jlong first_sample, jlong num_samples,
        jint num_speakers, jfloat threshold) {
    auto * d = reinterpret_cast<Diarizer *>(ptr);
    if (!d || !d->sd) return nullptr;
    std::lock_guard<std::mutex> lock(d->busy);
    d->progress.store(0);

    std::vector<float> samples;
    if (!read_pcm16(spraakie::to_utf8(env, pcm_path), first_sample, num_samples, samples)) {
        LOGE("diarization: cannot read audio");
        return nullptr;
    }
    if (samples.size() < 16000) {  // under a second: nothing to separate
        return env->NewFloatArray(0);
    }

    SherpaOnnxOfflineSpeakerDiarizationConfig c = d->config;
    c.clustering.num_clusters = num_speakers > 0 ? num_speakers : -1;
    c.clustering.threshold = threshold;
    SherpaOnnxOfflineSpeakerDiarizationSetConfig(d->sd, &c);

    const auto * result = SherpaOnnxOfflineSpeakerDiarizationProcessWithCallback(
        d->sd, samples.data(), static_cast<int32_t>(samples.size()), on_progress, d);
    samples.clear();
    samples.shrink_to_fit();
    if (!result) {
        LOGE("diarization: processing failed");
        return nullptr;
    }

    const int32_t n = SherpaOnnxOfflineSpeakerDiarizationResultGetNumSegments(result);
    const auto * segments = SherpaOnnxOfflineSpeakerDiarizationResultSortByStartTime(result);
    std::vector<jfloat> flat;
    flat.reserve(static_cast<size_t>(n) * 3);
    const float offset = static_cast<float>(static_cast<double>(first_sample) / 16000.0);
    for (int32_t i = 0; i < n && segments; ++i) {
        flat.push_back(segments[i].start + offset);
        flat.push_back(segments[i].end + offset);
        flat.push_back(static_cast<jfloat>(segments[i].speaker));
    }
    if (segments) SherpaOnnxOfflineSpeakerDiarizationDestroySegment(segments);
    SherpaOnnxOfflineSpeakerDiarizationDestroyResult(result);
    d->progress.store(100);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(flat.size()));
    if (out && !flat.empty()) env->SetFloatArrayRegion(out, 0, static_cast<jsize>(flat.size()), flat.data());
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeVersion(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(SherpaOnnxGetVersionStr());
}

// ---------------------------------------------------------------------------
// Speaker embeddings ("voice fingerprints"), used to link speakers across blocks of a long
// recording that were diarized separately to keep memory bounded.
// ---------------------------------------------------------------------------

extern "C" JNIEXPORT jlong JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeCreateExtractor(
        JNIEnv * env, jobject /*thiz*/, jstring embedding_model, jint threads) {
    const std::string model = spraakie::to_utf8(env, embedding_model);
    SherpaOnnxSpeakerEmbeddingExtractorConfig c;
    std::memset(&c, 0, sizeof(c));
    c.model = model.c_str();
    c.num_threads = threads;
    c.provider = "cpu";
    const auto * ex = SherpaOnnxCreateSpeakerEmbeddingExtractor(&c);
    if (!ex) LOGE("diarization: failed to create embedding extractor");
    return reinterpret_cast<jlong>(ex);
}

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeFreeExtractor(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    if (ptr) SherpaOnnxDestroySpeakerEmbeddingExtractor(reinterpret_cast<const SherpaOnnxSpeakerEmbeddingExtractor *>(ptr));
}

/**
 * Computes one embedding over the given time ranges of the file, concatenated.
 * ranges = [start0, end0, start1, end1, ...] in seconds. Returns null when there is too little audio.
 */
extern "C" JNIEXPORT jfloatArray JNICALL
Java_nl_spraakie_engine_DiarizationNative_nativeEmbedding(
        JNIEnv * env, jobject /*thiz*/, jlong ptr, jstring pcm_path, jfloatArray ranges) {
    const auto * ex = reinterpret_cast<const SherpaOnnxSpeakerEmbeddingExtractor *>(ptr);
    if (!ex || !ranges) return nullptr;
    const std::string path = spraakie::to_utf8(env, pcm_path);
    const jsize n = env->GetArrayLength(ranges);
    std::vector<jfloat> r(static_cast<size_t>(n));
    if (n > 0) env->GetFloatArrayRegion(ranges, 0, n, r.data());

    const auto * stream = SherpaOnnxSpeakerEmbeddingExtractorCreateStream(ex);
    if (!stream) return nullptr;
    std::vector<float> samples;
    for (jsize i = 0; i + 1 < n; i += 2) {
        const auto first = static_cast<int64_t>(static_cast<double>(r[i]) * 16000.0);
        const auto last = static_cast<int64_t>(static_cast<double>(r[i + 1]) * 16000.0);
        if (last <= first) continue;
        if (!read_pcm16(path, first, last - first, samples) || samples.empty()) continue;
        SherpaOnnxOnlineStreamAcceptWaveform(stream, 16000, samples.data(), static_cast<int32_t>(samples.size()));
    }
    SherpaOnnxOnlineStreamInputFinished(stream);

    jfloatArray out = nullptr;
    if (SherpaOnnxSpeakerEmbeddingExtractorIsReady(ex, stream)) {
        const float * v = SherpaOnnxSpeakerEmbeddingExtractorComputeEmbedding(ex, stream);
        const int32_t dim = SherpaOnnxSpeakerEmbeddingExtractorDim(ex);
        if (v && dim > 0) {
            out = env->NewFloatArray(dim);
            if (out) env->SetFloatArrayRegion(out, 0, dim, v);
        }
        if (v) SherpaOnnxSpeakerEmbeddingExtractorDestroyEmbedding(v);
    }
    SherpaOnnxDestroyOnlineStream(stream);
    return out;
}
