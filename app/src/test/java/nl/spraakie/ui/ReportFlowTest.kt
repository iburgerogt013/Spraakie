package nl.spraakie.ui

import android.content.Intent
import nl.spraakie.summary.AiReport
import nl.spraakie.platform.AndroidPlatform
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The e-mail a report becomes. (The dialog itself is not driven here: Robolectric never gets idle
 * with a text field inside a dialog window, for any dialog, so that part is checked by hand.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReportFlowTest {
    private val report = AiReport(
        reason = AiReport.Reason.OFFENSIVE,
        comment = "",
        includeSummary = true,
        summaryText = "- Pieter levert vrijdag aan.",
        styleLabel = "Actiepunten",
        engine = "Gemma 3 1B",
        appVersion = "1.1.1 (build 5)",
        device = "Pixel 9, Android 16",
    )

    @Test
    fun reportBecomesAnEmailToTheDeveloper() {
        val intent = AndroidPlatform.emailIntent("ontwikkelaar@example.com", report.subject, report.body)
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("mailto:", intent.dataString)
        assertArrayEquals(arrayOf("ontwikkelaar@example.com"), intent.getStringArrayExtra(Intent.EXTRA_EMAIL))
        assertEquals(report.subject, intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertTrue(intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("Pieter levert vrijdag aan."))
    }

    @Test
    fun withoutAContactAddressTheUserFillsItIn() {
        assertFalse(AndroidPlatform.emailIntent("", report.subject, report.body).hasExtra(Intent.EXTRA_EMAIL))
    }
}
