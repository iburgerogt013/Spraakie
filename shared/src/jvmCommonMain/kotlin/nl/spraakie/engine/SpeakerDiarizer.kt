package nl.spraakie.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.spraakie.platform.Platform
import nl.spraakie.speakers.BlockSpeaker
import nl.spraakie.speakers.SpeakerLinking
import nl.spraakie.speakers.SpeakerSpan
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil

sealed interface DiarizationResult {
    data class Success(val spans: List<SpeakerSpan>, val speakerCount: Int) : DiarizationResult
    data class Failed(val message: String) : DiarizationResult
}

/**
 * Finds who spoke when, on the device, with sherpa-onnx (pyannote segmentation + speaker
 * fingerprints).
 *
 * Long recordings are processed in blocks of [BLOCK_MINUTES] minutes, because memory use grows
 * with the length of the audio; the speakers of the blocks are then linked by voice fingerprint.
 *
 * sherpa-onnx cannot be interrupted, so all native work runs on one dedicated thread. Cancelling
 * stops waiting immediately; work that is already running finishes in the background and its
 * result is discarded. The next diarization simply queues behind it.
 */
class SpeakerDiarizer(private val platform: Platform) {
    private val native = Executors.newSingleThreadExecutor { r -> Thread(r, "spraakie-diarize") }
    private val mutex = Mutex()

    @Volatile
    private var loaded = false

    /** Version of the bundled sherpa-onnx, or null if the runtime is not available. */
    fun version(): String? = runCatching { ensureLoaded(); DiarizationNative.nativeVersion() }.getOrNull()

    suspend fun diarize(
        pcm: File,
        segmentationModel: File,
        embeddingModel: File,
        numSpeakers: Int,
        threads: Int,
        onProgress: (Int) -> Unit,
    ): DiarizationResult = mutex.withLock {
        try {
            ensureLoaded()
        } catch (e: Throwable) {
            return@withLock DiarizationResult.Failed("Sprekerherkenning is op dit apparaat niet beschikbaar.")
        }
        val totalSamples = pcm.length() / 2
        if (totalSamples < SAMPLE_RATE) return@withLock DiarizationResult.Success(emptyList(), 0)

        val blockCount = ceil(totalSamples.toDouble() / BLOCK_SAMPLES).toInt().coerceAtLeast(1)
        val blockLength = ceil(totalSamples.toDouble() / blockCount).toLong()
        val path = pcm.absolutePath
        val seg = segmentationModel.absolutePath
        val emb = embeddingModel.absolutePath

        val handle = onNative { DiarizationNative.nativeCreate(seg, emb, threads) }
        if (handle == 0L) return@withLock DiarizationResult.Failed("Het sprekermodel kon niet worden geladen.")

        val blocks = mutableListOf<List<SpeakerSpan>>()
        try {
            coroutineScope {
                for (b in 0 until blockCount) {
                    // Progress: the blocks take ~90%, linking the rest.
                    val poller = launch(Dispatchers.Default) {
                        while (isActive) {
                            val p = DiarizationNative.nativeProgress(handle)
                            onProgress(((b * 100 + p) * 90L / (blockCount * 100)).toInt())
                            delay(250)
                        }
                    }
                    val first = b * blockLength
                    // With one block the diarizer itself can use the known speaker count; with several,
                    // a block may contain only some of the speakers, so the count is applied when linking.
                    val wanted = if (blockCount == 1) numSpeakers else 0
                    val flat = try {
                        onNative { DiarizationNative.nativeDiarize(handle, path, first, blockLength, wanted, CLUSTER_THRESHOLD) }
                    } finally {
                        // Wait until the poller has stopped touching the handle.
                        withContext(NonCancellable) { poller.cancelAndJoin() }
                    }
                    flat ?: return@coroutineScope
                    blocks += (flat.indices step 3).map { i ->
                        SpeakerSpan((flat[i] * 1000).toLong(), (flat[i + 1] * 1000).toLong(), flat[i + 2].toInt())
                    }
                }
            }
        } finally {
            // Also on cancellation: queued behind any still-running work, so it never frees too early.
            native.execute { DiarizationNative.nativeFree(handle) }
        }
        if (blocks.size < blockCount) return@withLock DiarizationResult.Failed("Sprekerherkenning is mislukt.")

        val spans = if (blockCount == 1) blocks.single() else link(blocks, path, emb, numSpeakers, threads)
        onProgress(100)
        DiarizationResult.Success(spans, spans.map { it.speaker }.distinct().size)
    }

