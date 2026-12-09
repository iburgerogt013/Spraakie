package nl.spraakie.speakers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import nl.spraakie.engine.TranscriptSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private data class Truth(val speaker: String, val startMs: Long, val endMs: Long)

private fun fixture(name: String): JsonObject =
    Json.parseToJsonElement(SpeakerAlignmentTest::class.java.getResource("/diarization/$name")!!.readText()).jsonObject

private fun truthOf(f: JsonObject) = f["truth"]!!.jsonArray.map {
    val o = it.jsonObject
    Truth(o["speaker"]!!.jsonPrimitive.content, (o["start"]!!.jsonPrimitive.float * 1000).toLong(), (o["end"]!!.jsonPrimitive.float * 1000).toLong())
}

private fun spansOf(arr: kotlinx.serialization.json.JsonArray) = arr.map {
    val a = it.jsonArray
    SpeakerSpan((a[0].jsonPrimitive.float * 1000).toLong(), (a[1].jsonPrimitive.float * 1000).toLong(), a[2].jsonPrimitive.int)
}

/** Share of words whose speaker matches the truth, with the best one-to-one label mapping (greedy per label). */
private fun wordAccuracy(words: List<TranscriptSegment>, labels: List<Int>, truth: List<Truth>): Double {
    val counts = HashMap<Int, HashMap<String, Int>>()
    for ((w, label) in words.zip(labels)) {
        val mid = (w.startMs + w.endMs) / 2
        val ref = truth.minBy { t -> if (mid in t.startMs..t.endMs) 0L else minOf(kotlin.math.abs(mid - t.startMs), kotlin.math.abs(mid - t.endMs)) }
        counts.getOrPut(label) { HashMap() }.merge(ref.speaker, 1, Int::plus)
    }
    return counts.values.sumOf { it.values.max() }.toDouble() / words.size
}

class SpeakerAlignmentTest {
    private fun word(text: String, start: Long, end: Long) = TranscriptSegment(text, start, end)

    @Test
    fun realMeeting_wordsGetTheRightSpeakers() {
        val f = fixture("nl-overleg.json")
        val words = f["words"]!!.jsonArray.map {
            val o = it.jsonObject
            TranscriptSegment(o["text"]!!.jsonPrimitive.content.trim(), o["start"]!!.jsonPrimitive.long, o["end"]!!.jsonPrimitive.long)
        }
        val spans = spansOf(f["spans"]!!.jsonArray)
        val turns = SpeakerAlignment.turns(words, spans)

        // Every word ends up in exactly one turn, in order.
        assertEquals(words.joinToString(" ") { it.text }, turns.joinToString(" ") { it.text })
        assertEquals(4, turns.map { it.speaker }.distinct().size)
        assertEquals("Whoever speaks first is Spreker 1", 0, turns.first().speaker)
        assertTrue(turns.first().text.startsWith("Goedemorgen allemaal"))

        // Rebuild per-word labels from the turns and score against the known speakers.
        val labels = turns.flatMap { t -> List(t.text.split(' ').size) { t.speaker } }
        val accuracy = wordAccuracy(words, labels, truthOf(f))
        assertTrue("accuracy $accuracy", accuracy >= 0.85)
    }

    @Test
    fun speakersAreNumberedByFirstAppearance() {
        val words = listOf(word("Hallo.", 0, 500), word("Hoi.", 1000, 1500), word("Dag.", 2000, 2500))
        val spans = listOf(SpeakerSpan(0, 600, 7), SpeakerSpan(900, 1600, 3), SpeakerSpan(1900, 2600, 7))
        assertEquals(
            listOf(SpeakerTurn(0, "Hallo."), SpeakerTurn(1, "Hoi."), SpeakerTurn(0, "Dag.")),
            SpeakerAlignment.turns(words, spans),
        )
    }

