package nl.spraakie

import nl.spraakie.summary.BasicSummarizer
import nl.spraakie.summary.SummaryStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BasicSummarizerTest {
    private val meeting = """
        Goedemorgen allemaal, welkom bij het projectoverleg over de nieuwe website.
        De nieuwe website moet in maart live gaan.
        Het ontwerp van de website is bijna klaar en ziet er goed uit.
        Het weer was gisteren erg mooi.
        Pieter moet uiterlijk vrijdag de teksten voor de website aanleveren.
        Sanne gaat volgende week de testgebruikers bellen.
        We hebben besloten om de website eerst in het Nederlands te lanceren.
        Daarna volgt de Engelse versie van de website.
        Verder was er koffie met taart.
    """.trimIndent()

    @Test
    fun `short summary has at most three sentences in original order`() {
        val out = BasicSummarizer.summarize(meeting, SummaryStyle.SHORT)
        val sentences = out.split(Regex("(?<=\\.) "))
        assertTrue(sentences.size <= 3)
        val positions = sentences.map { meeting.indexOf(it) }
        assertEquals(positions.sorted(), positions)
        assertTrue(out.contains("website"))
    }

    @Test
    fun `bullets are formatted as a list`() {
        val out = BasicSummarizer.summarize(meeting, SummaryStyle.BULLETS)
        val lines = out.lines()
        assertTrue(lines.size in 3..7)
        assertTrue(lines.all { it.startsWith("- ") })
    }

    @Test
    fun `finds action items`() {
        val out = BasicSummarizer.summarize(meeting, SummaryStyle.ACTIONS)
        assertTrue(out.contains("- [ ] Pieter moet uiterlijk vrijdag"))
        assertTrue(out.contains("- [ ] Sanne gaat volgende week"))
        assertTrue(!out.contains("koffie"))
    }

    @Test
    fun `reports when there are no action items`() {
        val out = BasicSummarizer.summarize("Het is mooi weer. De zon schijnt fel.", SummaryStyle.ACTIONS)
        assertEquals("Geen actiepunten gevonden.", out)
    }

    @Test
    fun `minutes have topics and actions headings`() {
        val out = BasicSummarizer.summarize(meeting, SummaryStyle.MINUTES)
        assertTrue(out.startsWith("## Onderwerpen"))
        assertTrue(out.contains("## Actiepunten"))
    }

    @Test(expected = IllegalStateException::class)
    fun `styles that need a model are rejected`() {
        BasicSummarizer.summarize(meeting, SummaryStyle.SIMPLE)
    }

    @Test
    fun `empty text gives empty summary`() {
        assertEquals("", BasicSummarizer.summarize("  ", SummaryStyle.BULLETS))
    }
}
