package nl.spraakie

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.spraakie.data.NotesRepository
import nl.spraakie.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.spraakie.engine.CrashReport
import nl.spraakie.engine.GpuGuard
import nl.spraakie.engine.LlamaEngine
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.engine.SpeakerDiarizer
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.model.ModelManager
import nl.spraakie.model.NpuEncoderKind
import nl.spraakie.platform.Platform
import nl.spraakie.summary.Summarizer

/** Simple manual dependency container, created once per process. */
class AppContainer(val platform: Platform) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(platform.settingsFile)
    val notes = NotesRepository(platform.dataDir)
    val models = ModelManager(platform.dataDir, scope, platform.npuEncoder ?: NpuEncoderKind.CORE_ML)

    /** Report of an unexpected stop. Collected first: the guards below clear their markers. */
    val crashReport = CrashReport(platform.dataDir).also { it.collect(platform) }

    /** Switches the GPU off after a crash during GPU work (see [GpuGuard]). */
    val gpuGuard = GpuGuard(platform.dataDir, "gpu", platform::previousRunCrashed)

    /** GPU on in the settings and not blocked after a crash. Read when a model is loaded. */
    fun gpuEnabled(): Boolean = !gpuGuard.isBlocked && runBlocking { settings.settings.first().gpu }

    /** The same protection for the NPU: the Neural Engine on a Mac, Hexagon on Snapdragon phones, Intel's NPU. */
    val npuGuard = GpuGuard(platform.dataDir, "npu", platform::previousRunCrashed)

    /** NPU on in the settings and not blocked after a crash. Read when a model is loaded. */
    fun npuEnabled(): Boolean = !npuGuard.isBlocked && runBlocking { settings.settings.first().npu }

    init {
        NativeRuntime.gpuAllowed = ::gpuEnabled
        NativeRuntime.npuAllowed = ::npuEnabled
        NativeRuntime.gpuGuard = gpuGuard
        NativeRuntime.npuGuard = npuGuard
        NativeRuntime.logFile = crashReport.nativeLog
    }

    val whisper = WhisperEngine(platform, ::gpuEnabled, gpuGuard, ::npuEnabled, npuGuard)
    val llama = LlamaEngine(platform, ::gpuEnabled, gpuGuard, ::npuEnabled, npuGuard)
    val diarizer = SpeakerDiarizer(platform)
    val summarizer = Summarizer(llama, models)
}
