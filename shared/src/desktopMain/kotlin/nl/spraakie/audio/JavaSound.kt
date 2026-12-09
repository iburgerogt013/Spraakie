package nl.spraakie.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import nl.spraakie.audio.Pcm.writeShortLe
import nl.spraakie.platform.AudioRecorder
import nl.spraakie.platform.PickedFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.TargetDataLine
import javax.sound.sampled.UnsupportedAudioFileException
import kotlin.math.sqrt

/**
 * Records the default microphone with Java Sound (WASAPI/DirectSound on Windows, Core Audio on
 * macOS, PulseAudio/ALSA on Linux). Prefers 16 kHz mono; otherwise records at the device's rate and
 * converts, so it works with any microphone.
 */
class JavaSoundRecorder : AudioRecorder {
    private val _level = MutableStateFlow(0f)
    override val level: StateFlow<Float> = _level.asStateFlow()
    private val _elapsedMs = MutableStateFlow(0L)
    override val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    @Volatile
    override var paused: Boolean = false

    override suspend fun record(output: File): Unit = withContext(Dispatchers.IO) {
        val line = openLine()
        val format = line.format
        val channels = format.channels
        val rate = format.sampleRate.toInt()
        val resampler = if (rate == Pcm.SAMPLE_RATE) null else Resampler(Pcm.SAMPLE_RATE)
        val frameBytes = format.frameSize
        val buffer = ByteArray(frameBytes * (rate / 20).coerceAtLeast(1)) // ~50 ms
        var written = 0L
        _elapsedMs.value = 0
        line.start()
        try {
            BufferedOutputStream(FileOutputStream(output)).use { out ->
                while (currentCoroutineContext().isActive) {
                    val n = line.read(buffer, 0, buffer.size)
                    if (n <= 0 || paused) {
                        if (paused) _level.value = 0f
                        continue
                    }
                    val frames = n / frameBytes
                    val mono = FloatArray(frames)
                    var sum = 0.0
                    for (f in 0 until frames) {
                        var acc = 0
                        for (c in 0 until channels) {
                            val i = f * frameBytes + c * 2
                            acc += (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
                        }
                        val v = acc / channels
                        mono[f] = v.toFloat()
                        sum += v.toDouble() * v
                    }
                    if (resampler == null) {
                        for (v in mono) out.writeShortLe(v.toInt().toShort())
                        written += frames
                    } else {
                        resampler.process(mono, rate) { s -> out.writeShortLe(s); written++ }
                    }
                    _elapsedMs.value = written * 1000 / Pcm.SAMPLE_RATE
                    val rms = sqrt(sum / frames.coerceAtLeast(1)) / Short.MAX_VALUE
                    _level.value = (rms * 6).coerceIn(0.0, 1.0).toFloat()
                }
            }
        } finally {
            runCatching { line.stop() }
            line.close()
            _level.value = 0f
        }
    }

    private fun openLine(): TargetDataLine {
        val candidates = listOf(16_000f, 48_000f, 44_100f, 32_000f, 22_050f).flatMap { rate ->
            listOf(1, 2).map { ch -> AudioFormat(rate, 16, ch, true, false) }
        }
        for (format in candidates) {
            val info = DataLine.Info(TargetDataLine::class.java, format)
            if (!AudioSystem.isLineSupported(info)) continue
            val line = AudioSystem.getLine(info) as TargetDataLine
            try {
                line.open(format, format.frameSize * (format.sampleRate.toInt() / 5)) // 200 ms buffer
                return line
            } catch (e: LineUnavailableException) {
                line.close()
            }
        }
        throw IllegalStateException("Geen microfoon gevonden. Controleer of er een microfoon is aangesloten en of Spraakie hem mag gebruiken.")
    }
}

/**
 * Decodes audio files with Java Sound into 16 kHz mono PCM16: WAV, AIFF and AU out of the box.
 * Other formats get a clear message.
 */
object JavaSoundDecoder {
    suspend fun decodeToPcm16(source: PickedFile, output: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val input: AudioInputStream = try {
            AudioSystem.getAudioInputStream(BufferedInputStream(source.open()))
        } catch (e: UnsupportedAudioFileException) {
            throw IllegalArgumentException(
                "Dit audioformaat kan Spraakie op de computer nog niet lezen. Gebruik een WAV-bestand.",
            )
        }
        input.use { raw ->
            val target = AudioFormat(raw.format.sampleRate, 16, raw.format.channels, true, false)
            val pcm = if (raw.format.matches(target)) raw else AudioSystem.getAudioInputStream(target, raw)
            pcm.use { stream ->
                val channels = target.channels
                val rate = target.sampleRate.toInt()
                val frameBytes = target.frameSize
                val totalFrames = raw.frameLength.takeIf { it > 0 }
                val resampler = Resampler(Pcm.SAMPLE_RATE)
                val buffer = ByteArray(frameBytes * 4096)
                var framesRead = 0L
                BufferedOutputStream(FileOutputStream(output)).use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = stream.read(buffer)
                        if (n <= 0) break
                        val frames = n / frameBytes
                        val mono = FloatArray(frames) { f ->
                            var acc = 0
                            for (c in 0 until channels) {
                                val i = f * frameBytes + c * 2
                                acc += (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
                            }
                            (acc / channels).toFloat()
                        }
                        if (rate == Pcm.SAMPLE_RATE) {
                            for (v in mono) out.writeShortLe(v.toInt().toShort())
                        } else {
                            resampler.process(mono, rate) { s -> out.writeShortLe(s) }
                        }
                        framesRead += frames
                        if (totalFrames != null) onProgress((framesRead.toFloat() / totalFrames).coerceIn(0f, 1f))
                    }
                }
            }
        }
        onProgress(1f)
    }
}
