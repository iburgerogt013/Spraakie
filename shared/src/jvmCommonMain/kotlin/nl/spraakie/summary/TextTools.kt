package nl.spraakie.summary

/** Small, pure text helpers (unit tested). */
object TextTools {
    private val thinkBlock = Regex("(?s)<think>.*?</think>")
    private val sentenceEnd = Regex("(?<=[.!?…])\\s+(?=[\\p{Lu}\\p{N}\"'“‘(\\[])")

    /** Removes reasoning blocks some models emit and trims whitespace. */
    fun cleanModelOutput(raw: String): String {
        var text = thinkBlock.replace(raw, "")
        val open = text.indexOf("<think>")
        if (open >= 0) text = text.substring(0, open) // unterminated reasoning block
        return text.replace("</think>", "").trim()
    }

    /** Splits text into sentences. Long unpunctuated runs are broken into ~30-word pieces. */
    fun sentences(text: String): List<String> {
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return emptyList()
        return normalized.split(sentenceEnd).flatMap { s ->
            val words = s.trim().split(' ')
            if (words.size <= 60) listOf(s.trim()) else words.chunked(30).map { it.joinToString(" ") }
        }.filter { it.isNotBlank() }
    }

    /**
     * Groups sentences into chunks of at most [maxChars] characters (a single over-long sentence
     * becomes its own chunk).
     */
    fun chunk(text: String, maxChars: Int): List<String> {
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in sentences(text)) {
            if (current.isNotEmpty() && current.length + 1 + sentence.length > maxChars) {
                chunks += current.toString()
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    /** A short title from the first words of a transcript. */
    fun titleFrom(transcript: String, maxWords: Int = 6): String {
        val first = sentences(transcript).firstOrNull() ?: return ""
        val words = first.trimEnd('.', '!', '?', '…', ',').split(' ').filter { it.isNotBlank() }
        val title = words.take(maxWords).joinToString(" ")
        return if (words.size > maxWords) "$title…" else title
    }
}
