package nl.spraakie.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sqrt

/**
 * Records 16 kHz mono 16-bit PCM straight to a file in app storage (the format whisper.cpp expects).
 * Audio never leaves the device.
 */
class AudioRecorder {
    private val _level = MutableStateFlow(0f)
    /** Recent loudness, 0..1, for the live waveform. */
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    @Volatile
    var paused: Boolean = false

    /**
     * Records into [output] until the calling coroutine is cancelled.
     * Requires the RECORD_AUDIO permission.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(output: File) = withContext(Dispatchers.IO) {
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufferSize = maxOf(minBuffer, SAMPLE_RATE / 5 * 2) // at least 200 ms
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microfoon kon niet worden gestart." }
        val suppressor = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId) else null
        suppressor?.enabled = true

        _elapsedMs.value = 0L
        _level.value = 0f
        var samplesWritten = 0L
        val buffer = ShortArray(SAMPLE_RATE / 20) // 50 ms
        val bytes = ByteArray(buffer.size * 2)
        try {
            BufferedOutputStream(FileOutputStream(output)).use { out ->
                recorder.startRecording()
                while (currentCoroutineContext().isActive) {
                    val n = recorder.read(buffer, 0, buffer.size)
                    if (n <= 0) continue
                    if (paused) {
                        _level.value = 0f
                        continue
                    }
                    var sum = 0.0
                    for (i in 0 until n) {
                        val s = buffer[i].toInt()
                        bytes[2 * i] = (s and 0xFF).toByte()
                        bytes[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
                        sum += (s * s).toDouble()
                    }
                    out.write(bytes, 0, n * 2)
                    samplesWritten += n
                    _elapsedMs.value = samplesWritten * 1000 / SAMPLE_RATE
                    val rms = sqrt(sum / n) / Short.MAX_VALUE
                    _level.value = (rms * 6).coerceIn(0.0, 1.0).toFloat()
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            suppressor?.release()
            _level.value = 0f
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        fun durationMs(pcmFile: File): Long = pcmFile.length() / 2 * 1000 / SAMPLE_RATE
    }
}
