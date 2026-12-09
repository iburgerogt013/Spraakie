package nl.spraakie

import nl.spraakie.engine.TranscriptSegment
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.model.ModelCatalog
import nl.spraakie.summary.Summarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptAndEngineTest {
    @Test
    fun `whisper noise annotations are filtered`() {
        assertTrue(WhisperEngine.isNoise("[MUZIEK]"))
        assertTrue(WhisperEngine.isNoise("(stilte)"))
        assertTrue(WhisperEngine.isNoise("*gelach*"))
        assertFalse(WhisperEngine.isNoise("Hallo [naam] erbij"))
    }

    @Test
    fun `segments are joined with single spaces`() {
        val text = WhisperEngine.joinSegments(
            listOf(TranscriptSegment("Hallo.", 0, 1), TranscriptSegment(" Hoe  gaat het?", 1, 2)),
        )
        assertEquals("Hallo. Hoe gaat het?", text)
    }

    @Test
    fun `user prompt contains instruction language and text`() {
        val p = Summarizer.userPrompt("Doe X.", "de tekst", "nl", isCombined = false)
        assertTrue(p.startsWith("Doe X.\nSchrijf in het Nederlands."))
        assertTrue(p.contains("Transcriptie:\n\"\"\"\nde tekst\n\"\"\""))
        assertTrue(Summarizer.userPrompt("Doe X.", "t", "same", true).contains("dezelfde taal"))
    }

    @Test
    fun `user prompt explains speaker labels only when there are speakers`() {
        val withSpeakers = Summarizer.userPrompt("Doe X.", "Sanne: Hoi.", "nl", false, listOf("Sanne"))
        assertTrue(withSpeakers.contains("\"Ik\" in een beurt is de persoon die op dat moment praat."))
        assertTrue(withSpeakers.indexOf("gesprek") < withSpeakers.indexOf("Transcriptie:"))
        assertFalse(Summarizer.userPrompt("Doe X.", "Hoi.", "nl", false).contains("beurt"))
    }

    @Test
    fun `catalog is consistent`() {
        val ids = ModelCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ModelCatalog.all.all { it.sha256!!.length == 64 && it.url!!.startsWith("https://huggingface.co/") })
        assertTrue(ModelCatalog.all.all { it.url!!.endsWith(it.fileName) })
        assertTrue(ids.contains(ModelCatalog.defaultSpeechModelId))
        assertTrue(ids.contains(ModelCatalog.defaultLanguageModelId))
    }
}