    @Test
    fun aShortBoundaryOverlapDoesNotSplitASentence() {
        // The last word of speaker A's sentence overlaps B's span by a few hundred ms.
        val words = listOf(word("We", 0, 200), word("gaan", 200, 500), word("morgen", 500, 900), word("door.", 900, 1300), word("Prima.", 1500, 2000))
        val spans = listOf(SpeakerSpan(0, 1000, 0), SpeakerSpan(1000, 2100, 1))
        assertEquals(
            listOf(SpeakerTurn(0, "We gaan morgen door."), SpeakerTurn(1, "Prima.")),
            SpeakerAlignment.turns(words, spans),
        )
    }

    @Test
    fun aLongRunOfAnotherSpeakerInsideASentenceIsKept() {
        // No punctuation between two speakers: both talk long enough to keep their own turn.
        val a = (0 until 6).map { word("een$it", it * 400L, it * 400L + 350) }
        val b = (0 until 6).map { word("twee$it", 2400 + it * 400L, 2400 + it * 400L + 350) }
        val spans = listOf(SpeakerSpan(0, 2400, 0), SpeakerSpan(2400, 4800, 1))
        val turns = SpeakerAlignment.turns(a + b, spans)
        assertEquals(listOf(0, 1), turns.map { it.speaker })
    }

    @Test
    fun aWordInAPauseGoesToTheNearestSpeaker() {
        val spans = listOf(SpeakerSpan(0, 1000, 0), SpeakerSpan(3000, 4000, 1))
        assertEquals(0, SpeakerAlignment.speakerFor(word("x", 1200, 1300), spans))
        assertEquals(1, SpeakerAlignment.speakerFor(word("y", 2800, 2900), spans))
    }

    @Test
    fun withoutSpansEverythingIsOneTurn() {
        val words = listOf(word("Alleen", 0, 300), word("ik.", 300, 600))
        assertEquals(listOf(SpeakerTurn(0, "Alleen ik.")), SpeakerAlignment.turns(words, emptyList()))
        assertTrue(SpeakerAlignment.turns(emptyList(), listOf(SpeakerSpan(0, 10, 0))).isEmpty())
    }
}

class SpeakerLinkingTest {
    @Test
    fun realLongConversation_blocksAreLinkedToFourSpeakers() {
        val f = fixture("nl-lang-blocks.json")
        val blocks = f["blocks"]!!.jsonArray.map { it.jsonObject }
        val speakers = blocks.flatMapIndexed { b, blk ->
            blk["embeddings"]!!.jsonObject.map { (k, v) ->
                BlockSpeaker(b, k.toInt(), v.jsonArray.map { it.jsonPrimitive.float }.toFloatArray())
            }
        }
        val global = SpeakerLinking.link(speakers)
        assertEquals(4, global.values.distinct().size)

        // Frame-level check: speech is attributed to the right (mapped) speaker most of the time.
        val truth = truthOf(f)
        val spans = blocks.flatMapIndexed { b, blk ->
            spansOf(blk["spans"]!!.jsonArray).map { it.copy(speaker = global.getValue(b to it.speaker)) }
        }
        val counts = HashMap<Int, HashMap<String, Long>>()
        var speech = 0L
        for (t in truth) {
            speech += t.endMs - t.startMs
            for (s in spans) {
                val overlap = minOf(t.endMs, s.endMs) - maxOf(t.startMs, s.startMs)
                if (overlap > 0) counts.getOrPut(s.speaker) { HashMap() }.merge(t.speaker, overlap, Long::plus)
            }
        }
        val correct = counts.values.sumOf { it.values.max() }
        assertTrue("accuracy ${correct.toDouble() / speech}", correct.toDouble() / speech >= 0.78)
    }

    @Test
    fun speakersOfTheSameBlockAreNeverMerged() {
        val v = floatArrayOf(1f, 0f, 0f)
        val linked = SpeakerLinking.link(listOf(BlockSpeaker(0, 0, v), BlockSpeaker(0, 1, v), BlockSpeaker(1, 0, v)), numSpeakers = 1)
        assertNotEquals(linked[0 to 0], linked[0 to 1])
        assertEquals(2, linked.values.distinct().size)
    }

