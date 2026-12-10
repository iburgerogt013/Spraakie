package nl.spraakie.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nl.spraakie.BuildInfo
import nl.spraakie.platform.rememberIsOnline
import nl.spraakie.ui.theme.LocalSpraakieColors

/** Explains, in plain language, that everything happens on this device. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySheet(
    speechModel: String?,
    languageModel: String?,
    onDismiss: () -> Unit,
) {
    val words = LocalDeviceWords.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val local = LocalSpraakieColors.current
    val online by rememberIsOnline()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .background(local.localContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Shield, null, tint = local.onLocalContainer, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text("Alles blijft op ${words.yours}", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "Spraakie gebruikt lokale AI. Je stem, je tekst en je samenvattingen worden nergens naartoe gestuurd.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PrivacyRow(
                    Icons.Rounded.GraphicEq,
                    "Spraakherkenning op ${words.yours}",
                    (speechModel ?: "Whisper") + " draait op de processor (of de GPU) van ${words.thisOne}.",
                )
                PrivacyRow(
                    Icons.Rounded.AutoAwesome,
                    "Samenvatten op ${words.yours}",
                    (languageModel?.let { "$it draait" } ?: "Het taalmodel draait") + " lokaal, zonder cloud.",
                )
                PrivacyRow(Icons.Rounded.CloudOff, "Geen cloud, geen account", "Geen servers, geen tracking, geen advertenties.")
                PrivacyRow(Icons.Rounded.Lock, "Privé opgeslagen", "Notities staan alleen in de beveiligde app-opslag.")
                PrivacyRow(
                    Icons.Rounded.Download,
                    "Internet alleen voor modellen",
                    "Alleen als jij zelf een model downloadt. Daarna werkt alles offline.",
                )
            }

            Spacer(Modifier.height(20.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (online) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                        null,
                        tint = local.local,
                    )
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (online) "Netwerk: verbonden, niet gebruikt" else "Netwerk: offline",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            if (online) "Opnemen, transcriberen en samenvatten gebruiken geen internet."
                            else "Werkt prima: alles gebeurt op ${words.thisOne}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.AirplanemodeActive,
                    null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    "Probeer het zelf: zet vliegtuigmodus aan, Spraakie werkt gewoon door.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Spraakie ${BuildInfo.VERSION_NAME} (build ${BuildInfo.VERSION_CODE})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PrivacyRow(icon: ImageVector, title: String, body: String) {
    val local = LocalSpraakieColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = local.local, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
