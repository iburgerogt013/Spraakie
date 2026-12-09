package nl.spraakie.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.runBlocking
import nl.spraakie.AppContainer
import nl.spraakie.platform.DesktopPlatform
import nl.spraakie.ui.SpraakieRoot
import nl.spraakie.ui.theme.SpraakieTheme
import java.io.File

fun main() {
    // Packaged apps get their native libraries from the app's resources folder (set by Compose).
    val nativeDir = System.getProperty("compose.application.resources.dir")
        ?: System.getProperty("spraakie.nativeDir")
        ?: File("native-libs").absolutePath
    val container = AppContainer(DesktopPlatform(nativeDir))
    runBlocking { container.notes.load() }
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Spraakie",
            state = rememberWindowState(width = 480.dp, height = 900.dp),
        ) {
            SpraakieTheme { SpraakieRoot(container) }
        }
    }
}
