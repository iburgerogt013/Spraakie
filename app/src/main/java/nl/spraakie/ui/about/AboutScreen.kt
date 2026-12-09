package nl.spraakie.ui.about

import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import nl.spraakie.model.ModelNotices
import nl.spraakie.AppInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.spraakie.AppContainer
import nl.spraakie.BuildConfig
import nl.spraakie.data.Settings
import nl.spraakie.data.SettingsRepository
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.ui.components.SpraakieTopBar
import nl.spraakie.ui.theme.LocalSpraakieColors

private data class EngineInfo(val whisper: String, val llama: String, val cpu: String, val sherpa: String? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(container: AppContainer, onLocalClick: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsStateWithLifecycle(Settings())
    var engine by remember { mutableStateOf<EngineInfo?>(null) }
    LaunchedEffect(Unit) {
        engine = withContext(Dispatchers.IO) {
            runCatching {
                NativeRuntime.ensureLoaded(context)
                EngineInfo(
                    NativeRuntime.whisperVersion(),
                    NativeRuntime.llamaVersion(),
                    NativeRuntime.systemInfo(),
                    container.diarizer.version(),
                )
            }.getOrElse { EngineInfo("?", "?", it.message ?: "") }
        }
    }

    Scaffold(topBar = { SpraakieTopBar(title = "Over", showVersion = false, onLocalClick = onLocalClick) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Hero()
            PrivacyCard()

            SectionCard("Instellingen") {
                LanguageSetting(settings.language) { code -> scope.launch { container.settings.setLanguage(code) } }
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Nauwkeurige modus") },
                    supportingContent = { Text("Betere herkenning (beam search), maar langzamer.") },
                    trailingContent = {
                        Switch(
                            checked = settings.accurateMode,
                            onCheckedChange = { on -> scope.launch { container.settings.setAccurateMode(on) } },
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                HorizontalDivider()
                ThreadsSetting(settings.threads) { n -> scope.launch { container.settings.setThreads(n) } }
                HorizontalDivider()
                Column(Modifier.padding(16.dp)) {
                    Text("Taal van samenvattingen", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    val options = listOf("nl" to "Nederlands", "same" to "Taal van opname")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        options.forEachIndexed { i, (code, label) ->
                            SegmentedButton(
                                selected = settings.summaryLanguage == code,
                                onClick = { scope.launch { container.settings.setSummaryLanguage(code) } },
                                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            ) { Text(label) }
                        }
                    }
                }
            }

            TechnicalCard(engine)

            SectionCard("Licenties en vermeldingen") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NoticeText(
                        "Software",
                        "whisper.cpp en llama.cpp (MIT), sherpa-onnx (Apache 2.0) met ONNX Runtime (MIT), " +
                            "Jetpack Compose en AndroidX (Apache 2.0).",
                    )
                    NoticeText("Gemma", ModelNotices.GEMMA)
                    NoticeText("Llama", ModelNotices.LLAMA)
                    NoticeText("Sprekerherkenning", ModelNotices.SPEAKERS)
                    NoticeText(
                        "Overige modellen",
                        "Whisper (MIT, OpenAI) en Qwen 3.5 (Apache 2.0, Alibaba). Elk model toont zijn licentie op het tabblad Modellen.",
                    )
                }
            }

            SectionCard("Contact en privacy") {
                ListItem(
                    headlineContent = { Text("Privacybeleid") },
                    supportingContent = { Text(AppInfo.PRIVACY_POLICY_URL) },
                    modifier = Modifier.clickable { openUrl(context, AppInfo.PRIVACY_POLICY_URL) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                if (AppInfo.CONTACT_EMAIL.isNotBlank()) {
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Contact") },
                        supportingContent = { Text(AppInfo.CONTACT_EMAIL) },
                        modifier = Modifier.clickable { openUrl(context, "mailto:${AppInfo.CONTACT_EMAIL}") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Hero() {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(88.dp)
                .background(Brush.linearGradient(listOf(primary, tertiary)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("Spraakie", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Spraak naar tekst met lokale AI",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                "Versie ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun PrivacyCard() {
    val local = LocalSpraakieColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = local.localContainer, contentColor = local.onLocalContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Gemaakt voor privacy", style = MaterialTheme.typography.titleMedium)
            PrivacyLine(Icons.Rounded.PhoneAndroid, "Spraakherkenning en samenvatten draaien op deze telefoon.")
            PrivacyLine(Icons.Rounded.CloudOff, "Geen cloud, geen account, geen analytics.")
            PrivacyLine(Icons.Rounded.Lock, "Notities staan alleen in de afgeschermde app-opslag.")
        }
    }
}

@Composable
private fun PrivacyLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun NoticeText(title: String, text: String) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    }
}

@Composable
private fun LanguageSetting(current: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("Taal van opnames") },
        supportingContent = { Text("Een vaste taal is sneller en nauwkeuriger dan automatisch herkennen.") },
        trailingContent = {
            Box {
                TextButton(onClick = { open = true }) { Text(SettingsRepository.languageName(current)) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    SettingsRepository.languages.forEach { (code, name) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onChange(code) })
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun ThreadsSetting(current: Int, onChange: (Int) -> Unit) {
    val cores = Runtime.getRuntime().availableProcessors()
    var value by remember(current) { mutableFloatStateOf(current.toFloat()) }
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Rekenkernen", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (value.toInt() == 0) "Automatisch (${SettingsRepository.effectiveThreads(0)})" else "${value.toInt()}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            "Meer kernen is meestal sneller, maar gebruikt meer batterij. Dit toestel heeft $cores kernen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onChange(value.toInt()) },
            valueRange = 0f..cores.coerceAtMost(12).toFloat(),
            steps = (cores.coerceAtMost(12) - 1).coerceAtLeast(0),
        )
    }
}

@Composable
private fun TechnicalCard(engine: EngineInfo?) {
    var showCpu by remember { mutableStateOf(false) }
    SectionCard("Techniek") {
        Column(Modifier.animateContentSize()) {
            TechRow("App-versie", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            TechRow("Spraakherkenning", "whisper.cpp ${engine?.whisper ?: "…"}")
            TechRow("Taalmodellen", "llama.cpp ${engine?.llama ?: "…"}")
            TechRow(
                "Sprekerherkenning",
                when {
                    engine == null -> "sherpa-onnx …"
                    engine.sherpa == null -> "niet beschikbaar"
                    else -> "sherpa-onnx ${engine.sherpa}"
                },
            )
            TechRow("Toestel", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
            ListItem(
                headlineContent = { Text("Processorfuncties") },
                trailingContent = { Icon(if (showCpu) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
                modifier = Modifier.padding(0.dp),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                supportingContent = if (showCpu) {
                    { Text(engine?.cpu ?: "…", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                } else {
                    null
                },
            )
            TextButton(onClick = { showCpu = !showCpu }, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)) {
                Text(if (showCpu) "Verbergen" else "Tonen")
            }
        }
    }
}

@Composable
private fun TechRow(label: String, value: String) {
    ListItem(
        headlineContent = { Text(value) },
        overlineContent = { Text(label) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
