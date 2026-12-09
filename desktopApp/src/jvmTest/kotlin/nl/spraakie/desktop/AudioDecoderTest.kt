package nl.spraakie.desktop

import kotlinx.coroutines.runBlocking
import nl.spraakie.audio.Pcm
import nl.spraakie.platform.DesktopPlatform
import nl.spraakie.platform.FilePickedFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin

/** Audio files of different formats become 16 kHz mono PCM on the desktop. */
class AudioDecoderTest {
    private val platform = DesktopPlatform(
        nativeLibraryDir = System.getProperty("spraakie.nativeDir"),
        dataDirOverride = Files.createTempDirectory("spraakie-audio").toFile(),
    )

    private fun decode(input: File): File {
        val out = File(platform.cacheDir, input.name + ".pcm")
        var last = 0f
        runBlocking { platform.decodeAudio(FilePickedFile(input), out) { last = it } }
        assertEquals(1f, last, 0.001f)
        return out
    }

    /** Self-contained: a 2.5 s, 44.1 kHz stereo WAV written here, decoded and resampled natively. */
    @Test
    fun stereo44kWavIsResampledTo16kMono() {
        val wav = File(platform.cacheDir, "tone.wav")
        val rate = 44_100
        val frames = rate * 5 / 2
        DataOutputStream(wav.outputStream().buffered()).use { o ->
            fun le32(v: Int) = o.writeInt(Integer.reverseBytes(v))
            fun le16(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            o.writeBytes("RIFF"); le32(36 + frames * 4); o.writeBytes("WAVE")
            o.writeBytes("fmt "); le32(16); le16(1); le16(2); le32(rate); le32(rate * 4); le16(4); le16(16)
            o.writeBytes("data"); le32(frames * 4)
            for (i in 0 until frames) {
                val v = (sin(2 * PI * 440 * i / rate) * 12_000).toInt()
                le16(v); le16(v)
            }
        }
        val pcm = decode(wav)
        assertEquals(2_500.0, Pcm.durationMs(pcm).toDouble(), 20.0)
    }

    /** Real recordings in other formats, when SPRAAKIE_TEST_AUDIO_DIR holds nl-overleg.{mp3,flac,ogg,m4a}. */
    @Test
    fun commonFormatsDecode() {
        val dir = System.getenv("SPRAAKIE_TEST_AUDIO_DIR")?.let(::File)
        assumeTrue(dir?.isDirectory == true)
        val reference = Pcm.durationMs(decode(File(dir, "nl-overleg.wav")))
        for (ext in listOf("mp3", "flac", "ogg", "m4a")) {
            val file = File(dir, "nl-overleg.$ext")
            if (!file.exists()) continue
            val ms = Pcm.durationMs(decode(file))
            println("$ext: $ms ms (wav: $reference ms)")
            assertTrue("$ext length $ms vs $reference", kotlin.math.abs(ms - reference) < 200)
        }
    }
}
