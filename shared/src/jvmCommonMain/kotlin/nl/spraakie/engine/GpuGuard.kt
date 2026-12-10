package nl.spraakie.engine

import java.io.File

/**
 * Protects against GPU drivers that crash the app. Until the GPU has worked once on this computer,
 * a marker file exists while GPU work runs. If Spraakie stops during that work (crash), the marker
 * is still there at the next start: the GPU is then switched off until the user turns it on again.
 */
class GpuGuard(dir: File) {
    @PublishedApi
    internal val busyFile = File(dir, "gpu-busy")
    private val proven = File(dir, "gpu-ok")
    private val blocked = File(dir, "gpu-blocked")

    init {
        if (busyFile.exists()) {
            runCatching { blocked.createNewFile() }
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

    /** Runs GPU work; the first successful run marks the GPU as working on this computer. */
    inline fun <T> watch(gpu: Boolean, block: () -> T): T {
        if (!gpu) return block()
        val first = begin()
        try {
            val result = block()
            if (first) end()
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
inline fun <T> GpuGuard?.watchOrRun(gpu: Boolean, block: () -> T): T = if (this == null) block() else watch(gpu, block)
