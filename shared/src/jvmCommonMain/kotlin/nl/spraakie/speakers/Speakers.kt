package nl.spraakie.speakers

import nl.spraakie.engine.TranscriptSegment
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A stretch of audio in which one speaker talks. Times in milliseconds; [speaker] is an index. */
data class SpeakerSpan(val startMs: Long, val endMs: Long, val speaker: Int)

/** One turn in the transcript: consecutive words of the same speaker. [speaker] is 0-based. */
data class SpeakerTurn(val speaker: Int, val text: String)

/**
 * Matches the words Whisper recognised (with their timestamps) to the speaker turns found by
 * diarization, and groups them into turns.
 */
object SpeakerAlignment {
    private val sentenceEnd = Regex("""[.?!…]["')\]]*$""")

    /**
     * Assigns every word the speaker who talks during it, then lets each sentence keep one speaker
     * unless another speaker talks for a substantial part of it (a short overlap at a boundary is
     * usually a timing inaccuracy, not a real change). Speakers are renumbered in order of first
     * appearance, so "Spreker 1" is whoever speaks first.
     */
    fun turns(words: List<TranscriptSegment>, spans: List<SpeakerSpan>): List<SpeakerTurn> {
        val clean = words.filter { it.text.isNotBlank() }
        if (clean.isEmpty()) return emptyList()
        if (spans.isEmpty()) return listOf(SpeakerTurn(0, join(clean)))

        val raw = clean.map { speakerFor(it, spans) }
        val smoothed = smoothPerSentence(clean, raw)

        val order = LinkedHashMap<Int, Int>()
        val turns = mutableListOf<SpeakerTurn>()
        var current = -1
        val buffer = mutableListOf<TranscriptSegment>()
        for ((word, speaker) in clean.zip(smoothed)) {
            val index = order.getOrPut(speaker) { order.size }
            if (index != current && buffer.isNotEmpty()) {
                turns += SpeakerTurn(current, join(buffer))
                buffer.clear()
            }
            current = index
            buffer += word
        }
        if (buffer.isNotEmpty()) turns += SpeakerTurn(current, join(buffer))
        return turns
    }

    internal fun speakerFor(word: TranscriptSegment, spans: List<SpeakerSpan>): Int {
        var best = -1
        var bestOverlap = 0L
        for (s in spans) {
            val overlap = min(word.endMs, s.endMs) - max(word.startMs, s.startMs)
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                best = s.speaker
            }
        }
        if (best >= 0) return best
        // No overlap (e.g. a word in a pause): take the nearest speaker turn.
        val mid = (word.startMs + word.endMs) / 2
        return spans.minBy { s ->
            if (mid in s.startMs..s.endMs) 0L else min(abs(mid - s.startMs), abs(mid - s.endMs))
        }.speaker
    }

    private fun smoothPerSentence(words: List<TranscriptSegment>, speakers: List<Int>): List<Int> {
        val out = speakers.toMutableList()
        var start = 0
        for (i in words.indices) {
            val last = i == words.lastIndex
            if (!last && !sentenceEnd.containsMatchIn(words[i].text.trim())) continue
            val range = start..i
            start = i + 1
            // Duration-weighted majority speaker of this sentence.
            val weight = HashMap<Int, Long>()
            for (j in range) weight.merge(speakers[j], max(1L, words[j].endMs - words[j].startMs), Long::plus)
            val major = weight.maxBy { it.value }.key
            // Keep a different speaker only for a long run (>= 4 words and >= 1.5 s) inside the sentence.
            var j = range.first
            while (j <= range.last) {
                var k = j
                while (k + 1 <= range.last && speakers[k + 1] == speakers[j]) k++
                val longRun = k - j + 1 >= 4 && words[k].endMs - words[j].startMs >= 1_500
                if (!longRun) for (m in j..k) out[m] = major
                j = k + 1
            }
        }
        return out
    }

    private fun join(words: List<TranscriptSegment>): String =
        words.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim()
}

/** Speakers found in one block of a long recording, with an optional voice fingerprint. */
data class BlockSpeaker(val block: Int, val speaker: Int, val embedding: FloatArray?)

/**
 * Long recordings are diarized in blocks to keep memory bounded. This links the speakers of the
 * different blocks by comparing voice fingerprints (embeddings): average-linkage agglomerative
 * clustering on cosine similarity. Two speakers of the same block are never merged, because
 * diarization already decided they are different people.
 */
object SpeakerLinking {
    /** Similarity above which two block speakers are taken to be the same person. */
    const val DEFAULT_THRESHOLD = 0.55f

