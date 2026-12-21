package nl.spraakie.engine

/** Thin JNI surface over llama.cpp. Use [LlamaEngine] instead of calling this directly. */
internal object LlamaNative {
    interface TokenCallback {
        fun onToken(bytes: ByteArray)
    }

    external fun nativeLoad(modelPath: String, contextSize: Int, threads: Int, useGpu: Boolean, useNpu: Boolean): Long
    external fun nativeUsesGpu(handle: Long): Boolean
    external fun nativeUsesNpu(handle: Long): Boolean
    external fun nativeFree(handle: Long)
    external fun nativeAbort(handle: Long)
    external fun nativeContextSize(handle: Long): Int
    external fun nativeCountTokens(handle: Long, text: String): Int
    external fun nativeDescription(handle: Long): String

    /** Returns 0 on success, 1 when aborted, 3 when the prompt is too long, negative on error. */
    external fun nativeGenerate(
        handle: Long,
        system: String,
        user: String,
        template: String,
        assistantPrefix: String,
        maxTokens: Int,
        temperature: Float,
        callback: TokenCallback,
    ): Int
}