    private suspend fun link(
        blocks: List<List<SpeakerSpan>>,
        path: String,
        emb: String,
        numSpeakers: Int,
        threads: Int,
    ): List<SpeakerSpan> {
        val extractor = onNative { DiarizationNative.nativeCreateExtractor(emb, threads) }
        if (extractor == 0L) {
            // Without fingerprints the blocks cannot be linked; keep them apart rather than guess.
            return blocks.flatMapIndexed { b, spans -> spans.map { it.copy(speaker = b * 100 + it.speaker) } }
        }
        val speakers = mutableListOf<BlockSpeaker>()
        try {
            for ((b, spans) in blocks.withIndex()) {
                for (speaker in spans.map { it.speaker }.distinct()) {
                    val ranges = fingerprintRanges(spans.filter { it.speaker == speaker })
                    val embedding = if (ranges.isEmpty()) null
                    else onNative { DiarizationNative.nativeEmbedding(extractor, path, ranges) }
                    speakers += BlockSpeaker(b, speaker, embedding)
                }
            }
        } finally {
            native.execute { DiarizationNative.nativeFreeExtractor(extractor) }
        }
        val global = SpeakerLinking.link(speakers, numSpeakers)
        return blocks.flatMapIndexed { b, spans ->
            // Speakers with too little speech for a fingerprint are dropped: their words go to the
            // neighbouring speaker when the transcript is aligned.
            spans.filter { s -> speakers.any { it.block == b && it.speaker == s.speaker && it.embedding != null } }
                .map { it.copy(speaker = global.getValue(b to it.speaker)) }
        }
    }

    /** The longest turns of a speaker, up to [FINGERPRINT_SECONDS] in total, as [start, end] seconds. */
    private fun fingerprintRanges(spans: List<SpeakerSpan>): FloatArray {
        val chosen = mutableListOf<SpeakerSpan>()
        var total = 0L
        for (s in spans.sortedByDescending { it.endMs - it.startMs }) {
            if (total >= FINGERPRINT_SECONDS * 1000) break
            chosen += s
            total += s.endMs - s.startMs
        }
        if (total < MIN_FINGERPRINT_MS) return FloatArray(0)
        return chosen.sortedBy { it.startMs }.flatMap { listOf(it.startMs / 1000f, it.endMs / 1000f) }.toFloatArray()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                platform.loadNativeLibrary("spraakie-diarize")
                loaded = true
            }
        }
    }

    /** Runs [block] on the native thread; cancelling stops waiting but cannot stop the work. */
    private suspend fun <T> onNative(block: () -> T): T = suspendCancellableCoroutine { cont ->
        native.execute {
            if (!cont.isActive) return@execute
            try {
                val value = block()
                cont.resume(value)
            } catch (e: Throwable) {
                if (e is CancellationException) cont.cancel(e) else cont.resumeWithException(e)
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16_000L
        private const val BLOCK_MINUTES = 10
        private const val BLOCK_SAMPLES = BLOCK_MINUTES * 60 * SAMPLE_RATE

        /** Clustering distance threshold, tuned on Dutch, English and Chinese test recordings. */
        const val CLUSTER_THRESHOLD = 0.7f
        private const val FINGERPRINT_SECONDS = 30
        private const val MIN_FINGERPRINT_MS = 1_000L
    }
}
