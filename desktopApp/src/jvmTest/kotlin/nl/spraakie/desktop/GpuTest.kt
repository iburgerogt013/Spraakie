package nl.spraakie.desktop

import kotlinx.coroutines.runBlocking
import nl.spraakie.engine.GenerationResult
import nl.spraakie.engine.GpuGuard
import nl.spraakie.engine.LlamaEngine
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
 * GPU acceleration. Lists the GPUs ggml finds; when there is one and test models are given
 * (SPRAAKIE_TEST_WHISPER_MODEL + SPRAAKIE_TEST_PCM, SPRAAKIE_TEST_LLM_MODEL), transcribes and
 * generates on the GPU and on the CPU and compares. Without a real GPU, Mesa's software Vulkan
 * (lavapipe) also works for this test.
 */
class GpuTest {
    private val platform = DesktopPlatform(
        nativeLibraryDir = System.getProperty("spraakie.nativeDir"),
        dataDirOverride = Files.createTempDirectory("spraakie-gpu").toFile(),
    )

    @Test
    fun listsGpus() {
        NativeRuntime.ensureLoaded(platform)
        val gpus = NativeRuntime.gpus()
        println("GPUs: ${gpus.ifEmpty { "none" }}")
        gpus.forEach { println("  ${it.label}") }
        // CI on Linux sets this with Mesa's software Vulkan: the Vulkan backend must load and work.
        if (System.getenv("SPRAAKIE_EXPECT_GPU") == "1") assertTrue("a GPU should be found", gpus.isNotEmpty())
    }

    @Test
    fun transcribesOnTheGpuLikeOnTheCpu() = runBlocking {
        val model = System.getenv("SPRAAKIE_TEST_WHISPER_MODEL")?.let(::File)
        val pcm = System.getenv("SPRAAKIE_TEST_PCM")?.let(::File)
        NativeRuntime.ensureLoaded(platform)
        assumeTrue(NativeRuntime.gpus().isNotEmpty() && model?.exists() == true && pcm?.exists() == true)

        suspend fun run(gpu: Boolean): Pair<String, Boolean> {
            val engine = WhisperEngine(platform, useGpu = { gpu })
            val start = System.nanoTime()
            val result = engine.transcribe(model!!, pcm!!, "en", 4, false, onProgress = {}, onSegment = {})
            println("${if (gpu) "GPU" else "CPU"} ${(System.nanoTime() - start) / 1_000_000} ms: $result")
            val onGpu = engine.onGpu
            engine.release()
            return (result as TranscriptionResult.Success).text to onGpu
        }
        val (gpuText, usedGpu) = run(true)
        val (cpuText, usedGpuForCpu) = run(false)
        assertTrue("whisper should run on the GPU", usedGpu)
        assertFalse(usedGpuForCpu)
        assertTrue(gpuText.contains("country", ignoreCase = true))
        assertEquals(words(cpuText), words(gpuText))
    }

    @Test
    fun generatesOnTheGpu() = runBlocking {
        val model = System.getenv("SPRAAKIE_TEST_LLM_MODEL")?.let(::File)
        NativeRuntime.ensureLoaded(platform)
        assumeTrue(NativeRuntime.gpus().isNotEmpty() && model?.exists() == true)

        val engine = LlamaEngine(platform, useGpu = { true })
        val result = engine.withModel(model!!, 2048, 4) { session ->
            session.generate(
                system = "Antwoord kort.", user = "Wat is de hoofdstad van Nederland? Eén woord.",
                template = "", assistantPrefix = "", maxTokens = 16, temperature = 0f, onText = {},
            )
        }
        println("GPU: $result")
        assertTrue("llama should run on the GPU", engine.onGpu)
        assertTrue((result as GenerationResult.Success).text.contains("Amsterdam"))
        engine.release()
    }

    @Test
    fun guardSwitchesTheGpuOffAfterACrash() {
        val dir = Files.createTempDirectory("guard").toFile()
        // First GPU run never finishes: as if the driver crashed the app.
        File(dir, "gpu-busy").createNewFile()
        val afterCrash = GpuGuard(dir)
        assertTrue(afterCrash.isBlocked)
        afterCrash.reset()
        assertFalse(GpuGuard(dir).isBlocked)

        // A successful run proves the GPU; later runs leave no marker behind.
        val guard = GpuGuard(dir)
        guard.watch(true) { assertTrue(File(dir, "gpu-busy").exists()) }
        assertFalse(File(dir, "gpu-busy").exists())
        guard.watch(true) { assertFalse(File(dir, "gpu-busy").exists()) }
        assertFalse(GpuGuard(dir).isBlocked)
    }

    @Test
    fun guardProvesTheGpuPerModel() {
        val dir = Files.createTempDirectory("guard").toFile()
        val guard = GpuGuard(dir)
        guard.watch(true, work = "whisper-ggml-base.bin") {}
        // Proven for that model: no marker next time.
        guard.watch(true, work = "whisper-ggml-base.bin") { assertFalse(File(dir, "gpu-busy").exists()) }
        // Another model is watched until it has worked once.
        guard.watch(true, work = "whisper-ggml-small-q5_1.bin") { assertTrue(File(dir, "gpu-busy").exists()) }
    }

    @Test
    fun guardAsksHowTheAppStopped() {
        val dir = Files.createTempDirectory("guard").toFile()
        val busy = File(dir, "gpu-busy")
        // Closed by the user or stopped by the system during GPU work: the GPU stays on.
        busy.createNewFile()
        assertFalse(GpuGuard(dir, "gpu") { false }.isBlocked)
        assertFalse(busy.exists())
        // A crash, or no answer from the system: the GPU goes off.
        busy.createNewFile()
        assertTrue(GpuGuard(dir, "gpu") { after -> assertTrue(after > 0); true }.isBlocked)
        GpuGuard(dir).reset()
        busy.createNewFile()
        assertTrue(GpuGuard(dir, "gpu") { null }.isBlocked)
    }

    @Test
    fun cancelledGpuWorkIsNotACrash() {
        val dir = Files.createTempDirectory("guard").toFile()
        runCatching { GpuGuard(dir).watch(true) { error("cancelled") } }
        assertFalse(File(dir, "gpu-busy").exists())
        assertFalse(GpuGuard(dir).isBlocked)
    }

    private fun words(text: String) = text.lowercase().replace(Regex("[^a-z ]"), " ").split(Regex("\\s+")).filter { it.isNotBlank() }
}
