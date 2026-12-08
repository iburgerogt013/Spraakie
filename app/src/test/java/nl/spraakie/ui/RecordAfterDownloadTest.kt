package nl.spraakie.ui

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import nl.spraakie.SpraakieApp
import nl.spraakie.ui.theme.SpraakieTheme
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/**
 * First-run flow: no model yet, "Model kiezen" opens Modellen, a model is downloaded, and the
 * user goes back to Opnemen. The Opnemen tab used to stay stuck on Modellen until a restart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class RecordAfterDownloadTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SpraakieApp>()

    @Before
    fun start() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.container.models.refresh()
        compose.mainClock.autoAdvance = false
        compose.setContent { SpraakieTheme { SpraakieRoot(app.container) } }
        settle()
    }

    /** Lets DataStore/IO work finish and animations run without waiting for infinite ones. */
    private fun settle() = repeat(10) {
        Thread.sleep(50)
        compose.mainClock.advanceTimeBy(100)
    }

    private fun clickTab(label: String) {
        // The bottom bar label is the last node with this text.
        compose.onAllNodesWithText(label).let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        settle()
    }

    private fun finishDownload() {
        File(app.filesDir, "models/ggml-small-q5_1.bin").apply { parentFile!!.mkdirs(); writeText("x") }
        app.container.models.refresh()
        settle()
    }

    private fun assertOnRecordScreen() {
        val texts = compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString() }
        assertTrue("Niet op Opnemen, wel: ${texts.take(6)}", texts.any { it.contains("Wat wil je vastleggen?") })
    }

    @Test
    fun recordWorksAfterDownloadingViaModelKiezen() {
        compose.onNodeWithText("Model kiezen").performClick()
        settle()
        finishDownload()
        clickTab("Opnemen")
        assertOnRecordScreen()
        compose.onNodeWithContentDescription("Start opname").assertIsEnabled().performClick()
        settle()
        compose.onNodeWithContentDescription("Stop opname").assertExists()
    }

    @Test
    fun opnemenTabWorksAfterModelKiezenAndNotities() {
        compose.onNodeWithText("Model kiezen").performClick()
        settle()
        finishDownload()
        clickTab("Notities")
        clickTab("Opnemen")
        assertOnRecordScreen()
    }

    @Test
    fun opnemenTabWorksAfterModelKiezenWithoutDownload() {
        compose.onNodeWithText("Model kiezen").performClick()
        settle()
        clickTab("Opnemen")
        assertOnRecordScreen()
    }

    @Test
    fun opnemenTabWorksAfterModellenTab() {
        clickTab("Modellen")
        finishDownload()
        clickTab("Opnemen")
        assertOnRecordScreen()
    }
}
