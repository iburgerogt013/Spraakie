package nl.spraakie.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.spraakie.R
import nl.spraakie.SpraakieApp
import nl.spraakie.data.Note
import nl.spraakie.data.Summary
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
 * Google Play store graphics, written to app/build/store-graphics:
 * phone screenshots (1080×2160, Dutch locale), the 512×512 icon and the 1024×500 feature graphic.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "nl-rNL-w360dp-h720dp-xxhdpi")
class StoreGraphicsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SpraakieApp>()
    private val out = File("build/store-graphics").apply { mkdirs() }

    private fun seed() = runBlocking {
        val models = File(app.filesDir, "models").apply { mkdirs() }
        listOf(
            "ggml-small-q5_1.bin", "gemma-3-1b-it-Q4_K_M.gguf",
            "nemo_en_titanet_small.onnx", "pyannote-segmentation-3.0-int8.onnx",
        ).forEach { File(models, it).writeText("x") }
        app.container.models.refresh()
        app.container.settings.setDiarize(true)
        app.container.notes.load()
        listOf(memo, shopping, meeting).forEach { app.container.notes.upsert(it) }
    }

    private fun save(bitmap: Bitmap, name: String) {
        FileOutputStream(File(out, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shoot(name: String, dark: Boolean = false, scrollTo: String? = null, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { SpraakieTheme(darkTheme = dark) { content() } }
        compose.mainClock.advanceTimeBy(1_500)
        if (scrollTo != null) {
            // A swipe instead of performScrollToNode: the latter never gets idle under Robolectric here.
            repeat(3) {
                compose.onNode(hasScrollAction()).performTouchInput { swipeUp(startY = bottom * 0.85f, endY = top + 40f, durationMillis = 400) }
                compose.mainClock.advanceTimeBy(1_000)
            }
        }
        save(compose.onRoot().captureToImage().asAndroidBitmap(), name)
    }

    @Test
    fun phone1Record() {
        seed()
        shoot("phone-1-opnemen.png") { RecordScreen(app.container, {}, {}, {}) }
    }

    @Test
    fun phone2Speakers() {
        seed()
        shoot("phone-2-sprekers.png") { NoteScreen(app.container, meeting.id, {}, {}, {}) }
    }

    @Test
    fun phone3Summary() {
        seed()
        shoot("phone-3-samenvatting.png", scrollTo = "samenvatting") { NoteScreen(app.container, meeting.id, {}, {}, {}) }
    }

    @Test
    fun phone4Notes() {
        seed()
        shoot("phone-4-notities.png") { HistoryScreen(app.container, {}, {}) }
    }

    @Test
    fun phone5Models() {
        seed()
        shoot("phone-5-modellen.png") { ModelsScreen(app.container, {}) }
    }

    @Test
    fun phone6Dark() {
        seed()
        shoot("phone-6-donker.png", dark = true) { NoteScreen(app.container, meeting.id, {}, {}, {}) }
    }

    /** The launcher icon's background and foreground layers, full bleed (Play applies its own mask). */
    @Test
    @Config(qualifiers = "nl-rNL-w512dp-h512dp-mdpi")
    fun icon512() {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (id in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            ContextCompat.getDrawable(app, id)!!.apply { setBounds(0, 0, 512, 512) }.draw(canvas)
        }
        save(bitmap, "icon-512.png")
    }

    @Test
    @Config(qualifiers = "nl-rNL-w1024dp-h500dp-mdpi")
    fun featureGraphic() {
        compose.mainClock.autoAdvance = false
        compose.setContent { FeatureGraphic() }
        compose.mainClock.advanceTimeBy(500)
        save(compose.onRoot().captureToImage().asAndroidBitmap(), "feature-1024x500.png")
    }

    @Composable
    private fun FeatureGraphic() {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(Color(0xFF4F3BC9), Color(0xFF0B7A55)))),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(150.dp)
                        .background(Color.White.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(88.dp))
                }
                Spacer(Modifier.width(44.dp))
                Column(verticalArrangement = Arrangement.Center) {
                    Text("Spraakie", color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("Spraak naar tekst en samenvattingen", color = Color.White, fontSize = 26.sp)
                    Spacer(Modifier.height(20.dp))
                    Surface(shape = CircleShape, color = Color(0xFFB4F1D2), contentColor = Color(0xFF00391F)) {
                        Row(
                            Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Shield, null, Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("100% lokaal · geen cloud", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val DAY = 86_400_000L
        const val NOW = 1_796_900_000_000L // early December 2026

        val meeting = Note(
            id = "store-meeting",
            createdAt = NOW,
            title = "Overleg website bakkerij",
            transcript = "Sanne: Goedemorgen allemaal. Vandaag bespreken we de planning van de nieuwe website.\n\n" +
                "Pieter: Ik lever de teksten voor de productpagina's uiterlijk vrijdag aan.\n\n" +
                "Sanne: Mooi. Wanneer kunnen we live gaan?\n\n" +
                "Spreker 3: Als de teksten op tijd binnen zijn, gaan we op één maart live. Ik bel volgende week de fotograaf.\n\n" +
                "Sanne: Prima. Het budget blijft vijfduizend euro.",
            durationMs = 312_000,
            language = "nl",
            speechModel = "Whisper Small",
            speakers = listOf("Sanne", "Pieter", "Spreker 3"),
            summaries = listOf(
                Summary(
                    id = "store-actions",
                    style = "ACTIONS",
                    text = "- [ ] Pieter levert uiterlijk vrijdag de teksten voor de productpagina's aan.\n" +
                        "- [ ] Spreker 3 belt volgende week de fotograaf.\n" +
                        "- [ ] De website gaat op 1 maart live als de teksten op tijd binnen zijn.",
                    engine = "Gemma 3 1B",
                    createdAt = NOW + 60_000,
                    tokensPerSecond = 17.8,
                ),
            ),
        )

        val memo = Note(
            id = "store-memo",
            createdAt = NOW - DAY,
            title = "Ideeën voor de nieuwsbrief",
            transcript = "Voor de nieuwsbrief van januari wil ik beginnen met het nieuwe winterbrood, daarna de openingstijden " +
                "rond de feestdagen en een kort interview met de bakker.",
            durationMs = 48_000,
            language = "nl",
            speechModel = "Whisper Small",
        )

        val shopping = Note(
            id = "store-shopping",
            createdAt = NOW - 3 * DAY,
            title = "Boodschappen voor het weekend",
            transcript = "Niet vergeten: eieren, spinazie, verse basilicum en twee broden. Zaterdag misschien naar de markt.",
            durationMs = 21_000,
            language = "nl",
            speechModel = "Whisper Small",
        )
    }
}
