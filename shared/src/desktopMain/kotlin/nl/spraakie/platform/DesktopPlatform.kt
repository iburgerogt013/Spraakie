package nl.spraakie.platform

import nl.spraakie.audio.DesktopAudioDecoder
import nl.spraakie.audio.JavaSoundRecorder
import nl.spraakie.model.NpuEncoderKind
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Operating systems the desktop app runs on. */
enum class DesktopOs(val label: String) {
    WINDOWS("Windows"), MACOS("macOS"), LINUX("Linux");

    companion object {
        val current: DesktopOs
            get() {
                val name = System.getProperty("os.name").lowercase()
                return when {
                    name.startsWith("windows") -> WINDOWS
                    name.startsWith("mac") -> MACOS
                    else -> LINUX
                }
            }
    }
}

/**
 * Windows, Linux and macOS. Data lives in the usual per-user application folder:
 * %LOCALAPPDATA%\Spraakie, ~/Library/Application Support/Spraakie or ~/.local/share/spraakie.
 *
 * @param nativeLibraryDir folder with the bundled native libraries (whisper, llama, sherpa-onnx).
 */
class DesktopPlatform(
    override val nativeLibraryDir: String,
    private val os: DesktopOs = DesktopOs.current,
    dataDirOverride: File? = null,
) : Platform {
    override val name: String = os.label
    override val supportsZoom: Boolean get() = true

    override val dataDir: File = (dataDirOverride ?: defaultDataDir(os)).apply { mkdirs() }
    override val cacheDir: File = File(dataDir, "cache").apply { mkdirs() }
    override val settingsFile: File get() = File(dataDir, "settings.preferences_pb")

    /** Macs: Core ML (Neural Engine). x64 Windows and Linux: OpenVINO (Intel NPU). */
    override val npuEncoder: NpuEncoderKind?
        get() = when {
            os == DesktopOs.MACOS -> NpuEncoderKind.CORE_ML
            System.getProperty("os.arch").lowercase() in setOf("amd64", "x86_64") -> NpuEncoderKind.OPEN_VINO
            else -> null
        }

    /** OpenVINO's cache of compiled NPU programs (Intel NPU). */
    override fun npuProgramDir(): String = File(dataDir, "npu-cache").apply { mkdirs() }.absolutePath

    override val deviceDescription: String
        get() = "${System.getProperty("os.name")} ${System.getProperty("os.version")}, ${System.getProperty("os.arch")}"

    /**
     * Loads a bundled library by full path. Its own dependencies are loaded first, also by full path:
     * Windows does not look for a DLL's dependencies next to that DLL, so without this they would
     * not be found.
     */
    override fun loadNativeLibrary(name: String) {
        for (lib in dependencies[name].orEmpty() + name) {
            val file = File(nativeLibraryDir, System.mapLibraryName(lib))
            if (file.exists() || lib == name) System.load(file.absolutePath)
        }
    }

    override fun copyToClipboard(label: String, text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    }

    /** Desktops have no share sheet; the caller copies the text instead. */
    override fun share(title: String, text: String): Boolean = false

    override fun openUrl(url: String) {
        runCatching {
            val uri = URI(url)
            val desktop = Desktop.getDesktop()
            if (url.startsWith("mailto:")) desktop.mail(uri) else desktop.browse(uri)
        }
    }

    override fun sendEmail(to: String, subject: String, body: String): Boolean = runCatching {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.MAIL)) return false
        Desktop.getDesktop().mail(URI(mailtoUri(to, subject, body)))
        true
    }.getOrDefault(false)

    override fun createAudioRecorder(): AudioRecorder = JavaSoundRecorder()

    override suspend fun decodeAudio(source: PickedFile, output: File, onProgress: (Float) -> Unit) =
        DesktopAudioDecoder.decodeToPcm16(this, source, output, onProgress)

    companion object {
        /**
         * Load order: dependencies first. Missing optional ones are skipped. OpenCL.dll (Windows ARM64
         * only) is loaded up front so the OpenCL GPU backend that ggml loads later can find it.
         */
        private val dependencies = mapOf(
            "spraakie" to listOf("OpenCL", "ggml-base", "ggml", "llama"),
            "spraakie-diarize" to listOf("onnxruntime", "sherpa-onnx-c-api"),
        )

        fun defaultDataDir(os: DesktopOs): File {
            val home = System.getProperty("user.home")
            return when (os) {
                DesktopOs.WINDOWS -> File(System.getenv("LOCALAPPDATA") ?: "$home\\AppData\\Local", "Spraakie")
                DesktopOs.MACOS -> File(home, "Library/Application Support/Spraakie")
                DesktopOs.LINUX -> File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "spraakie")
            }
        }

        /** mailto: with percent-encoded fields (spaces as %20, which mail clients expect). */
        fun mailtoUri(to: String, subject: String, body: String): String {
            fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20")
            return "mailto:${enc(to).replace("%40", "@")}?subject=${enc(subject)}&body=${enc(body)}"
        }
    }
}

/** A file chosen in the desktop file dialog. */
class FilePickedFile(val file: File) : PickedFile {
    override val name: String get() = file.name
    override fun open(): InputStream = file.inputStream()
}
