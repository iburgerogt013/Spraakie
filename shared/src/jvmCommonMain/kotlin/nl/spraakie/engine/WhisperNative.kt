package nl.spraakie.engine

/** Thin JNI surface over whisper.cpp. Use [WhisperEngine] instead of calling this directly. */
internal object WhisperNative {
    interface Callback {
        fun onProgress(percent: Int)
        fun onSegment(text: ByteArray, startMs: Long, endMs: Long)
    }

    /** [openVinoEncoder]: the model's ONNX encoder for the Intel NPU, or null; [openVinoCache]: its compile cache. */
    external fun nativeLoad(modelPath: String, useGpu: Boolean, openVinoEncoder: String?, openVinoCache: String?): Long
    external fun nativeUsesOpenVino(handle: Long): Boolean
    external fun nativeTakeOpenVinoFailed(): Boolean
    external fun nativeUsesGpu(handle: Long): Boolean
    external fun nativeUsesCoreMl(handle: Long): Boolean
    external fun nativeFree(handle: Long)
    external fun nativeAbort(handle: Long)

    /** Returns 0 on success, 1 when aborted, negative on error. */
    external fun nativeTranscribe(
        handle: Long,
        pcmPath: String,
        language: String,
        threads: Int,
        beamSearch: Boolean,
        /** Report one segment per word, with token timestamps (for matching words to speakers). */
        wordTimestamps: Boolean,
        callback: Callback,
    ): Int

    external fun nativeSystemInfo(): String
}
