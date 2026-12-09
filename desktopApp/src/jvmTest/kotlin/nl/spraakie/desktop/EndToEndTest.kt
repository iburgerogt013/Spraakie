package nl.spraakie.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.spraakie.AppContainer
import nl.spraakie.model.ModelCatalog
import nl.spraakie.platform.DesktopPlatform
import nl.spraakie.platform.FilePickedFile
import nl.spraakie.summary.SummaryEngine
import nl.spraakie.summary.SummaryOutcome
import nl.spraakie.summary.SummaryStyle
import nl.spraakie.ui.record.RecordViewModel
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The whole desktop pipeline with real models, as the record screen runs it: import an audio file,
 * transcribe, recognise speakers, then summarise. Runs when SPRAAKIE_TEST_MODELS_DIR (with the
 * catalog's model files) and SPRAAKIE_TEST_AUDIO (a WAV file) are set.
 */
class EndToEndTest {
    @Test
    fun importTranscribeRecogniseSpeakersAndSummarise() = runBlocking {
        val modelsDir = System.getenv("SPRAAKIE_TEST_MODELS_DIR")?.let(::File)
        val audio = System.getenv("SPRAAKIE_TEST_AUDIO")?.let(::File)
        assumeTrue(modelsDir?.isDirectory == true && audio?.isFile == true)

        val dataDir = System.getenv("SPRAAKIE_TEST_DATA_DIR")?.let(::File)?.apply { mkdirs() }
            ?: Files.createTempDirectory("spraakie-e2e").toFile()
        val platform = DesktopPlatform(System.getProperty("spraakie.nativeDir"), dataDirOverride = dataDir)
        File(dataDir, "models").mkdirs()
        modelsDir!!.listFiles()!!.forEach { src ->
            val dst = File(dataDir, "models/${src.name}").toPath()
            Files.deleteIfExists(dst)
            runCatching { Files.createSymbolicLink(dst, src.toPath().toRealPath()) }
                .onFailure { src.copyTo(dst.toFile(), overwrite = true) }
        }

        val container = AppContainer(platform)
        container.notes.load()
        container.models.refresh()
        container.settings.setDiarize(true)
        container.settings.setLanguage("nl")
        assertTrue("speaker model installed", container.models.isInstalled(ModelCatalog.speakerModelId))

        val vm = RecordViewModel(container)
        val watcher = launch(Dispatchers.Default) { vm.state.collect { } } // keeps the UI state flowing
        val started = System.currentTimeMillis()
        vm.importAudio(FilePickedFile(audio!!))
        val noteId = withTimeout(15 * 60_000) {
            while (vm.openNote.value == null) {
                vm.state.value.error?.let { error("Record flow failed: $it") }
                delay(200)
            }
            vm.openNote.value!!
        }
        watcher.cancel()
        val note = container.notes.notes.value.first { it.id == noteId }
        println("Transcribed + speakers in ${(System.currentTimeMillis() - started) / 1000}s, ${note.speakers.size} speakers")
        println(note.transcript)
        assertTrue(note.speakers.size in 2..6)
        assertTrue(note.transcript.startsWith("Spreker 1: "))

        val gemma = container.models.spec("gemma-3-1b")!!
        val outcome = container.summarizer.summarize(
            transcript = note.transcript,
            speakers = note.speakers,
            style = SummaryStyle.BULLETS,
            engine = SummaryEngine.Ai(gemma),
            customInstruction = null,
            summaryLanguage = "nl",
            threads = 4,
            onProgress = {},
        )
        assertTrue("summary: $outcome", outcome is SummaryOutcome.Success)
        println("--- Kernpunten (${gemma.name})\n" + (outcome as SummaryOutcome.Success).text)
        container.notes.update(noteId) { n ->
            n.copy(
                title = "Overleg website bakkerij",
                summaries = listOf(
                    nl.spraakie.data.Summary(
                        id = "e2e", style = SummaryStyle.BULLETS.name, text = outcome.text, engine = gemma.name,
                        createdAt = System.currentTimeMillis(), tokensPerSecond = outcome.tokensPerSecond,
                    ),
                ),
            )
        }
    }
}
