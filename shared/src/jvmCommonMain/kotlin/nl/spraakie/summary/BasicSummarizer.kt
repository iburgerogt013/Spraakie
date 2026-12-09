package nl.spraakie.summary

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Summarises without an AI model by picking the most informative sentences
 * (word-frequency scoring). Always available, instant, and fully offline.
 */
object BasicSummarizer {

    fun summarize(text: String, style: SummaryStyle): String {
        val sentences = TextTools.sentences(text)
        if (sentences.isEmpty()) return ""
        return when (style) {
            SummaryStyle.SHORT -> top(sentences, 3).joinToString(" ")
            SummaryStyle.BULLETS -> bullets(top(sentences, bulletCount(sentences.size)))
            SummaryStyle.ACTIONS -> actions(sentences)
            SummaryStyle.MINUTES -> buildString {
                append("## Onderwerpen\n")
                append(bullets(top(sentences, minOf(5, bulletCount(sentences.size)))))
                val acts = actionSentences(sentences)
                if (acts.isNotEmpty()) {
                    append("\n\n## Actiepunten\n")
                    append(acts.joinToString("\n") { "- [ ] $it" })
                }
            }
            else -> error("Stijl ${style.label} vereist een AI-model")
        }
    }

    private fun bulletCount(n: Int) = (n / 4).coerceIn(3, 7)

    private fun bullets(items: List<String>) = items.joinToString("\n") { "- $it" }

    private fun actions(sentences: List<String>): String {
        val acts = actionSentences(sentences)
        return if (acts.isEmpty()) "Geen actiepunten gevonden." else acts.joinToString("\n") { "- [ ] $it" }
    }

    private val actionPattern = Regex(
        "\\b(moet|moeten|moest|gaat|gaan|ga ik|zal|zullen|afspraak|afgesproken|afspreken|deadline|uiterlijk|" +
            "morgen|overmorgen|volgende week|vandaag|maandag|dinsdag|woensdag|donderdag|vrijdag|zaterdag|zondag|" +
            "regelen|regel|zorgen|zorg|sturen|stuur|bellen|bel|mailen|mail|plannen|plan|inplannen|nakijken|" +
            "checken|navragen|opvolgen|todo|to-do|actie|actiepunt|" +
            "need to|needs to|have to|will|should|must|follow up|send|call|schedule|deadline|tomorrow)\\b",
        RegexOption.IGNORE_CASE,
    )

    internal fun actionSentences(sentences: List<String>): List<String> =
        sentences.filter { actionPattern.containsMatchIn(it) && it.split(' ').size >= 3 }.take(10)

    /** The [n] highest scoring sentences, in their original order. */
    internal fun top(sentences: List<String>, n: Int): List<String> {
        if (sentences.size <= n) return sentences
        val tokenized = sentences.map { words(it) }
        val freq = HashMap<String, Int>()
        tokenized.forEach { ws -> ws.distinct().forEach { freq[it] = (freq[it] ?: 0) + 1 } }
        val maxFreq = (freq.values.maxOrNull() ?: 1).toDouble()

        val scores = tokenized.mapIndexed { index, ws ->
            if (ws.size < 3) return@mapIndexed 0.0
            val content = ws.sumOf { w -> ln(1.0 + (freq[w] ?: 0)) / ln(1.0 + maxFreq) }
            val positionBonus = if (index == 0) 1.15 else 1.0
            content / sqrt(ws.size.toDouble()) * positionBonus
        }

        val chosen = mutableListOf<Int>()
        for (i in scores.indices.sortedByDescending { scores[it] }) {
            if (chosen.size >= n) break
            if (chosen.none { similar(tokenized[it], tokenized[i]) }) chosen += i
        }
        return chosen.sorted().map { sentences[it] }
    }

    private fun similar(a: List<String>, b: List<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val sa = a.toSet()
        val sb = b.toSet()
        val overlap = sa.intersect(sb).size.toDouble()
        return overlap / minOf(sa.size, sb.size) > 0.7
    }

    private fun words(sentence: String): List<String> =
        sentence.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 && it !in stopwords }

    private val stopwords = setOf(
        // Nederlands
        "aan", "alle", "als", "alles", "bij", "dan", "dat", "deze", "die", "dit", "doch", "door", "een",
        "eens", "eigenlijk", "ermee", "even", "gaan", "gaat", "geen", "had", "heb", "hebben", "heeft", "hem",
        "het", "hier", "hij", "hoe", "hun", "iemand", "iets", "ik", "jij", "jou", "jullie", "kan", "kunnen",
        "maar", "meer", "men", "met", "mij", "mijn", "moet", "naar", "niet", "niets", "nog", "nou", "ofwel",
        "omdat", "ons", "onze", "ook", "over", "reeds", "toch", "toen", "tot", "uit", "van", "veel", "voor",
        "waren", "was", "wat", "weer", "wel", "werd", "wie", "wij", "wil", "worden", "zal", "zich", "zij",
        "zijn", "zo", "zou", "zoals", "dus", "nee", "jaa", "oke", "oké", "gewoon", "beetje", "echt", "ehm",
        "uhm", "euh", "eh", "hmm", "inderdaad", "zeg", "zeggen", "weet", "denk", "denken", "even", "daar",
        "daarom", "waar", "want", "wordt", "zeker", "zelf", "andere", "ander", "al", "er", "en", "de", "op",
        // English
        "the", "and", "for", "are", "but", "not", "you", "all", "any", "can", "had", "her", "was", "one",
        "our", "out", "has", "have", "this", "that", "with", "they", "from", "what", "which", "will",
        "would", "there", "their", "about", "just", "like", "really", "think", "know",
    )
}
