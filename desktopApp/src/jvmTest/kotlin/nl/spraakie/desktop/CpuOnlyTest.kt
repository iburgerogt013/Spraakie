package nl.spraakie.desktop

import kotlinx.coroutines.runBlocking
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.engine.TranscriptionResult
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.platform.DesktopPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * GPU switched off: only the best CPU backend is loaded, no GPU library is touched (a broken GPU
 * driver cannot affect the app). Each test class runs in its own JVM (forkEvery = 1), so this
 * process starts the runtime without GPU.
 */
class CpuOnlyTest {
    private val platform = DesktopPlatform(
        nativeLibraryDir = System.getProperty("spraakie.nativeDir"),
        dataDirOverride = Files.createTempDirectory("spraakie-cpu").toFile(),
    )

    @Test
    fun noGpuBackendIsLoadedAndSpeechStillWorks() = runBlocking {
        NativeRuntime.gpuAllowed = { false }
        NativeRuntime.ensureLoaded(platform)
        assertFalse(NativeRuntime.gpuBackendsLoaded)
        assertEquals(emptyList<Any>(), NativeRuntime.gpus())
        val info = NativeRuntime.systemInfo()
        println(info)
        assertTrue("a CPU backend is loaded", info.contains("CPU"))

        val model = System.getenv("SPRAAKIE_TEST_WHISPER_MODEL")?.let(::File)
        val pcm = System.getenv("SPRAAKIE_TEST_PCM")?.let(::File)
        assumeTrue(model?.exists() == true && pcm?.exists() == true)
        val engine = WhisperEngine(platform, useGpu = { true }) // asks for the GPU, but there is none
        val result = engine.transcribe(model!!, pcm!!, "en", 4, false, onProgress = {}, onSegment = {})
        assertFalse(engine.onGpu)
        assertTrue((result as TranscriptionResult.Success).text.contains("country", ignoreCase = true))
    }
}
