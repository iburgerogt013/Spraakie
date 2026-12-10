package nl.spraakie.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.spraakie.engine.CoreMlEncoder
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.engine.TranscriptionResult
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.model.ModelCatalog
import nl.spraakie.model.ModelManager
import nl.spraakie.model.ModelState
import nl.spraakie.platform.DesktopPlatform
import nl.spraakie.platform.FilePickedFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The Neural Engine on Macs with an Apple chip: whisper's encoder via Core ML. CI sets
 * SPRAAKIE_EXPECT_NEURAL_ENGINE=1 on the Apple-chip runner; the test then downloads Whisper Tiny and
 * its Core ML encoder exactly as the app does and transcribes whisper.cpp's jfk.wav with and without.
 */
class NeuralEngineTest {
    private val expected = System.getenv("SPRAAKIE_EXPECT_NEURAL_ENGINE") == "1"
    private val platform = DesktopPlatform(
        nativeLibraryDir = System.getProperty("spraakie.nativeDir"),
        dataDirOverride = Files.createTempDirectory("spraakie-npu").toFile(),
    )

    @Test
    fun buildHasTheNeuralEngineWhereExpected() {
        val has = NativeRuntime.hasNeuralEngine(platform)
        println("Neural Engine (Core ML): $has")
        if (expected) assertTrue("this build should support the Neural Engine", has)
    }

    @Test
    fun transcribesWithTheCoreMlEncoder() = runBlocking {
        assumeTrue(expected && NativeRuntime.hasNeuralEngine(platform))
        val sample = File(System.getProperty("spraakie.whisperSamples"), "jfk.wav")
        assertTrue("missing $sample", sample.isFile)

        val models = ModelManager(platform.dataDir, CoroutineScope(SupervisorJob() + Dispatchers.IO))
        val spec = ModelCatalog.speechModels.first { it.id == "whisper-tiny" }
        suspend fun await(key: String) = withTimeout(10 * 60_000) {
            models.states.first { val s = it[key]; s is ModelState.Installed || s is ModelState.Failed }[key]
        }
        models.download(spec)
        assertTrue(await(spec.id) is ModelState.Installed)
        models.downloadEncoder(spec)
        val encoder = await(models.encoderKey(spec))
        assertTrue("encoder: $encoder", encoder is ModelState.Installed)
        val model = models.fileFor(spec)
        assertTrue(CoreMlEncoder.dirFor(model).isDirectory)

        val pcm = File(platform.cacheDir, "jfk.pcm")
        platform.decodeAudio(FilePickedFile(sample), pcm) {}

        suspend fun run(npu: Boolean): String {
            val engine = WhisperEngine(platform, useGpu = { false }, useNpu = { npu })
            val start = System.nanoTime()
            val result = engine.transcribe(model, pcm, "en", 4, false, onProgress = {}, onSegment = {})
            println("${if (npu) "Neural Engine" else "CPU"} ${(System.nanoTime() - start) / 1_000_000} ms: $result")
            assertEquals("Core ML encoder in use", npu, engine.onNeuralEngine)
            engine.release()
            return (result as TranscriptionResult.Success).text
        }
        val withNpu = run(true)
        val withoutNpu = run(false)
        assertFalse("switched off: whisper must not find the encoder", CoreMlEncoder.dirFor(model).exists())
        assertTrue(CoreMlEncoder.isInstalled(model))
        val again = run(true)

        for (text in listOf(withNpu, withoutNpu, again)) {
            assertTrue(text, text.lowercase().contains("ask not what your country can do for you"))
        }
        models.deleteEncoder(spec)
        assertFalse(CoreMlEncoder.isInstalled(model))
    }
}
