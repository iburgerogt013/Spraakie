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
    override fun previousRunCrashed(afterMillis: Long): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val last = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return null
        // Leave a margin for the clock resolution of the marker file.
        if (last.timestamp < afterMillis - 2_000) return null
        return when (last.reason) {
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true
            // SIGKILL comes from the system or the user stopping the app; other signals are crashes.
            ApplicationExitInfo.REASON_SIGNALED -> last.status != 9
            ApplicationExitInfo.REASON_UNKNOWN -> null
            else -> false
        }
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
