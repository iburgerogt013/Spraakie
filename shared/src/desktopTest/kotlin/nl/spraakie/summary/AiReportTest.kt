package nl.spraakie.summary

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiReportTest {
    private fun report(include: Boolean, comment: String = "") = AiReport(
        reason = AiReport.Reason.WRONG,
        comment = comment,
        includeSummary = include,
        summaryText = "- Pieter levert vrijdag aan.",
        styleLabel = "Actiepunten",
        engine = "Gemma 3 1B",
        appVersion = "1.1.1 (build 5)",
        device = "Pixel 9, Android 16",
    )

    @Test
    fun bodyHasContextAndOptionalSummary() {
        val with = report(include = true, comment = "  Pieter zei maandag  ")
        assertTrue(with.subject.contains("onjuist of verzonnen"))
        assertTrue(with.body.contains("Reden: Onjuist of verzonnen"))
        assertTrue(with.body.contains("Toelichting: Pieter zei maandag"))
        assertTrue(with.body.contains("Model: Gemma 3 1B"))
        assertTrue(with.body.contains("- Pieter levert vrijdag aan."))

        val without = report(include = false)
        assertFalse(without.body.contains("Pieter levert"))
        assertFalse(without.body.contains("Toelichting"))
    }
}
