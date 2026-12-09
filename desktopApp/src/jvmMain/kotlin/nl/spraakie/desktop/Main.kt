package nl.spraakie.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.runBlocking
import nl.spraakie.AppContainer
import nl.spraakie.BuildInfo
import nl.spraakie.platform.DesktopPlatform
import nl.spraakie.ui.SpraakieRoot
import nl.spraakie.ui.components.DeviceWords
import nl.spraakie.ui.components.LocalDeviceWords
import nl.spraakie.ui.theme.SpraakieTheme
import org.jetbrains.skia.Image
import java.awt.Dimension
import java.io.File

/** Folder with the bundled native libraries: set by the packaged app, or the dev build output. */
fun nativeLibraryDir(): String =
    System.getProperty("compose.application.resources.dir")
        ?: System.getProperty("spraakie.nativeDir")
        ?: File("native-libs").absolutePath

fun main() {
    val container = AppContainer(DesktopPlatform(nativeLibraryDir()))
    runBlocking { container.notes.load() }
    val icon = Thread.currentThread().contextClassLoader.getResourceAsStream("spraakie.png")?.use {
        BitmapPainter(Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap())
    }

    application {
        val state = rememberWindowState(size = DpSize(1100.dp, 820.dp), position = WindowPosition.PlatformDefault)
        Window(
            onCloseRequest = {
                runBlocking {
                    container.llama.release()
                    container.whisper.release()
                }
                exitApplication()
            },
            title = "Spraakie ${BuildInfo.VERSION_NAME}",
            icon = icon,
            state = state,
        ) {
            window.minimumSize = Dimension(420, 640)
            CompositionLocalProvider(LocalDeviceWords provides DeviceWords.COMPUTER) {
                SpraakieTheme { SpraakieRoot(container) }
            }
        }
    }
}
