package nl.spraakie

import nl.spraakie.audio.AudioDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class ResamplerTest {
    private fun resample(input: FloatArray, from: Int, blockSize: Int): List<Short> {
        val r = AudioDecoder.Resampler(16_000)
        val out = mutableListOf<Short>()
        input.toList().chunked(blockSize).forEach { block -> r.process(block.toFloatArray(), from) { out += it } }
        return out
    }

    @Test
    fun `48 kHz becomes a third as many samples`() {
        val input = FloatArray(48_000) { 1000f }
        val out = resample(input, 48_000, 1024)
        assertTrue(abs(out.size - 16_000) <= 2)
        assertTrue(out.all { it.toInt() == 1000 })
    }

    @Test
    fun `block size does not change the result`() {
        val input = FloatArray(44_100) { i -> (sin(i * 2 * Math.PI * 440 / 44_100) * 10_000).toFloat() }
        val a = resample(input, 44_100, 4096)
        val b = resample(input, 44_100, 333)
        assertEquals(a.size, b.size)
        a.indices.forEach { i -> assertTrue(abs(a[i] - b[i]) <= 1) }
    }

    @Test
    fun `16 kHz passes through unchanged`() {
        val input = FloatArray(1000) { it.toFloat() }
        val out = resample(input, 16_000, 100)
        assertTrue(abs(out.size - 1000) <= 1)
        out.forEachIndexed { i, s -> assertEquals(i, s.toInt()) }
    }
}
