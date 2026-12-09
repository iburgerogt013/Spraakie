package nl.spraakie.desktop

import kotlinx.coroutines.runBlocking
import nl.spraakie.audio.Pcm
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.engine.SpeakerDiarizer
import nl.spraakie.engine.TranscriptionResult
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.platform.DesktopPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Runs on every OS in CI: the bundled native libraries load and answer. With
 * SPRAAKIE_TEST_WHISPER_MODEL / SPRAAKIE_TEST_PCM set it also transcribes real audio.
 */
class NativeSmokeTest {
    private val platform = DesktopPlatform(
        nativeLibraryDir = System.getProperty("spraakie.nativeDir"),
        dataDirOverride = Files.createTempDirectory("spraakie-test").toFile(),
    )

    @Test
    fun speechAndLanguageRuntimeLoads() {
        NativeRuntime.ensureLoaded(platform)
        assertTrue(NativeRuntime.whisperVersion().isNotBlank())
        assertTrue(NativeRuntime.llamaVersion().isNotBlank())
        println("whisper ${NativeRuntime.whisperVersion()}, llama ${NativeRuntime.llamaVersion()}")
        println(NativeRuntime.systemInfo())
    }

    @Test
    fun speakerRuntimeLoads() {
        val version = SpeakerDiarizer(platform).version()
        assertNotNull("sherpa-onnx should load", version)
        println("sherpa-onnx $version")
    }

    @Test
    fun transcribesRealAudioWhenAModelIsGiven() {
        val model = System.getenv("SPRAAKIE_TEST_WHISPER_MODEL")?.let(::File)
        val pcm = System.getenv("SPRAAKIE_TEST_PCM")?.let(::File)
        assumeTrue(model?.exists() == true && pcm?.exists() == true)
        val result = runBlocking {
            WhisperEngine(platform).transcribe(
                model = model!!, pcmFile = pcm!!, language = "en", threads = 4, accurate = false,
                onProgress = {}, onSegment = {},
            )
        }
        assertTrue(result is TranscriptionResult.Success)
        val text = (result as TranscriptionResult.Success).text
        println("transcript (${Pcm.durationMs(pcm!!)} ms): $text")
        assertTrue(text.contains("country", ignoreCase = true))
    }

    @Test
    fun dataLivesInTheGivenFolder() {
        assertEquals(File(platform.dataDir, "settings.preferences_pb"), platform.settingsFile)
    }
}