    /**
     * Returns a global speaker index for every (block, speaker). With [numSpeakers] > 0 clusters
     * are merged until that many remain (when the same-block rule allows); otherwise until no pair
     * is more similar than [threshold].
     */
    fun link(
        speakers: List<BlockSpeaker>,
        numSpeakers: Int = 0,
        threshold: Float = DEFAULT_THRESHOLD,
    ): Map<Pair<Int, Int>, Int> {
        val withEmbedding = speakers.filter { it.embedding != null }
        val vectors = withEmbedding.map { normalize(it.embedding!!) }
        val clusters = withEmbedding.indices.map { mutableListOf(it) }.toMutableList()

        fun similarity(a: List<Int>, b: List<Int>): Float {
            val blocksA = a.map { withEmbedding[it].block }.toSet()
            if (b.any { withEmbedding[it].block in blocksA }) return Float.NEGATIVE_INFINITY
            var sum = 0f
            for (i in a) for (j in b) sum += dot(vectors[i], vectors[j])
            return sum / (a.size * b.size)
        }

        while (clusters.size > 1) {
            var best = Float.NEGATIVE_INFINITY
            var bi = -1
            var bj = -1
            for (i in clusters.indices) for (j in i + 1 until clusters.size) {
                val s = similarity(clusters[i], clusters[j])
                if (s > best) {
                    best = s; bi = i; bj = j
                }
            }
            if (bi < 0 || best == Float.NEGATIVE_INFINITY) break
            if (numSpeakers > 0) {
                if (clusters.size <= numSpeakers) break
            } else if (best < threshold) {
                break
            }
            clusters[bi].addAll(clusters[bj])
            clusters.removeAt(bj)
        }

        val result = HashMap<Pair<Int, Int>, Int>()
        clusters.forEachIndexed { c, members ->
            for (m in members) result[withEmbedding[m].block to withEmbedding[m].speaker] = c
        }
        // Speakers without a fingerprint (too little speech to compare) get their own index.
        var next = clusters.size
        for (s in speakers) if (s.embedding == null) result[s.block to s.speaker] = next++
        return result
    }

    private fun normalize(v: FloatArray): FloatArray {
        var n = 0.0
        for (x in v) n += x * x
        val inv = if (n > 0) (1.0 / sqrt(n)).toFloat() else 0f
        return FloatArray(v.size) { v[it] * inv }
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}

/**
 * The transcript of a note with speakers is plain text with one paragraph per turn, each starting
 * with "<name>: ". Keeping it as text means editing, searching, sharing and summarising all work
 * unchanged; these helpers format, parse and rename.
 */
object SpeakerText {
    fun defaultName(index: Int) = "Spreker ${index + 1}"

    fun format(turns: List<SpeakerTurn>, names: List<String>): String =
        turns.joinToString("\n\n") { turn -> "${names.getOrElse(turn.speaker) { i -> defaultName(i) }}: ${turn.text}" }

    data class Paragraph(val speaker: Int?, val text: String)

    /** Splits a transcript into paragraphs; [Paragraph.speaker] is set when it starts with a known name. */
    fun parse(transcript: String, names: List<String>): List<Paragraph> {
        val paragraphs = transcript.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return paragraphs.map { Paragraph(null, it) }
        return paragraphs.map { p ->
            val index = names.indexOfFirst { p.startsWith("$it:") }
            if (index >= 0) Paragraph(index, p.substring(names[index].length + 1).trim()) else Paragraph(null, p)
        }
    }

    /** Problem with a proposed speaker name, or null when it is fine. */
    fun nameError(name: String, names: List<String>, index: Int): String? {
        val n = name.trim()
        return when {
            n.isEmpty() -> "Vul een naam in."
            n.length > 40 -> "Gebruik maximaal 40 tekens."
            n.contains(':') || n.contains('\n') -> "Een naam mag geen dubbele punt bevatten."
            names.withIndex().any { (i, other) -> i != index && other.equals(n, ignoreCase = true) } ->
                "Deze naam wordt al gebruikt."
            else -> null
        }
    }

    /** Renames a speaker at the start of their paragraphs. */
    fun renameInTranscript(transcript: String, old: String, new: String): String =
        Regex("^" + Regex.escape(old) + ":", RegexOption.MULTILINE).replace(transcript, Regex.escapeReplacement(new) + ":")

    /** Renames whole-word mentions in other text, e.g. a summary that says "Spreker 2 levert…". */
    fun renameMentions(text: String, old: String, new: String): String =
        Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(old) + "(?![\\p{L}\\p{N}])").replace(text, Regex.escapeReplacement(new))
}
