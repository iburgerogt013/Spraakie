package nl.spraakie.ui.note

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import nl.spraakie.AppInfo
import nl.spraakie.BuildConfig
import nl.spraakie.data.Summary
import nl.spraakie.summary.AiReport
import nl.spraakie.summary.SummaryStyle

/**
 * Lets the user flag an AI summary (offensive, wrong, ...) without leaving the app. The report is
 * composed here and handed to the user's e-mail app to send, because Spraakie has no server.
 */
@Composable
fun ReportDialog(summary: Summary, onDismiss: () -> Unit, onSent: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf(AiReport.Reason.OFFENSIVE) }
    var comment by rememberSaveable { mutableStateOf("") }
    var includeSummary by rememberSaveable { mutableStateOf(true) }
    val context = androidx.compose.ui.platform.LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI-tekst melden") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Klopt deze samenvatting niet of is hij ongepast? Laat het de ontwikkelaar weten. " +
                        "Spraakie heeft geen server: je melding wordt een e-mail die je eerst zelf ziet en verstuurt. " +
                        "Je opname en transcriptie worden nooit meegestuurd.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                AiReport.Reason.entries.forEach { r ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = reason == r, onClick = { reason = r }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == r, onClick = null)
                        Text(r.label, Modifier.padding(start = 8.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it.take(1000) },
                    label = { Text("Toelichting (optioneel)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = includeSummary, onValueChange = { includeSummary = it }, role = Role.Checkbox),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = includeSummary, onCheckedChange = null)
                    Text("Samenvatting meesturen", Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val report = AiReport(
                    reason = reason,
                    comment = comment,
                    includeSummary = includeSummary,
                    summaryText = summary.text,
                    styleLabel = SummaryStyle.fromName(summary.style).label,
                    engine = summary.engine,
                    appVersion = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    device = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
                )
                sendReport(context, report)
                onSent()
            }) { Text("Melding opstellen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}

/** The e-mail that carries a report; only e-mail apps answer ACTION_SENDTO with a mailto: address. */
internal fun reportIntent(report: AiReport, to: String = AppInfo.CONTACT_EMAIL): Intent =
    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
        if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
        putExtra(Intent.EXTRA_SUBJECT, report.subject)
        putExtra(Intent.EXTRA_TEXT, report.body)
    }

private fun sendReport(context: Context, report: AiReport) {
    val intent = reportIntent(report)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // No e-mail app: put the report on the clipboard so it can be pasted elsewhere.
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Spraakie-melding", report.subject + "\n\n" + report.body))
        android.widget.Toast.makeText(
            context,
            "Geen e-mailapp gevonden. De melding staat op het klembord.",
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}
