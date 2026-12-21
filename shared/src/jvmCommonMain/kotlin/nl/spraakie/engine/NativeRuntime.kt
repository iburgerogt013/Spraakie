package nl.spraakie.engine

import nl.spraakie.platform.Platform

/** A GPU that ggml can use, e.g. "NVIDIA GeForce RTX 4060" via Vulkan. */
data class GpuDevice(val name: String, val description: String, val memoryMb: Long, val integrated: Boolean) {
    /** "NVIDIA GeForce RTX 4060 · 8 GB (Vulkan)" */
    val label: String
        get() {
            val api = name.takeWhile { it.isLetter() }.ifBlank { name }
            val memory = if (memoryMb >= 1024) " · ${(memoryMb + 512) / 1024} GB" else ""
            return "${description.ifBlank { name }}$memory ($api)"
        }

    companion object {
        /** Parses the native list: one device per line, "gpu|igpu<TAB>name<TAB>description<TAB>MiB". */
        fun parse(text: String): List<GpuDevice> = text.lineSequence().mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 4) null else GpuDevice(f[1], f[2].trim(), f[3].toLongOrNull() ?: 0, f[0] == "igpu")
        }.toList()
    }
}

/**
 * Loads the native inference runtime (llama.cpp + whisper.cpp on a shared ggml). Everything runs on
 * this device, on its processor and, where available, its GPU or NPU; nothing is sent anywhere.
 */
object NativeRuntime {
    @Volatile
    private var loaded = false

    /** Decides at load time whether the GPU backends are loaded at all. Set by the app at startup. */
    @Volatile
    var gpuAllowed: () -> Boolean = { true }

    /** Whether the GPU backends were loaded in this process (turning the GPU on later needs a restart). */
    @Volatile
    var gpuBackendsLoaded = false
        private set

    /** Decides at load time whether the NPU backend (Snapdragon phones, Intel Core Ultra) is loaded. Set by the app. */
    @Volatile
    var npuAllowed: () -> Boolean = { true }

    /** Crash protection while the GPU and NPU drivers load (set by the app). */
    @Volatile
    var gpuGuard: GpuGuard? = null

    @Volatile
    var npuGuard: GpuGuard? = null

    /** File the engines write their messages to while the app runs, for crash reports (set by the app). */
    @Volatile
    var logFile: java.io.File? = null

    /** Whether the NPU backend was loaded in this process (turning the NPU on later needs a restart). */
    @Volatile
    var npuBackendsLoaded = false
        private set

    fun ensureLoaded(platform: Platform) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            platform.loadNativeLibrary("spraakie")
            val gpu = runCatching { gpuAllowed() }.getOrDefault(false)
            val npu = runCatching { npuAllowed() }.getOrDefault(false)
            val npuPrograms = if (npu) runCatching { platform.npuProgramDir() }.getOrNull() else null
            gpuGuard.watchOrRun(gpu, prove = false) {
                npuGuard.watchOrRun(npu, prove = false) {
                    nativeInit(platform.nativeLibraryDir, gpu, npu, npuPrograms, logFile?.absolutePath)
                }
            }
            gpuBackendsLoaded = gpu
            npuBackendsLoaded = npu
            loaded = true
        }
    }

    fun llamaVersion(): String = nativeLlamaVersion()
    fun whisperVersion(): String = nativeWhisperVersion()
    fun systemInfo(): String = nativeSystemInfo()

    /** GPUs found in this process, dedicated ones first. Empty when none or when the GPU is off. */
    fun gpus(): List<GpuDevice> = GpuDevice.parse(nativeGpuDevices()).sortedBy { it.integrated }

    /** Whether this build can run whisper's encoder on the Neural Engine (macOS on an Apple chip). */
    fun hasNeuralEngine(platform: Platform): Boolean {
        ensureLoaded(platform)
        return nativeHasCoreMl()
    }

    /** Whether this build can use the Hexagon NPU of Snapdragon phones. */
    fun hasHexagon(platform: Platform): Boolean {
        ensureLoaded(platform)
        return nativeHasHexagon()
    }

    /** Whether this build can use the NPU of Intel Core Ultra processors (x64 Windows and Linux). */
    fun hasOpenVino(platform: Platform): Boolean {
        ensureLoaded(platform)
        return nativeHasOpenVino()
    }

    /** Whether OpenVINO found an Intel NPU in this process (false when the NPU is off). */
    fun openVinoNpu(platform: Platform): Boolean {
        ensureLoaded(platform)
        return npuBackendsLoaded && nativeHasOpenVinoNpu()
    }

    /**
     * The NPU in use for summaries, e.g. "Qualcomm Hexagon (HTP0)" or "Intel(R) AI Boost (OpenVINO)";
     * null when there is none or the NPU is off. The first call opens a session on the NPU, so call
     * it off the main thread.
     */
    fun npu(): String? = npuGuard.watchOrRun(npuBackendsLoaded, prove = false) { nativeNpuDevice() }.takeIf { it.isNotBlank() }

    private external fun nativeHasCoreMl(): Boolean
    private external fun nativeHasHexagon(): Boolean
    private external fun nativeHasOpenVino(): Boolean
    private external fun nativeHasOpenVinoNpu(): Boolean
    /**
     * Why an NPU that was found could not be used (e.g. its program did not load); null when it works,
     * when there is none or when the NPU is off. Call after [npu].
     */
    fun npuError(): String? = if (!npuBackendsLoaded) null else nativeNpuError().takeIf { it.isNotBlank() }
        ?.replace(" (see log for details)", "")?.replace("ggml-hex: ", "")

    private external fun nativeNpuDevice(): String
    private external fun nativeNpuError(): String
    private external fun nativeInit(nativeLibDir: String, loadGpu: Boolean, loadNpu: Boolean, npuProgramDir: String?, logFile: String?)
    private external fun nativeGpuDevices(): String
    private external fun nativeSystemInfo(): String
    private external fun nativeLlamaVersion(): String
    private external fun nativeWhisperVersion(): String
}
