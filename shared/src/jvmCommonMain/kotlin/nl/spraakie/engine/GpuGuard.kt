package nl.spraakie.engine

import java.io.File

/**
 * Protects against GPU (or NPU) drivers that crash the app. Until the accelerator has worked once on
 * this computer, a marker file exists while its work runs. If Spraakie stops during that work (crash),
 * the marker is still there at the next start: the accelerator is then switched off until the user
 * turns it on again. [name] keeps the marker files of different accelerators apart ("gpu", "npu").
 *
 * [previousRunCrashed] says how the previous run ended, where the system knows (Android): a run that
 * the user closed or that the system stopped for memory is not held against the accelerator.
 */
class GpuGuard(dir: File, name: String = "gpu", previousRunCrashed: (afterMillis: Long) -> Boolean? = { null }) {
    @PublishedApi
    internal val busyFile = File(dir, "$name-busy")
    private val proven = File(dir, "$name-ok")
    private val blocked = File(dir, "$name-blocked")

    init {
        if (busyFile.exists()) {
            if (runCatching { previousRunCrashed(busyFile.lastModified() - 2_000) }.getOrNull() != false) runCatching { blocked.createNewFile() }
            busyFile.delete()
        }
        // A normal exit (window closed during GPU work) is not a crash. A native crash skips this.
        runCatching { Runtime.getRuntime().addShutdownHook(Thread { busyFile.delete() }) }
    }

    /** True after a crash during GPU work; the GPU stays off until [reset]. */
    val isBlocked: Boolean get() = blocked.exists()

    /** Called when the user turns the GPU on again after a crash. */
    fun reset() {
        blocked.delete()
        busyFile.delete()
    }

    /**
     * Runs GPU work; the first successful run marks the GPU as working on this computer. With
     * [prove] false (loading a driver), a crash still switches it off but success proves nothing yet.
     */
    inline fun <T> watch(gpu: Boolean, prove: Boolean = true, block: () -> T): T {
        if (!gpu) return block()
        val first = begin()
        try {
            val result = block()
            if (first) { if (prove) end() else busyFile.delete() }
            return result
        } catch (t: Throwable) {
            // An error or cancellation in Kotlin is not a driver crash.
            if (first) busyFile.delete()
            throw t
        }
    }

    @PublishedApi
    internal fun begin(): Boolean {
        if (proven.exists()) return false
        runCatching { busyFile.createNewFile() }
        return true
    }

    @PublishedApi
    internal fun end() {
        runCatching { proven.createNewFile() }
        busyFile.delete()
    }
}

/** [GpuGuard.watch] when there is a guard, otherwise just runs [block]. */
inline fun <T> GpuGuard?.watchOrRun(gpu: Boolean, prove: Boolean = true, block: () -> T): T =
    if (this == null) block() else watch(gpu, prove, block)
