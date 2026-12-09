package nl.spraakie.ui.note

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
import nl.spraakie.BuildInfo
import nl.spraakie.data.Summary
import nl.spraakie.platform.Platform
import nl.spraakie.summary.AiReport
import nl.spraakie.summary.SummaryStyle

/**
 * Lets the user flag an AI summary (offensive, wrong, ...) without leaving the app. The report is
 * composed here and handed to the user's e-mail app to send, because Spraakie has no server.
 */
@Composable
fun ReportDialog(summary: Summary, platform: Platform, onDismiss: () -> Unit, onSent: (emailOpened: Boolean) -> Unit) {
    var reason by rememberSaveable { mutableStateOf(AiReport.Reason.OFFENSIVE) }
    var comment by rememberSaveable { mutableStateOf("") }
    var includeSummary by rememberSaveable { mutableStateOf(true) }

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
                    appVersion = "${BuildInfo.VERSION_NAME} (build ${BuildInfo.VERSION_CODE})",
                    device = platform.deviceDescription,
                )
                val opened = platform.sendEmail(AppInfo.CONTACT_EMAIL, report.subject, report.body)
                // No e-mail app: put the report on the clipboard so it can be pasted elsewhere.
                if (!opened) platform.copyToClipboard("Spraakie-melding", report.subject + "\n\n" + report.body)
                onSent(opened)
            }) { Text("Melding opstellen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}
