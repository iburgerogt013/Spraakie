package nl.spraakie.ui.note

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.spraakie.speakers.SpeakerText

/** A distinct, readable colour per speaker, for light and dark themes. */
@Composable
fun speakerColor(index: Int): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val light = listOf(0xFF5B3FD6, 0xFF0B7A55, 0xFFB24A00, 0xFF0B63B0, 0xFFB0226A, 0xFF5D6B00, 0xFF00737A, 0xFF8A3FB0)
    val night = listOf(0xFFC7B8FF, 0xFF7EDDB4, 0xFFFFB58A, 0xFF9CCBFF, 0xFFFFA8D0, 0xFFD4E07A, 0xFF7FDCE3, 0xFFE2B5FF)
    return Color((if (dark) night else light)[index % light.size])
}

/** The speakers of a note as small coloured chips; tap one to give it a name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeakerChips(names: List<String>, onRename: (Int) -> Unit) {
    val tap = nl.spraakie.ui.components.LocalDeviceWords.current.tap
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, name ->
            Surface(
                onClick = { onRename(i) },
                shape = CircleShape,
                color = speakerColor(i).copy(alpha = 0.14f),
                modifier = Modifier.semantics { contentDescription = "$name, ${tap} om de naam te wijzigen" },
            ) {
                Row(
                    Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(speakerColor(i)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(name, style = MaterialTheme.typography.labelLarge, color = speakerColor(i))
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.Edit, null, Modifier.size(14.dp), tint = speakerColor(i))
                }
            }
        }
    }
}

/** The transcript as turns: a coloured speaker name above each paragraph. */
@Composable
fun SpeakerParagraphs(paragraphs: List<SpeakerText.Paragraph>, names: List<String>, maxParagraphs: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        paragraphs.take(maxParagraphs).forEach { p ->
            Row {
                val color = p.speaker?.let { speakerColor(it) } ?: MaterialTheme.colorScheme.outlineVariant
                Box(
                    Modifier
                        .width(3.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(color),
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    if (p.speaker != null) {
                        Text(
                            names[p.speaker],
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = color,
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        p.text,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (maxParagraphs == Int.MAX_VALUE) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun RenameSpeakerDialog(names: List<String>, index: Int, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember(index) { mutableStateOf(names[index]) }
    val error = SpeakerText.nameError(value, names, index)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Naam van ${names[index]}") },
        text = {
            Column {
                Text(
                    "De naam wordt aangepast in de tekst en in de samenvattingen van deze notitie.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    label = { Text("Naam") },
                    isError = error != null && value.isNotEmpty(),
                    supportingText = { if (error != null && value.isNotEmpty()) Text(error) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.trim()) }, enabled = error == null) { Text("Opslaan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}
