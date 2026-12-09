package nl.spraakie.summary

/**
 * A user's report about AI-generated text (required by Google Play for apps that generate content
 * with AI). Spraakie has no server, so the report is sent as an e-mail that the user sees and sends
 * from their own e-mail app. The transcript is never included; the summary only when the user agrees.
 */
data class AiReport(
    val reason: Reason,
    val comment: String,
    val includeSummary: Boolean,
    val summaryText: String,
    val styleLabel: String,
    val engine: String,
    val appVersion: String,
    val device: String,
) {
    enum class Reason(val label: String) {
        OFFENSIVE("Aanstootgevend of ongepast"),
        WRONG("Onjuist of verzonnen"),
        OTHER("Iets anders"),
    }

    val subject: String get() = "Spraakie: melding over AI-tekst (${reason.label.lowercase()})"

    val body: String
        get() = buildString {
            appendLine("Melding over een AI-samenvatting in Spraakie")
            appendLine()
            appendLine("Reden: ${reason.label}")
            if (comment.isNotBlank()) appendLine("Toelichting: ${comment.trim()}")
            appendLine()
            appendLine("Stijl: $styleLabel")
            appendLine("Model: $engine")
            appendLine("App: Spraakie $appVersion")
            appendLine("Toestel: $device")
            if (includeSummary) {
                appendLine()
                appendLine("Samenvatting:")
                appendLine("\"\"\"")
                appendLine(summaryText.trim())
                appendLine("\"\"\"")
            }
        }.trimEnd()
}
