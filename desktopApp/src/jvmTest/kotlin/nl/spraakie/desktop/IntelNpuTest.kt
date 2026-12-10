package nl.spraakie.desktop

import kotlinx.coroutines.runBlocking
import nl.spraakie.engine.GenerationResult
import nl.spraakie.engine.LlamaEngine
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.platform.DesktopPlatform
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
}
