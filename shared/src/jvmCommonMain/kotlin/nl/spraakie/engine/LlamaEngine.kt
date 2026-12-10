package nl.spraakie.engine

import nl.spraakie.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface GenerationResult {
    data class Success(val text: String, val tokens: Int, val tokensPerSecond: Double) : GenerationResult
    data class Cancelled(val partialText: String) : GenerationResult
    data object PromptTooLong : GenerationResult
    data class Failed(val message: String) : GenerationResult
}

/**
 * On-device text generation with llama.cpp. One model is kept in memory at a time.
 * [useGpu] is asked before each model load; the GPU is used when it is on and there is one.
 */
class LlamaEngine(
    private val platform: Platform,
    private val useGpu: () -> Boolean = { true },
    private val guard: GpuGuard? = null,
) {
    /** Whether the loaded model runs on the GPU (false before the first load). */
    @Volatile
    var onGpu: Boolean = false
        private set

    private val mutex = Mutex()
    private var handle = 0L
    private var loadedKey: String? = null

    /** Runs [block] with the model loaded. Returns null if the model could not be loaded. */
    suspend fun <T> withModel(model: File, contextSize: Int, threads: Int, block: suspend (Session) -> T): T? =
        mutex.withLock {
            NativeRuntime.ensureLoaded(platform)
            val gpu = useGpu()
            guard.watchOrRun(gpu) {
                val h = withContext(Dispatchers.IO) { ensureModel(model, contextSize, threads, gpu) }
                if (h == null) null else block(Session(h))
            }
        }

    suspend fun release() = mutex.withLock {
        if (handle != 0L) LlamaNative.nativeFree(handle)
        handle = 0L
        loadedKey = null
    }

    private fun ensureModel(model: File, contextSize: Int, threads: Int, gpu: Boolean): Long? {
        val key = "${model.absolutePath}|$contextSize|$threads|$gpu"
        if (handle != 0L && loadedKey == key) return handle
        if (handle != 0L) {
            LlamaNative.nativeFree(handle)
            handle = 0L
            loadedKey = null
        }
        val h = LlamaNative.nativeLoad(model.absolutePath, contextSize, threads, gpu)
        if (h == 0L) return null
        handle = h
        loadedKey = key
        onGpu = LlamaNative.nativeUsesGpu(h)
        return h
    }

    class Session internal constructor(private val handle: Long) {
        val contextSize: Int get() = LlamaNative.nativeContextSize(handle)
        val description: String get() = LlamaNative.nativeDescription(handle)

        fun countTokens(text: String): Int = LlamaNative.nativeCountTokens(handle, text)

        suspend fun generate(
            system: String,
            user: String,
            template: String,
            assistantPrefix: String,
            maxTokens: Int,
            temperature: Float,
            onText: (String) -> Unit,
        ): GenerationResult {
            val out = StringBuilder()
            var tokens = 0
            val start = System.nanoTime()
            val callback = object : LlamaNative.TokenCallback {
                override fun onToken(bytes: ByteArray) {
                    tokens++
                    out.append(String(bytes, Charsets.UTF_8))
                    onText(out.toString())
                }
            }
            val rc = runAbortable(abort = { LlamaNative.nativeAbort(handle) }) {
                LlamaNative.nativeGenerate(handle, system, user, template, assistantPrefix, maxTokens, temperature, callback)
            }
            val seconds = (System.nanoTime() - start) / 1e9
            return when {
                rc == 0 -> GenerationResult.Success(out.toString(), tokens, if (seconds > 0) tokens / seconds else 0.0)
                rc == 1 -> GenerationResult.Cancelled(out.toString())
                rc == 3 -> GenerationResult.PromptTooLong
                else -> GenerationResult.Failed("Samenvatten mislukt (code $rc).")
            }
        }
    }
}
