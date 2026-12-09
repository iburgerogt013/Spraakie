package nl.spraakie.audio

import java.io.File
import java.io.OutputStream

/** The app's internal audio format: 16 kHz, mono, 16-bit little-endian PCM. */
object Pcm {
    const val SAMPLE_RATE = 16_000

    fun durationMs(pcmFile: File): Long = pcmFile.length() / 2 * 1000 / SAMPLE_RATE

    fun OutputStream.writeShortLe(value: Short) {
        val v = value.toInt()
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }
}

/**
 * Streaming linear-interpolation resampler to [targetRate] (input: mono floats in 16-bit range).
 * Used for imported files and for microphones that cannot record at 16 kHz directly.
 */
class Resampler(private val targetRate: Int) {
    private var position = 0.0 // position in input samples, relative to current block
    private var previous = 0f
    private var hasPrevious = false

    fun process(input: FloatArray, sourceRate: Int, emit: (Short) -> Unit) {
        if (input.isEmpty()) return
        val step = sourceRate.toDouble() / targetRate
        // Virtual sample array: [previous, input...] when a previous sample exists.
        val offset = if (hasPrevious) 1 else 0
        val length = input.size + offset
        fun sample(i: Int): Float = if (offset == 1 && i == 0) previous else input[i - offset]
        while (position + 1 < length) {
            val i = position.toInt()
            val frac = (position - i).toFloat()
            val value = sample(i) * (1 - frac) + sample(i + 1) * frac
            emit(value.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort())
            position += step
        }
        position -= (length - 1)
        previous = input.last()
        hasPrevious = true
    }
}
