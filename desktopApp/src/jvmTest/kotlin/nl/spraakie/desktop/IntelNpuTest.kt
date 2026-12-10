package nl.spraakie.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.spraakie.engine.GenerationResult
import nl.spraakie.engine.LlamaEngine
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.engine.OpenVinoEncoder
import nl.spraakie.engine.TranscriptionResult
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.model.ModelCatalog
import nl.spraakie.model.ModelManager
import nl.spraakie.model.ModelState
import nl.spraakie.model.NpuEncoderKind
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
 * The NPU of Intel Core Ultra processors (OpenVINO, x64 Windows and Linux). CI (no NPU) sets
 * SPRAAKIE_EXPECT_OPENVINO=1: the OpenVINO libraries must be bundled and load, and looking for the
 * NPU must not disturb the app. On a computer with an Intel NPU, SPRAAKIE_TEST_LLM_MODEL (e.g.
 * Llama 3.2 3B) also generates a summary-like answer on the NPU.
 *
 * Speech recognition: with SPRAAKIE_OPENVINO_ENCODER_DEVICE set (e.g. CPU, with OpenVINO's CPU plugin
 * copied next to the native libraries), Whisper Tiny and its ONNX encoder are downloaded as the app
 * does and jfk.wav is transcribed with the encoder on that device; on an Intel NPU leave it unset.
 */
class IntelNpuTest {
    private val nativeDir = System.getProperty("spraakie.nativeDir")
    private val platform = DesktopPlatform(
        nativeLibraryDir = nativeDir,
        dataDirOverride = Files.createTempDirectory("spraakie-npu").toFile(),
    )

    @Test
    fun looksForTheNpu() {
        NativeRuntime.ensureLoaded(platform)
        val built = NativeRuntime.hasOpenVino(platform)
        println("OpenVINO in this build: $built; NPU: ${NativeRuntime.npu() ?: "none"}")
        if (System.getenv("SPRAAKIE_EXPECT_OPENVINO") != "1") return
        assertTrue("this build should support the Intel NPU", built)
        val names = File(nativeDir).list().orEmpty().toSet()
        for (lib in listOf("ggml-openvino", "openvino", "openvino_c")) {
            assertTrue("$lib should be bundled", names.any { it.startsWith(System.mapLibraryName(lib).substringBefore('.')) })
        }
        assertTrue("the NPU plugin should be bundled", names.any { it.contains("openvino_intel_npu_plugin") })
        assertTrue("the NPU backend should be switched on", NativeRuntime.npuBackendsLoaded)
    }

    @Test
    fun generatesOnTheNpu() = runBlocking {
        val model = System.getenv("SPRAAKIE_TEST_LLM_MODEL")?.let(::File)
        NativeRuntime.ensureLoaded(platform)
        assumeTrue(NativeRuntime.hasOpenVino(platform) && NativeRuntime.npu() != null && model?.exists() == true)

        val engine = LlamaEngine(platform, useGpu = { false }, useNpu = { true })
        val start = System.nanoTime()
        val result = engine.withModel(model!!, 2048, 4) { session ->
            session.generate(
                system = "Antwoord kort.", user = "Wat is de hoofdstad van Nederland? Eén woord.",
                template = "", assistantPrefix = "", maxTokens = 16, temperature = 0f, onText = {},
            )
        }
        println("NPU ${(System.nanoTime() - start) / 1_000_000} ms: $result")
        assertTrue("llama should run on the NPU", engine.onNpu)
        assertTrue((result as GenerationResult.Success).text.contains("Amsterdam"))
        engine.release()
    }

    @Test
    fun transcribesWithTheOpenVinoEncoder() = runBlocking {
        NativeRuntime.ensureLoaded(platform)
        assumeTrue(NativeRuntime.openVinoNpu(platform))
        val sample = File(System.getProperty("spraakie.whisperSamples"), "jfk.wav")
        assertTrue("missing $sample", sample.isFile)

        val models = ModelManager(platform.dataDir, CoroutineScope(SupervisorJob() + Dispatchers.IO), NpuEncoderKind.OPEN_VINO)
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
        assertTrue(OpenVinoEncoder.isInstalled(model))

        val pcm = File(platform.cacheDir, "jfk.pcm")
        platform.decodeAudio(FilePickedFile(sample), pcm) {}

        // With a GPU, whisper's tensors live in GPU memory: the encoder must copy through host memory.
        val gpu = NativeRuntime.gpus().isNotEmpty()
        suspend fun run(npu: Boolean): String {
            val engine = WhisperEngine(platform, useGpu = { gpu }, useNpu = { npu })
            val start = System.nanoTime()
            val result = engine.transcribe(model, pcm, "en", 4, false, onProgress = {}, onSegment = {})
            println("${if (npu) "OpenVINO encoder" else "whisper.cpp encoder"}${if (gpu) " + GPU" else ""} ${(System.nanoTime() - start) / 1_000_000} ms: $result")
            assertEquals("OpenVINO encoder in use", npu, engine.onIntelNpu)
            assertFalse(engine.intelNpuFailed)
            engine.release()
            return (result as TranscriptionResult.Success).text
        }
        val withNpu = run(true)
        val withoutNpu = run(false)
        for (text in listOf(withNpu, withoutNpu)) {
            assertTrue(text, text.lowercase().contains("ask not what your country can do for you"))
        }
        models.deleteEncoder(spec)
        assertFalse(OpenVinoEncoder.isInstalled(model))
    }
}
