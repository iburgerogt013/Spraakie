package nl.spraakie.screenshots

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.spraakie.SpraakieApp
import nl.spraakie.data.Note
import nl.spraakie.data.Summary
import nl.spraakie.ui.about.AboutScreen
import nl.spraakie.ui.history.HistoryScreen
import nl.spraakie.ui.models.ModelsScreen
import nl.spraakie.ui.note.NoteScreen
import nl.spraakie.ui.record.RecordScreen
import nl.spraakie.ui.theme.SpraakieTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the main screens to PNG files in app/build/screenshots (for review and the README).
 * Uses sample data; no models or native code are needed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SpraakieApp>()

    private fun seed(withModels: Boolean, withSpeakers: Boolean = false) = runBlocking {
        val models = File(app.filesDir, "models").apply { mkdirs() }
        if (withModels) {
            File(models, "ggml-small-q5_1.bin").writeText("x")
            File(models, "gemma-3-1b-it-Q4_K_M.gguf").writeText("x")
        }
        if (withSpeakers) {
            File(models, "nemo_en_titanet_small.onnx").writeText("x")
            File(models, "pyannote-segmentation-3.0-int8.onnx").writeText("x")
            app.container.settings.setDiarize(true)
            app.container.notes.load()
            app.container.notes.upsert(speakerNote)
        }
        app.container.models.refresh()
        app.container.notes.load()
        app.container.notes.upsert(sampleNote)
        app.container.notes.upsert(
            Note("n2", sampleNote.createdAt - 86_400_000, "Boodschappen en ideeën voor het weekend",
                "Niet vergeten: eieren, spinazie en verse basilicum. Zaterdag misschien naar de markt.", 41_000),
        )
    }

    private fun shoot(name: String, darkTheme: Boolean = false, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { SpraakieTheme(darkTheme = darkTheme) { content() } }
        compose.mainClock.advanceTimeBy(1_500)
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun record() {
        seed(withModels = true)
        shoot("1-opnemen") { RecordScreen(app.container, {}, {}, {}) }
    }

    @Test
    fun recordWithoutModel() {
        seed(withModels = false)
        shoot("1b-opnemen-zonder-model") { RecordScreen(app.container, {}, {}, {}) }
    }

    @Test
    fun note() {
        seed(withModels = true)
        shoot("2-notitie") { NoteScreen(app.container, sampleNote.id, {}, {}, {}) }
    }

    @Test
    fun noteDark() {
        seed(withModels = true)
        shoot("2b-notitie-donker", darkTheme = true) { NoteScreen(app.container, sampleNote.id, {}, {}, {}) }
    }

    @Test
    fun history() {
        seed(withModels = true)
        shoot("3-notities") { HistoryScreen(app.container, {}, {}) }
    }

    @Test
    fun models() {
        seed(withModels = true)
        shoot("4-modellen") { ModelsScreen(app.container, {}) }
    }

    @Test
    fun about() {
        seed(withModels = true)
        shoot("5-over") { AboutScreen(app.container, {}) }
    }

    @Test
    fun recordWithSpeakers() {
        seed(withModels = true, withSpeakers = true)
        shoot("1c-opnemen-sprekers") { RecordScreen(app.container, {}, {}, {}) }
    }

    @Test
    fun noteWithSpeakers() {
        seed(withModels = true, withSpeakers = true)
        shoot("2c-notitie-sprekers") { NoteScreen(app.container, speakerNote.id, {}, {}, {}) }
    }

    @Test
    fun noteWithSpeakersDark() {
        seed(withModels = true, withSpeakers = true)
        shoot("2d-notitie-sprekers-donker", darkTheme = true) { NoteScreen(app.container, speakerNote.id, {}, {}, {}) }
    }

    companion object {
        val speakerNote = Note(
            id = "n3",
            createdAt = 1_765_200_000_000,
            title = "Overleg website bakkerij",
            transcript = "Sanne: Goedemorgen allemaal. Fijn dat jullie er zijn. Vandaag bespreken we de planning van de nieuwe website.\n\n" +
                "Spreker 2: Goedemorgen. Ik heb gisteren het laatste ontwerp gedeeld. De klant was er erg tevreden over.\n\n" +
                "Sanne: Mooi zo. Wanneer kunnen we live gaan?\n\n" +
                "Spreker 3: Als de teksten op tijd binnen zijn, kunnen we op één maart live gaan.\n\n" +
                "Pieter: De teksten voor de productpagina's lever ik uiterlijk vrijdag aan.",
            durationMs = 57_000,
            language = "nl",
            speechModel = "Whisper Small",
            speakers = listOf("Sanne", "Spreker 2", "Spreker 3", "Pieter"),
        )

        val sampleNote = Note(
            id = "n1",
            createdAt = 1_765_100_000_000,
            title = "Overleg nieuwe website bakkerij",
            transcript = "Goedemorgen allemaal, fijn dat jullie er zijn voor het overleg over de nieuwe website van de bakkerij. " +
                "We hebben besloten dat de website op één maart live gaat. Het ontwerp is bijna klaar, Sanne heeft de laatste " +
                "versie gisteren gedeeld. Pieter moet uiterlijk vrijdag de teksten voor de productpagina's aanleveren. Ik ga zelf " +
                "volgende week de fotograaf bellen voor de foto's van het brood en de taarten. Het budget blijft vijfduizend euro.",
            durationMs = 94_000,
            language = "nl",
            speechModel = "Whisper Small",
            summaries = listOf(
                Summary(
                    id = "s1",
                    style = "ACTIONS",
                    text = "- [ ] Pieter levert uiterlijk vrijdag de teksten voor de productpagina's aan.\n" +
                        "- [ ] Volgende week de fotograaf bellen voor foto's van brood en taarten.\n" +
                        "- [ ] Webshop bespreken in het overleg van dinsdag 12 februari.",
                    engine = "Gemma 3 1B",
                    createdAt = 1_765_100_060_000,
                    tokensPerSecond = 17.8,
                ),
            ),
        )
    }
}
