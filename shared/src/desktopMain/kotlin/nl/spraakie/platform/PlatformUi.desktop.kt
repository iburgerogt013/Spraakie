package nl.spraakie.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.NetworkInterface

/** Extensions offered in the file dialog per kind of file. */
internal fun extensionsFor(kind: PickKind): List<String> = when (kind) {
    PickKind.AUDIO -> listOf("wav", "mp3", "m4a", "aac", "ogg", "opus", "flac", "aiff", "aif", "wma", "webm")
    PickKind.SPEECH_MODEL -> listOf("bin")
    PickKind.LANGUAGE_MODEL -> listOf("gguf")
}

@Composable
actual fun rememberFilePicker(kind: PickKind, onPicked: (PickedFile) -> Unit): () -> Unit {
    val callback = rememberUpdatedState(onPicked)
    return remember(kind) {
        {
            val title = when (kind) {
                PickKind.AUDIO -> "Audiobestand kiezen"
                PickKind.SPEECH_MODEL -> "Whisper-model kiezen (.bin)"
                PickKind.LANGUAGE_MODEL -> "Taalmodel kiezen (.gguf)"
            }
            val extensions = extensionsFor(kind)
            val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
                setFilenameFilter { _, name -> extensions.any { name.lowercase().endsWith(".$it") } }
                // Windows ignores FilenameFilter; a wildcard pattern works there.
                if (DesktopOs.current == DesktopOs.WINDOWS) file = extensions.joinToString(";") { "*.$it" }
                isVisible = true
            }
            val chosen = dialog.files.firstOrNull() ?: dialog.file?.let { File(dialog.directory, it) }
            if (chosen != null && chosen.isFile) callback.value(FilePickedFile(chosen))
        }
    }
}

/** Desktop operating systems ask for microphone access themselves when recording starts. */
@Composable
actual fun rememberMicrophoneAccess(onGranted: () -> Unit): () -> Unit {
    val callback = rememberUpdatedState(onGranted)
    return remember { { callback.value() } }
}

@Composable
actual fun KeepScreenOn(enabled: Boolean) {
    // Desktops do not lock the screen while an app is busy in the same way; nothing to do.
}

@Composable
actual fun rememberIsOnline(): State<Boolean> {
    val state = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            state.value = withContext(Dispatchers.IO) { hasNetwork() }
            delay(5_000)
        }
    }
    return state
}

/** True when a non-loopback network interface is up with an address (cheap, no traffic). */
internal fun hasNetwork(): Boolean = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().any { nif ->
        nif.isUp && !nif.isLoopback && !nif.isVirtual && nif.inetAddresses.toList().any { !it.isLinkLocalAddress }
    }
}.getOrDefault(false)
