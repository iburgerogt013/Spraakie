package nl.spraakie.engine

import nl.spraakie.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class TranscriptSegment(val text: String, val startMs: Long, val endMs: Long)

sealed interface TranscriptionResult {
    data class Success(val text: String, val segments: List<TranscriptSegment>) : TranscriptionResult
    data object Cancelled : TranscriptionResult
    data class Failed(val message: String) : TranscriptionResult
}

/**
 * On-device speech recognition with whisper.cpp. One model is kept in memory at a time.
 * [useGpu] is asked before each model load; the GPU is used when it is on and there is one.
 */
class WhisperEngine(
    private val platform: Platform,
    private val useGpu: () -> Boolean = { true },
    private val guard: GpuGuard? = null,
) {
    private val mutex = Mutex()
    private var handle = 0L
    private var loadedKey: String? = null

    /** Whether the loaded model runs on the GPU (false before the first load). */
    @Volatile
    var onGpu: Boolean = false
        private set

    suspend fun transcribe(
        model: File,
        pcmFile: File,
        language: String,
        threads: Int,
        accurate: Boolean,
        /** Segments are single words with their own timestamps (needed for speaker recognition). */
        wordTimestamps: Boolean = false,
        onProgress: (Int) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
    ): TranscriptionResult = mutex.withLock {
        NativeRuntime.ensureLoaded(platform)
        val gpu = useGpu()
        guard.watchOrRun(gpu) { transcribeLocked(model, gpu, pcmFile, language, threads, accurate, wordTimestamps, onProgress, onSegment) }
    }

    private suspend fun transcribeLocked(
        model: File,
        gpu: Boolean,
        pcmFile: File,
        language: String,
        threads: Int,
        accurate: Boolean,
        wordTimestamps: Boolean,
        onProgress: (Int) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
    ): TranscriptionResult {
        val h = withContext(Dispatchers.IO) { ensureModel(model, gpu) }
            ?: return TranscriptionResult.Failed("Het spraakmodel kon niet worden geladen.")

        val segments = mutableListOf<TranscriptSegment>()
        val callback = object : WhisperNative.Callback {
            override fun onProgress(percent: Int) = onProgress(percent.coerceIn(0, 100))
            override fun onSegment(text: ByteArray, startMs: Long, endMs: Long) {
                val segment = TranscriptSegment(String(text, Charsets.UTF_8).trim(), startMs, endMs)
                if (segment.text.isNotEmpty() && !isNoise(segment.text)) {
                    segments += segment
                    onSegment(segment)
                }
            }
        }
        val rc = runAbortable(abort = { WhisperNative.nativeAbort(h) }) {
            WhisperNative.nativeTranscribe(h, pcmFile.absolutePath, language, threads, accurate, wordTimestamps, callback)
        }
        return when {
            rc == 1 -> TranscriptionResult.Cancelled
            rc < 0 -> TranscriptionResult.Failed("Transcriptie mislukt (code $rc).")
            else -> TranscriptionResult.Success(joinSegments(segments), segments.toList())
        }
    }

    /** Frees the model from memory, e.g. when the user switches models. */
    suspend fun release() = mutex.withLock {
        if (handle != 0L) WhisperNative.nativeFree(handle)
        handle = 0L
        loadedKey = null
    }

    private fun ensureModel(model: File, gpu: Boolean): Long? {
        val key = "${model.absolutePath}|$gpu"
        if (handle != 0L && loadedKey == key) return handle
        if (handle != 0L) {
            WhisperNative.nativeFree(handle)
            handle = 0L
            loadedKey = null
        }
        val h = WhisperNative.nativeLoad(model.absolutePath, gpu)
        if (h == 0L) return null
        handle = h
        loadedKey = key
        onGpu = WhisperNative.nativeUsesGpu(h)
        return h
    }

    companion object {
        // Whisper sometimes emits bracketed non-speech annotations such as "[MUZIEK]" or "(stilte)".
        private val noisePattern = Regex("""^[\[(*].*[\])*]$""")

        fun isNoise(text: String): Boolean = noisePattern.matches(text.trim())

        fun joinSegments(segments: List<TranscriptSegment>): String =
            segments.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
    }
}
