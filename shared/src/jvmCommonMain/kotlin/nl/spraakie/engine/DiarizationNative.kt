package nl.spraakie.engine

/** Thin JNI surface over the sherpa-onnx C API. Use [SpeakerDiarizer] instead of calling this directly. */
internal object DiarizationNative {
    external fun nativeCreate(segmentationModel: String, embeddingModel: String, threads: Int): Long
    external fun nativeFree(handle: Long)
    external fun nativeProgress(handle: Long): Int

    /** [start, end, speaker] triples in seconds from the start of the file, or null on error. */
    external fun nativeDiarize(
        handle: Long,
        pcmPath: String,
        firstSample: Long,
        numSamples: Long,
        numSpeakers: Int,
        threshold: Float,
    ): FloatArray?

    external fun nativeCreateExtractor(embeddingModel: String, threads: Int): Long
    external fun nativeFreeExtractor(handle: Long)

    /** Voice fingerprint over the given [start, end] ranges (seconds), or null with too little audio. */
    external fun nativeEmbedding(handle: Long, pcmPath: String, ranges: FloatArray): FloatArray?

    external fun nativeVersion(): String
}
