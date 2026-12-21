package nl.spraakie.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import kotlinx.coroutines.flow.StateFlow
import nl.spraakie.engine.PreviousExit
import nl.spraakie.model.NpuEncoderKind
import java.io.File
import java.io.InputStream

/**
 * What the shared code needs from the operating system. Android and desktop (Windows, Linux, macOS)
 * each provide one implementation; everything else in Spraakie is the same on every platform.
 */
interface Platform {
    /** "Android", "Windows", "Linux" or "macOS". */
    val name: String

    /** App-private storage for notes, settings and models. */
    val dataDir: File

    /** Temporary files (audio being processed). */
    val cacheDir: File

    /** DataStore file for the settings. */
    val settingsFile: File

    /** Folder with the native libraries (ggml looks for its CPU backends here). */
    val nativeLibraryDir: String

    /** E.g. "Google Pixel 9, Android 16" or "Windows 11, x64". */
    val deviceDescription: String

    /** True where the user can zoom the whole interface (desktop windows). */
    val supportsZoom: Boolean get() = false

    /**
     * Folder with the programs that run on the NPU itself: on Snapdragon phones the bundled Hexagon
     * programs, ready for the NPU driver; on computers with an Intel NPU the programs OpenVINO
     * compiles for it, kept so that only the first use is slow. Null where the app has none.
     */
    fun npuProgramDir(): String? = null

    /** Which NPU version of the speech models this build can use, if any (Core ML, OpenVINO). */
    val npuEncoder: NpuEncoderKind? get() = null

    /**
     * How the app last stopped, if that was after [afterMillis] and the system records it (Android 11
     * and later); null otherwise.
     */
    fun previousExit(afterMillis: Long): PreviousExit? = null

    /**
     * Whether the app last stopped, at a time after [afterMillis], by a crash (true) or otherwise
     * (false: closed by the user, stopped by the system to free memory). Null when the system does
     * not say.
     */
    fun previousRunCrashed(afterMillis: Long): Boolean? = previousExit(afterMillis)?.crashed

    /** The system's log messages of this app (Android: logcat), for a diagnostic report; null where there are none. */
    fun systemLog(): String? = null

    /** Loads a bundled native library by its short name, e.g. "spraakie". */
    fun loadNativeLibrary(name: String)

    /** Free space for models; 0 when unknown. */
    fun freeBytes(): Long = runCatching { dataDir.usableSpace }.getOrDefault(0L)

    fun copyToClipboard(label: String, text: String)

    /** Opens the system share sheet; returns false where there is none (then the text is copied). */
    fun share(title: String, text: String): Boolean

    fun openUrl(url: String)

    /** Opens the user's e-mail app with a prepared message; false when there is no e-mail app. */
    fun sendEmail(to: String, subject: String, body: String): Boolean

    fun createAudioRecorder(): AudioRecorder

    /** Decodes any supported audio file to 16 kHz mono PCM16 (little endian) in [output]. */
    suspend fun decodeAudio(source: PickedFile, output: File, onProgress: (Float) -> Unit)
}

/** A file the user picked (an Android content URI or a desktop file). */
interface PickedFile {
    val name: String?
    fun open(): InputStream
}

/** Records the microphone to 16 kHz mono PCM16. */
interface AudioRecorder {
    val level: StateFlow<Float>
    val elapsedMs: StateFlow<Long>
    var paused: Boolean

    /** Records until the coroutine is cancelled. */
    suspend fun record(output: File)
}

enum class PickKind { AUDIO, SPEECH_MODEL, LANGUAGE_MODEL }

/** Remembers a launcher for the platform's file picker. */
@Composable
expect fun rememberFilePicker(kind: PickKind, onPicked: (PickedFile) -> Unit): () -> Unit

/** Remembers a launcher that asks for microphone access (where needed) and then calls [onGranted]. */
@Composable
expect fun rememberMicrophoneAccess(onGranted: () -> Unit): () -> Unit

/** Keeps the screen awake while [enabled] (during recording and processing). */
@Composable
expect fun KeepScreenOn(enabled: Boolean)

/** Live "is this device online" state, used to show that processing works without internet. */
@Composable
expect fun rememberIsOnline(): State<Boolean>
