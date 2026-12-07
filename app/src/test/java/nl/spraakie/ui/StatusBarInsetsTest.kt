package nl.spraakie.ui

import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import nl.spraakie.SpraakieApp
import nl.spraakie.ui.theme.SpraakieTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Edge-to-edge regression test: the top bar must start below the status bar,
 * not be drawn underneath the clock and battery icons.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class StatusBarInsetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun topBarStartsBelowStatusBar() {
        val app = ApplicationProvider.getApplicationContext<SpraakieApp>()
        compose.mainClock.autoAdvance = false
        compose.setContent { SpraakieTheme(darkTheme = true) { SpraakieRoot(app.container) } }

        val statusBarPx = 120 // 40dp at xxhdpi
        compose.runOnUiThread {
            val activity = compose.activity
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            val composeView = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBarPx, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 72))
                .build()
            ViewCompat.dispatchApplyWindowInsets(composeView, insets)
        }
        compose.mainClock.advanceTimeBy(1_000)

        val badgeTop = compose
            .onNodeWithContentDescription("Alles draait lokaal op dit toestel. Tik voor details.")
            .getBoundsInRoot().top
        assertTrue("badge top $badgeTop should be below the 40dp status bar", badgeTop >= 40.dp)

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(dir, "6-statusbalk.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
