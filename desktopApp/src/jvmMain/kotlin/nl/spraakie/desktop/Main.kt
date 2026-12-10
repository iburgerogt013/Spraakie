package nl.spraakie.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.launch
import nl.spraakie.data.Settings
import nl.spraakie.data.SettingsRepository
import java.awt.GraphicsEnvironment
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

    // HiDPI: extra scaling where Java does not see the desktop's scale (common on Linux).
    val autoScale = DesktopScale.extraFactor()

    application {
        // -Dspraakie.window=1920x1080 opens at an exact size at the top-left (used for store screenshots).
        val fixed = System.getProperty("spraakie.window")?.split("x")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }
        val state = rememberWindowState(
            size = fixed?.let { DpSize(it[0].dp, it[1].dp) } ?: initialWindowSize(autoScale),
            position = if (fixed != null) WindowPosition(0.dp, 0.dp) else WindowPosition.PlatformDefault,
        )
        val scope = rememberCoroutineScope()
        val settings by container.settings.settings.collectAsState(Settings())
        fun zoom(step: Int) = scope.launch { container.settings.setZoom(nextZoom(settings.zoom, step)) }
        Window(
            onCloseRequest = {
                runBlocking {
                    container.llama.release()
                    container.whisper.release()
                }
                exitApplication()
            },
            title = "Spraakie ${BuildInfo.VERSION_NAME}",
            undecorated = fixed != null,
            icon = icon,
            state = state,
            // Ctrl/Cmd + and - zoom like a browser; Ctrl/Cmd 0 resets.
            onPreviewKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return@Window false
                when (e.key) {
                    Key.Equals, Key.Plus, Key.NumPadAdd -> { zoom(+1); true }
                    Key.Minus, Key.NumPadSubtract -> { zoom(-1); true }
                    Key.Zero, Key.NumPad0 -> { zoom(0); true }
                    else -> false
                }
            },
        ) {
            window.minimumSize = Dimension((420 * autoScale).toInt(), (640 * autoScale).toInt())
            val base = LocalDensity.current
            val factor = autoScale * settings.zoom / 100f
            CompositionLocalProvider(
                LocalDensity provides Density(base.density * factor, base.fontScale),
                LocalDeviceWords provides DeviceWords.COMPUTER,
            ) {
                SpraakieTheme { SpraakieRoot(container) }
            }
        }
    }
}

/** 1100×820 at normal scale, larger on HiDPI, but never more than 90% of the screen. */
private fun initialWindowSize(scale: Float): DpSize {
    val screen = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
    val w = (1100 * scale).coerceAtMost((screen?.width ?: 10_000) * 0.9f)
    val h = (820 * scale).coerceAtMost((screen?.height ?: 10_000) * 0.9f)
    return DpSize(w.dp, h.dp)
}

/** Next zoom step up (+1) or down (-1); 0 resets to 100%. */
internal fun nextZoom(current: Int, step: Int): Int {
    val steps = SettingsRepository.zoomSteps
    return when {
        step == 0 -> 100
        step > 0 -> steps.firstOrNull { it > current } ?: steps.last()
        else -> steps.lastOrNull { it < current } ?: steps.first()
    }
}
