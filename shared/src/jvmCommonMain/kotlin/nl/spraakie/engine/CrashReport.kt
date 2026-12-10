package nl.spraakie.engine

import nl.spraakie.BuildInfo
import nl.spraakie.platform.Platform
import java.io.File

/**
 * Keeps a short report when Spraakie stopped unexpectedly, so the user can pass it on: how the system
 * says the app stopped (Android) and the last messages of the speech and language engines, which are
 * written to [nativeLog] while the app runs. Collected at startup, before the engines start (they
 * empty the log) and before [GpuGuard] clears its markers.
 */
class CrashReport(private val dir: File) {
    private val file = File(dir, "crash-report.txt")
    private val seen = File(dir, "crash-report.seen")

    /** Where the engines write their messages while the app runs (emptied at each start). */
    val nativeLog = File(dir, "native-log.txt")

    /** The report of the last unexpected stop, or null. */
    val text: String? get() = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * A report of the current run, to pass on when something does not work without a crash (e.g.
     * the NPU does not start): the engines' messages and the system's log of the app.
     */
    fun currentRun(platform: Platform): String = buildString {
        appendLine("Spraakie ${BuildInfo.VERSION_NAME} (build ${BuildInfo.VERSION_CODE}), ${platform.deviceDescription}")
        appendLine()
        appendLine("Meldingen van Spraakie:")
        runCatching { nativeLog.readLines() }.getOrDefault(emptyList()).takeLast(200).forEach { appendLine(it) }
        platform.systemLog()?.let { log ->
            appendLine()
            appendLine("Logboek van het systeem:")
            log.lines().takeLast(600).forEach { appendLine(it) }
        }
    }.take(60_000)

    fun dismiss() {
        file.delete()
    }

    /** Looks at how the previous run ended and keeps a report if it crashed or stopped during GPU/NPU work. */
    fun collect(platform: Platform) {
        runCatching {
            val busy = listOf("gpu", "npu").filter { File(dir, "$it-busy").exists() }
            val after = runCatching { seen.readText().trim().toLong() }.getOrDefault(0L)
            val exit = platform.previousExit(after)
            if (exit != null) seen.writeText(exit.timestamp.toString())
            if (exit?.crashed != true && busy.isEmpty()) return
            val report = buildString {
                appendLine("Spraakie ${BuildInfo.VERSION_NAME} (build ${BuildInfo.VERSION_CODE}), ${platform.deviceDescription}")
                if (busy.isNotEmpty()) appendLine("Bezig met: ${busy.joinToString { it.uppercase() }}")
                appendLine()
                appendLine(exit?.summary ?: "Het systeem meldt niet hoe de app stopte.")
                val log = runCatching { nativeLog.readLines() }.getOrDefault(emptyList())
                if (log.isNotEmpty()) {
                    appendLine()
                    appendLine("Laatste meldingen:")
                    log.takeLast(120).forEach { appendLine(it) }
                }
            }
            file.writeText(report.take(MAX_CHARS))
        }
    }

    private companion object {
        const val MAX_CHARS = 24_000
    }
}

/** How the app last stopped, as the system records it. */
data class PreviousExit(
    val timestamp: Long,
    /** True for a crash or a hang, false for being closed or stopped by the system, null when unclear. */
    val crashed: Boolean?,
    /** Readable details for a crash report. */
    val summary: String,
)