    @Test
    fun similarVoicesAcrossBlocksAreMerged_differentOnesNot() {
        val a = floatArrayOf(1f, 0.1f, 0f)
        val a2 = floatArrayOf(0.9f, 0.15f, 0.05f)
        val b = floatArrayOf(0f, 0.1f, 1f)
        val linked = SpeakerLinking.link(listOf(BlockSpeaker(0, 0, a), BlockSpeaker(0, 1, b), BlockSpeaker(1, 0, a2)))
        assertEquals(linked[0 to 0], linked[1 to 0])
        assertNotEquals(linked[0 to 0], linked[0 to 1])
    }

    @Test
    fun aKnownSpeakerCountIsRespected() {
        val vs = listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f), floatArrayOf(0.7f, 0.7f))
        val speakers = vs.mapIndexed { b, v -> BlockSpeaker(b, 0, v) }
        assertEquals(3, SpeakerLinking.link(speakers, threshold = 0.99f).values.distinct().size)
        assertEquals(2, SpeakerLinking.link(speakers, numSpeakers = 2).values.distinct().size)
    }

    @Test
    fun speakersWithoutFingerprintGetTheirOwnIndex() {
        val linked = SpeakerLinking.link(listOf(BlockSpeaker(0, 0, floatArrayOf(1f, 0f)), BlockSpeaker(1, 3, null)))
        assertEquals(2, linked.values.distinct().size)
    }
}

class SpeakerTextTest {
    private val names = listOf("Spreker 1", "Spreker 2")
    private val text = "Spreker 1: Goedemorgen.\n\nSpreker 2: Hoi, Spreker 1 zei net iets.\n\nSpreker 1: Klopt."

    @Test
    fun formatAndParseRoundTrip() {
        val turns = listOf(SpeakerTurn(0, "Goedemorgen."), SpeakerTurn(1, "Hoi, Spreker 1 zei net iets."), SpeakerTurn(0, "Klopt."))
        assertEquals(text, SpeakerText.format(turns, names))
        assertEquals(
            listOf(
                SpeakerText.Paragraph(0, "Goedemorgen."),
                SpeakerText.Paragraph(1, "Hoi, Spreker 1 zei net iets."),
                SpeakerText.Paragraph(0, "Klopt."),
            ),
            SpeakerText.parse(text, names),
        )
    }

    @Test
    fun parseKeepsUnlabelledParagraphs() {
        val parsed = SpeakerText.parse("Spreker 1: Ja.\n\nLosse notitie van de gebruiker.", names)
        assertEquals(SpeakerText.Paragraph(null, "Losse notitie van de gebruiker."), parsed[1])
        assertEquals(listOf(SpeakerText.Paragraph(null, "Gewoon tekst.")), SpeakerText.parse("Gewoon tekst.", emptyList()))
    }

    @Test
    fun renamingOnlyTouchesLabelsInTheTranscript() {
        val renamed = SpeakerText.renameInTranscript(text, "Spreker 1", "Sanne")
        assertEquals("Sanne: Goedemorgen.\n\nSpreker 2: Hoi, Spreker 1 zei net iets.\n\nSanne: Klopt.", renamed)
    }

    @Test
    fun renamingMentionsInSummariesUsesWholeWords() {
        assertEquals(
            "- Sanne opent. Spreker 10 en Spreker 12 reageren; Sanne sluit af.",
            SpeakerText.renameMentions("- Spreker 1 opent. Spreker 10 en Spreker 12 reageren; Spreker 1 sluit af.", "Spreker 1", "Sanne"),
        )
        assertEquals("\$Pieter (x)", SpeakerText.renameMentions("Spreker 2 (x)", "Spreker 2", "\$Pieter"))
    }

    @Test
    fun nameRules() {
        assertNull(SpeakerText.nameError("Sanne", names, 0))
        assertNull(SpeakerText.nameError("Spreker 1", names, 0)) // unchanged is fine
        assertEquals("Deze naam wordt al gebruikt.", SpeakerText.nameError("spreker 2", names, 0))
        assertEquals("Vul een naam in.", SpeakerText.nameError("  ", names, 0))
        assertEquals("Een naam mag geen dubbele punt bevatten.", SpeakerText.nameError("A: B", names, 0))
    }

}
