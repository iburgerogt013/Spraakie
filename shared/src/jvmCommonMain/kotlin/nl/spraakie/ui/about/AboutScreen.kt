package nl.spraakie.ui.about

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import nl.spraakie.ui.components.capitalized
import nl.spraakie.ui.components.LocalDeviceWords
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
import androidx.compose.material.icons.rounded.Computer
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.spraakie.AppContainer
import nl.spraakie.BuildInfo
import nl.spraakie.data.Settings
import nl.spraakie.data.SettingsRepository
import nl.spraakie.engine.GpuDevice
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.model.ModelState
import nl.spraakie.ui.components.SpraakieTopBar
import nl.spraakie.ui.theme.LocalSpraakieColors

private data class EngineInfo(
    val whisper: String,
    val llama: String,
    val cpu: String,
    val sherpa: String? = null,
    val gpus: List<GpuDevice> = emptyList(),
    /** Whether this build can use the Neural Engine (Core ML on a Mac with an Apple chip). */
    val neuralEngine: Boolean = false,
    /** Whether this build can use the Hexagon NPU (Snapdragon phones). */
    val hexagon: Boolean = false,
    /** The NPU found for summaries (Hexagon or Intel), null when none or switched off. */
    val npu: String? = null,
    /** Whether this build can use the NPU of Intel Core Ultra processors (OpenVINO). */
    val openVino: Boolean = false,
    /** Why an NPU that was found could not be started, if so. */
    val npuError: String? = null,
) {
    /** Whether this build can summarise on an NPU (Snapdragon phones, Intel Core Ultra). */
    val summaryNpu: Boolean get() = hexagon || openVino
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(container: AppContainer, onLocalClick: () -> Unit) {
    val platform = container.platform
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsStateWithLifecycle(Settings())
    var engine by remember { mutableStateOf<EngineInfo?>(null) }
    LaunchedEffect(Unit) {
        engine = withContext(Dispatchers.IO) {
            runCatching {
                NativeRuntime.ensureLoaded(platform)
                EngineInfo(
                    NativeRuntime.whisperVersion(),
                    NativeRuntime.llamaVersion(),
                    NativeRuntime.systemInfo(),
                    container.diarizer.version(),
                    NativeRuntime.gpus(),
                    NativeRuntime.hasNeuralEngine(platform),
                    NativeRuntime.hasHexagon(platform),
                    if (NativeRuntime.npuBackendsLoaded) NativeRuntime.npu() else null,
                    NativeRuntime.hasOpenVino(platform),
                    NativeRuntime.npuError(),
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
                if (platform.supportsZoom) {
                    ZoomSetting(settings.zoom) { z -> scope.launch { container.settings.setZoom(z) } }
                    HorizontalDivider()
                }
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
                var blocked by remember { mutableStateOf(container.gpuGuard.isBlocked) }
                GpuSetting(
                    on = settings.gpu && !blocked,
                    blocked = blocked,
                    gpus = engine?.gpus,
                    needsRestart = engine != null && !NativeRuntime.gpuBackendsLoaded,
                ) { on ->
                    if (on) {
                        container.gpuGuard.reset()
                        blocked = false
                    }
                    scope.launch { container.settings.setGpu(on) }
                }
                if (engine?.neuralEngine == true || engine?.summaryNpu == true) {
                    HorizontalDivider()
                    val states by container.models.states.collectAsStateWithLifecycle()
                    val speech = container.models.spec(settings.speechModelId)
                    var npuBlocked by remember { mutableStateOf(container.npuGuard.isBlocked) }
                    NpuSetting(
                        engine = engine!!,
                        on = settings.npu && !npuBlocked,
                        blocked = npuBlocked,
                        installed = speech != null && states[container.models.encoderKey(speech)] is ModelState.Installed,
                    ) { on ->
                        if (on) {
                            container.npuGuard.reset()
                            npuBlocked = false
                        }
                        scope.launch { container.settings.setNpu(on) }
                    }
                }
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

            var crashReport by remember { mutableStateOf(container.crashReport.text) }
            crashReport?.let { report ->
                CrashReportCard(
                    report = report,
                    onCopy = { platform.copyToClipboard("Crashrapport Spraakie", report) },
                    onShare = {
                        if (!platform.share("Crashrapport Spraakie", report)) {
                            platform.copyToClipboard("Crashrapport Spraakie", report)
                        }
                    },
                    onDismiss = {
                        container.crashReport.dismiss()
                        crashReport = null
                    },
                )
            }

            TechnicalCard(engine, platform.deviceDescription) {
                scope.launch {
                    val log = withContext(Dispatchers.IO) { container.crashReport.currentRun(platform) }
                    if (!platform.share("Logboek Spraakie", log)) platform.copyToClipboard("Logboek Spraakie", log)
                }
            }

            SectionCard("Licenties en vermeldingen") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NoticeText(
                        "Software",
                        "whisper.cpp en llama.cpp (MIT), sherpa-onnx (Apache 2.0) met ONNX Runtime (MIT), " +
                            "Jetpack Compose en AndroidX (Apache 2.0)" +
                            (if (engine?.openVino == true) ", OpenVINO en oneTBB (Apache 2.0, Intel)." else "."),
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
                    modifier = Modifier.clickable { platform.openUrl(AppInfo.PRIVACY_POLICY_URL) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                if (AppInfo.CONTACT_EMAIL.isNotBlank()) {
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Contact") },
                        supportingContent = { Text(AppInfo.CONTACT_EMAIL) },
                        modifier = Modifier.clickable { platform.openUrl("mailto:${AppInfo.CONTACT_EMAIL}") },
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
                "Versie ${BuildInfo.VERSION_NAME} (build ${BuildInfo.VERSION_CODE})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun PrivacyCard() {
    val words = LocalDeviceWords.current
    val local = LocalSpraakieColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = local.localContainer, contentColor = local.onLocalContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Gemaakt voor privacy", style = MaterialTheme.typography.titleMedium)
            PrivacyLine(if (words.kind == "telefoon") Icons.Rounded.PhoneAndroid else Icons.Rounded.Computer, "Spraakherkenning en samenvatten draaien op ${words.thisOne}.")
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
private fun ZoomSetting(current: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("Weergavegrootte") },
        supportingContent = { Text("Alles groter of kleiner maken. Sneltoetsen: Ctrl + en Ctrl − (Ctrl 0 = normaal).") },
        trailingContent = {
            Box {
                TextButton(onClick = { open = true }) { Text("$current%") }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    SettingsRepository.zoomSteps.forEach { z ->
                        DropdownMenuItem(
                            text = { Text(if (z == 100) "100% (normaal)" else "$z%") },
                            onClick = { open = false; onChange(z) },
                        )
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun ThreadsSetting(current: Int, onChange: (Int) -> Unit) {
    val words = LocalDeviceWords.current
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
            "Meer kernen is meestal sneller, maar gebruikt meer stroom. ${words.thisOne.capitalized()} heeft $cores kernen.",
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
private fun GpuSetting(on: Boolean, blocked: Boolean, gpus: List<GpuDevice>?, needsRestart: Boolean, onChange: (Boolean) -> Unit) {
    val words = LocalDeviceWords.current
    val gpu = gpus?.firstOrNull()
    val text = when {
        blocked -> "Uitgezet omdat Spraakie vastliep tijdens het gebruik van de GPU. Zet de schakelaar aan om het opnieuw te proberen."
        !on -> "Uit: alles draait op de processor."
        gpus == null -> "Zoeken naar een GPU…"
        needsRestart -> "Herstart Spraakie om de GPU te gebruiken."
        gpu == null -> "Geen geschikte GPU gevonden in ${words.thisOne}; Spraakie gebruikt de processor."
        else -> "Sneller transcriberen en samenvatten met ${gpu.label}. Lukt dat niet, dan gebruikt Spraakie de processor."
    }
    ListItem(
        headlineContent = { Text("Versnelling met de GPU") },
        supportingContent = { Text(text) },
        trailingContent = { Switch(checked = on, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/**
 * The NPU switch. On a Mac it is the Neural Engine for speech recognition (with a downloaded Core ML
 * version of the speech model); on Snapdragon phones the NPU for summaries; on Intel Core Ultra
 * processors the NPU for summaries and, with a downloaded NPU version of the speech model, for
 * speech recognition.
 */
@Composable
private fun NpuSetting(engine: EngineInfo, on: Boolean, blocked: Boolean, installed: Boolean, onChange: (Boolean) -> Unit) {
    val words = LocalDeviceWords.current
    val apple = engine.neuralEngine
    val name = if (apple) "de Neural Engine" else "de NPU"
    val text = when {
        blocked -> "Uitgezet omdat Spraakie vastliep tijdens het gebruik van $name. " +
            "Zet de schakelaar aan om het opnieuw te proberen."
        apple && !on -> "Uit: spraakherkenning gebruikt de GPU of de processor."
        apple && installed -> "Spraakherkenning gebruikt de Neural Engine van je Mac."
        apple -> "Download bij Modellen de Neural Engine-versie van je spraakmodel om die te gebruiken."
        !on -> "Uit: samenvatten gebruikt de GPU of de processor."
        !NativeRuntime.npuBackendsLoaded -> "Herstart Spraakie om de NPU te gebruiken."
        engine.npu == null && engine.npuError != null -> "De NPU van ${words.thisOne} kon niet worden gestart " +
            "(${engine.npuError}). Spraakie gebruikt de GPU of de processor."
        engine.npu == null && engine.openVino -> "Geen geschikte NPU gevonden in ${words.thisOne} (Intel Core Ultra " +
            "met het NPU-stuurprogramma nodig); Spraakie gebruikt de GPU of de processor."
        engine.npu == null -> "Geen geschikte NPU gevonden in ${words.thisOne} (Snapdragon 8 Gen 2 of nieuwer nodig); " +
            "Spraakie gebruikt de GPU of de processor."
        engine.openVino && installed -> "Sneller transcriberen en samenvatten met de NPU van ${words.thisOne} " +
            "(${engine.npu}). De eerste keer per model duurt het laden langer. Lukt het niet, dan gebruikt Spraakie " +
            "de GPU of de processor."
        engine.openVino -> "Sneller samenvatten met de NPU van ${words.thisOne} (${engine.npu}). Download bij Modellen " +
            "de NPU-versie van je spraakmodel om ook sneller te transcriberen. De eerste keer per model duurt het laden " +
            "langer. Lukt het niet, dan gebruikt Spraakie de GPU of de processor."
        else -> "Sneller samenvatten met de NPU van ${words.thisOne} (${engine.npu}). Lukt dat niet, dan gebruikt " +
            "Spraakie de GPU of de processor."
    }
    ListItem(
        headlineContent = { Text(if (apple) "Versnelling met de Neural Engine" else "Versnelling met de NPU") },
        supportingContent = { Text(text) },
        trailingContent = { Switch(checked = on, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun CrashReportCard(report: String, onCopy: () -> Unit, onShare: () -> Unit, onDismiss: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    SectionCard("Vorige keer gestopt") {
        Column(Modifier.padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Spraakie stopte de vorige keer onverwacht, of terwijl de GPU of NPU bezig was. Wil je helpen " +
                    "dit op te lossen? Deel dit rapport met de ontwikkelaar. Er staat niets in van je opnames, " +
                    "teksten of notities.",
            )
            if (show) {
                Text(report, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { show = !show }) { Text(if (show) "Verbergen" else "Tonen") }
                TextButton(onClick = onCopy) { Text("Kopiëren") }
                TextButton(onClick = onShare) { Text("Delen") }
                TextButton(onClick = onDismiss) { Text("Wissen") }
            }
        }
    }
}

@Composable
private fun TechnicalCard(engine: EngineInfo?, device: String, onShareLog: () -> Unit) {
    var showCpu by remember { mutableStateOf(false) }
    SectionCard("Techniek") {
        Column(Modifier.animateContentSize()) {
            TechRow("App-versie", "${BuildInfo.VERSION_NAME} (build ${BuildInfo.VERSION_CODE})")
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
            TechRow(LocalDeviceWords.current.kind.capitalized(), device)
            TechRow(
                "GPU",
                when {
                    engine == null -> "…"
                    engine.gpus.isEmpty() -> "geen (of uitgezet)"
                    else -> engine.gpus.joinToString("\n") { it.label }
                },
            )
            TechRow(
                "NPU",
                when {
                    engine == null -> "…"
                    engine.neuralEngine -> "Apple Neural Engine (Core ML)"
                    engine.npu != null -> engine.npu
                    engine.npuError != null -> "kon niet worden gestart: ${engine.npuError}"
                    engine.summaryNpu && NativeRuntime.npuBackendsLoaded -> "geen geschikte gevonden"
                    engine.summaryNpu -> "uitgezet"
                    else -> "geen ondersteuning in deze versie"
                },
            )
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
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Logboek") },
                supportingContent = {
                    Text("Werkt iets niet? Deel het logboek met de ontwikkelaar. Er staat niets in van je opnames, teksten of notities.")
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            TextButton(onClick = onShareLog, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)) {
                Text("Logboek delen")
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
