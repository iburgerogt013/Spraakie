package nl.spraakie

import nl.spraakie.summary.TextTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {
    @Test
    fun `removes reasoning blocks`() {
        assertEquals("Antwoord", TextTools.cleanModelOutput("<think>\nhmm\n</think>\n\nAntwoord"))
        assertEquals("Begin", TextTools.cleanModelOutput("Begin <think>nog bezig"))
        assertEquals("Tekst", TextTools.cleanModelOutput("  Tekst \n"))
    }

    @Test
    fun `splits sentences on punctuation followed by capital`() {
        val s = TextTools.sentences("Hallo daar. Dit is zin twee! En nummer drie? 3 is een getal.")
        assertEquals(listOf("Hallo daar.", "Dit is zin twee!", "En nummer drie?", "3 is een getal."), s)
    }

    @Test
    fun `does not split on abbreviations followed by lowercase`() {
        assertEquals(1, TextTools.sentences("We hebben o.a. koffie gedronken.").size)
    }

    @Test
    fun `breaks long unpunctuated text into pieces`() {
        val words = (1..130).joinToString(" ") { "woord$it" }
        val parts = TextTools.sentences(words)
        assertEquals(5, parts.size)
        assertTrue(parts.all { it.split(' ').size <= 30 })
    }

    @Test
    fun `chunks respect max length and keep all text`() {
        val text = (1..50).joinToString(" ") { "Dit is zin nummer $it." }
        val chunks = TextTools.chunk(text, 200)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 200 })
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test
    fun `title from first words`() {
        assertEquals("Morgen om tien uur overleg", TextTools.titleFrom("Morgen om tien uur overleg. Daarna lunch."))
        assertEquals("Een twee drie vier vijf zes…", TextTools.titleFrom("Een twee drie vier vijf zes zeven acht."))
        assertEquals("", TextTools.titleFrom("   "))
    }
}
