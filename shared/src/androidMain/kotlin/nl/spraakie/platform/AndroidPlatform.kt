package nl.spraakie.platform

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import nl.spraakie.audio.AndroidAudioRecorder
import nl.spraakie.audio.AudioDecoder
import nl.spraakie.engine.PreviousExit
import nl.spraakie.engine.Tombstone
import java.io.File
import java.io.InputStream

class AndroidPlatform(context: Context) : Platform {
    private val context: Context = context.applicationContext

    override val name = "Android"
    override val dataDir: File get() = context.filesDir
    override val cacheDir: File get() = context.cacheDir

    // Same location as the preferencesDataStore delegate used before, so settings are kept.
    override val settingsFile: File get() = File(context.filesDir, "datastore/settings.preferences_pb")
    override val nativeLibraryDir: String get() = context.applicationInfo.nativeLibraryDir
    override val deviceDescription: String
        get() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"

    override fun loadNativeLibrary(name: String) = System.loadLibrary(name)

    /**
     * Asks Android (11 and later) why the app last stopped. Being swiped away, closed by the user or
     * stopped to free memory is not a crash; a crash in Kotlin or native code, an app that hung (ANR)
     * or a fatal signal is.
     */
    override fun previousExit(afterMillis: Long): PreviousExit? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val last = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 1) }
            .getOrNull()?.firstOrNull() ?: return null
        if (last.timestamp <= afterMillis) return null
        val crashed = when (last.reason) {
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true
            // SIGKILL comes from the system or the user stopping the app; other signals are crashes.
            ApplicationExitInfo.REASON_SIGNALED -> last.status != 9
            ApplicationExitInfo.REASON_UNKNOWN -> null
            else -> false
        }
        val summary = buildString {
            appendLine("Gestopt: ${java.util.Date(last.timestamp)}")
            appendLine("Reden: ${reasonName(last.reason)} (${last.reason}), status ${last.status}")
            last.description?.takeIf { it.isNotBlank() }?.let { appendLine("Beschrijving: $it") }
            appendLine("Geheugen: PSS ${last.pss / 1024} MB, RSS ${last.rss / 1024} MB, belang ${last.importance}")
            val bytes = runCatching { last.traceInputStream?.use { readAtMost(it, 8 shl 20) } }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val tombstone = if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) Tombstone.describe(bytes) else null
                if (tombstone != null) {
                    appendLine(tombstone)
                } else {
                    appendLine("Spoor:")
                    traceLines(bytes).forEach { appendLine("  $it") }
                }
            }
        }.trimEnd()
        return PreviousExit(last.timestamp, crashed, summary)
    }

    /** The last log messages of this app: Android lets an app read its own part of logcat. */
    override fun systemLog(): String? = runCatching {
        val process = ProcessBuilder("logcat", "-d", "-t", "800", "-v", "time", "--pid=${android.os.Process.myPid()}")
            .redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        text.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun readAtMost(input: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (out.size() < limit) {
            val n = input.read(chunk, 0, minOf(chunk.size, limit - out.size()))
            if (n < 0) break
            out.write(chunk, 0, n)
        }
        return out.toByteArray()
    }

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "zelf afgesloten"
        ApplicationExitInfo.REASON_SIGNALED -> "signaal"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "te weinig geheugen"
        ApplicationExitInfo.REASON_CRASH -> "crash (Kotlin)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash (native code)"
        ApplicationExitInfo.REASON_ANR -> "reageerde niet (ANR)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "starten mislukt"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "toestemming gewijzigd"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "te veel gebruik van het systeem"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "door de gebruiker gestopt"
        ApplicationExitInfo.REASON_USER_STOPPED -> "gebruiker gestopt"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "afhankelijkheid gestopt"
        ApplicationExitInfo.REASON_OTHER -> "anders"
        else -> "onbekend"
    }

    /**
     * The readable parts of a crash trace (for native crashes a tombstone in protobuf form): the lines
     * that name a library, an assertion or a signal, enough to see where it went wrong.
     */
    private fun traceLines(bytes: ByteArray): List<String> {
        val runs = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.length >= 5) runs += current.toString().trim()
            current.setLength(0)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xff
            if (c in 0x20..0x7e) current.append(c.toChar()) else flush()
        }
        flush()
        val keys = listOf(".so", "ggml", "assert", "abort", "signal", "sig", "fault", ".cpp", ".c:", "exception",
            "error", "spraakie", "whisper", "llama", "opencl", "adreno", "kgsl", "hexagon", "htp", "at ")
        return runs.filter { line -> keys.any { line.lowercase().contains(it) } }
            .distinct().take(80).map { it.take(300) }
    }

    /**
     * The Hexagon NPU programs (libggml-htp-v73…v85.so) ship as assets: they are not ARM code. The NPU
     * driver loads them from a normal folder, so they are copied to app storage once per app version.
     */
    override fun npuProgramDir(): String? {
        val names = runCatching { context.assets.list("htp") }.getOrNull()
            ?.filter { it.startsWith("libggml-htp-") && it.endsWith(".so") }.orEmpty()
        if (names.isEmpty()) return null
        val dir = File(context.filesDir, "htp").apply { mkdirs() }
        val stamp = File(dir, ".version")
        @Suppress("DEPRECATION")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (!stamp.exists() || stamp.readText() != version || names.any { !File(dir, it).exists() }) {
            for (name in names) {
                val target = File(dir, name)
                val part = File(dir, "$name.part")
                context.assets.open("htp/$name").use { input -> part.outputStream().use { input.copyTo(it) } }
                if (!part.renameTo(target)) {
                    target.delete()
                    part.renameTo(target)
                }
            }
            stamp.writeText(version)
        }
        return dir.absolutePath
    }

    override fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun share(title: String, text: String): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, "Delen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    override fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun sendEmail(to: String, subject: String, body: String): Boolean = try {
        context.startActivity(emailIntent(to, subject, body).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    override fun createAudioRecorder(): AudioRecorder = AndroidAudioRecorder()

    override suspend fun decodeAudio(source: PickedFile, output: File, onProgress: (Float) -> Unit) {
        val uri = (source as UriPickedFile).uri
        AudioDecoder.decodeToPcm16(context, uri, output, onProgress)
    }

    companion object {
        /** Only e-mail apps answer ACTION_SENDTO with a mailto: address. */
        fun emailIntent(to: String, subject: String, body: String): Intent =
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
            }
    }
}

/** A document the user picked with the system file picker. */
class UriPickedFile(private val context: Context, val uri: Uri) : PickedFile {
    override val name: String?
        get() = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    override fun open(): InputStream =
        requireNotNull(context.contentResolver.openInputStream(uri)) { "Bestand kon niet worden geopend." }
}
