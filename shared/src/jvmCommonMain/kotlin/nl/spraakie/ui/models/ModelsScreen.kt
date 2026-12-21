package nl.spraakie.ui.models

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.ui.components.capitalized
import nl.spraakie.ui.components.LocalDeviceWords
import nl.spraakie.AppContainer
import nl.spraakie.platform.PickKind
import nl.spraakie.platform.PickedFile
import nl.spraakie.platform.rememberFilePicker
import nl.spraakie.ui.components.formatBytes
import nl.spraakie.data.Settings
import nl.spraakie.model.ModelKind
import nl.spraakie.model.ModelPart
import nl.spraakie.model.NpuEncoderKind
import nl.spraakie.model.ModelSpec
import nl.spraakie.model.ModelState
import nl.spraakie.ui.components.SpraakieTopBar
import nl.spraakie.ui.theme.LocalSpraakieColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(container: AppContainer, onLocalClick: () -> Unit) {
    val words = LocalDeviceWords.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val states by container.models.states.collectAsStateWithLifecycle()
    val imported by container.models.imported.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(Settings())
    var toDelete by remember { mutableStateOf<ModelSpec?>(null) }
    // 0 means unknown; then we don't block downloads.
    val freeBytes = remember(states) { container.platform.freeBytes() }
    // The speech model's encoder can run on the NPU: the Neural Engine of Macs with an Apple chip,
    // or the NPU of Intel Core Ultra processors (only offered when OpenVINO found it).
    val npuEncoder by produceState<NpuEncoderKind?>(null) {
        val platform = container.platform
        value = withContext(Dispatchers.IO) {
            runCatching {
                when (container.models.npuEncoder) {
                    NpuEncoderKind.CORE_ML -> NpuEncoderKind.CORE_ML.takeIf { platform.name == "macOS" && NativeRuntime.hasNeuralEngine(platform) }
                    NpuEncoderKind.OPEN_VINO -> NpuEncoderKind.OPEN_VINO.takeIf { NativeRuntime.openVinoNpu(platform) }
                }
            }.getOrNull()
        }
    }

    fun importModel(kind: ModelKind, file: PickedFile) = scope.launch {
        snackbar.showSnackbar("Model importeren…")
        runCatching { container.models.import(kind, file) }
            .onSuccess { spec ->
                if (spec.kind == ModelKind.SPEECH) container.settings.setSpeechModel(spec.id)
                else container.settings.setLanguageModel(spec.id)
                snackbar.showSnackbar("${spec.name} geïmporteerd en in gebruik genomen.")
            }
            .onFailure { snackbar.showSnackbar(it.message ?: "Importeren mislukt.") }
    }
    val pickSpeechModel = rememberFilePicker(PickKind.SPEECH_MODEL) { importModel(ModelKind.SPEECH, it) }
    val pickLanguageModel = rememberFilePicker(PickKind.LANGUAGE_MODEL) { importModel(ModelKind.LANGUAGE, it) }

    fun select(spec: ModelSpec) = scope.launch {
        if (spec.kind == ModelKind.SPEECH) container.settings.setSpeechModel(spec.id)
        else container.settings.setLanguageModel(spec.id)
    }

    Scaffold(
        topBar = { SpraakieTopBar(title = "Modellen", onLocalClick = onLocalClick) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { IntroCard(freeBytes) }

            ModelKind.entries.forEach { kind ->
                val models = nl.spraakie.model.ModelCatalog.byKind(kind) + imported.filter { it.kind == kind }
                val selectedId = when (kind) {
                    ModelKind.SPEECH -> settings.speechModelId
                    ModelKind.LANGUAGE -> settings.languageModelId
                    ModelKind.SPEAKER -> null // a single model: in use as soon as it is installed
                }
                item(key = "header-$kind") {
                    SectionHeader(
                        icon = when (kind) {
                            ModelKind.SPEECH -> Icons.Rounded.GraphicEq
                            ModelKind.LANGUAGE -> Icons.Rounded.AutoAwesome
                            ModelKind.SPEAKER -> Icons.Rounded.RecordVoiceOver
                        },
                        title = when (kind) {
                            ModelKind.SPEECH -> "Spraakherkenning"
                            ModelKind.LANGUAGE -> "Samenvatten"
                            ModelKind.SPEAKER -> "Sprekers"
                        },
                        subtitle = when (kind) {
                            ModelKind.SPEECH -> "Whisper zet je stem om in tekst."
                            ModelKind.LANGUAGE -> "Een taalmodel maakt de samenvattingen. Optioneel: zonder model werkt de basismethode."
                            ModelKind.SPEAKER -> "Optioneel: herkent wie er praat in gesprekken en vergaderingen."
                        },
                    )
                }
                items(models, key = { it.id }) { spec ->
                    ModelCard(
                        spec = spec,
                        state = states[spec.id] ?: ModelState.NotInstalled,
                        selected = selectedId == null || spec.id == selectedId,
                        freeBytes = freeBytes,
                        onDownload = { container.models.download(spec) },
                        onCancel = { container.models.cancelDownload(spec) },
                        onSelect = { select(spec) },
                        onDelete = { toDelete = spec },
                        encoderKind = npuEncoder,
                        encoderState = if (npuEncoder != null && container.models.encoderPart(spec) != null) {
                            states[container.models.encoderKey(spec)] ?: ModelState.NotInstalled
                        } else null,
                        onEncoderDownload = { container.models.downloadEncoder(spec) },
                        onEncoderCancel = { container.models.cancelEncoderDownload(spec) },
                        onEncoderDelete = {
                            scope.launch {
                                container.whisper.release()
                                container.models.deleteEncoder(spec)
                            }
                        },
                    )
                }
                if (kind != ModelKind.SPEAKER) item(key = "import-$kind") {
                    OutlinedButton(
                        onClick = { if (kind == ModelKind.SPEECH) pickSpeechModel() else pickLanguageModel() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.FileOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(if (kind == ModelKind.SPEECH) "Eigen Whisper-model importeren (.bin)" else "Eigen taalmodel importeren (.gguf)")
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    toDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("${spec.name} verwijderen?") },
            text = { Text("Het model wordt van ${words.thisOne} verwijderd. Je kunt het later opnieuw downloaden.") },
            confirmButton = {
                TextButton(onClick = {
                    toDelete = null
                    scope.launch {
                        when (spec.kind) {
                            ModelKind.SPEECH -> container.whisper.release()
                            ModelKind.LANGUAGE -> container.llama.release()
                            ModelKind.SPEAKER -> Unit // loaded only while a recording is processed
                        }
                        container.models.delete(spec)
                    }
                }) { Text("Verwijderen") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Annuleren") } },
        )
    }
}

@Composable
private fun IntroCard(freeBytes: Long) {
    val words = LocalDeviceWords.current
    val local = LocalSpraakieColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = local.localContainer, contentColor = local.onLocalContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Verified, null)
                Spacer(Modifier.size(10.dp))
                Text("Eenmalig downloaden, daarna offline", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Modellen komen van Hugging Face en worden met een SHA-256-controle geverifieerd. " +
                    "Daarna draaien ze volledig op ${words.yours}; er gaat geen audio of tekst naar internet.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(10.dp))
            if (freeBytes > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Storage, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Vrije opslag: ${formatBytes(freeBytes)}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String, subtitle: String) {
    Column(Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(8.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ModelCard(
    spec: ModelSpec,
    state: ModelState,
    selected: Boolean,
    freeBytes: Long,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    /** Which NPU the optional encoder download is for, and its state; null where there is none. */
    encoderKind: NpuEncoderKind? = null,
    encoderState: ModelState? = null,
    onEncoderDownload: () -> Unit = {},
    onEncoderCancel: () -> Unit = {},
    onEncoderDelete: () -> Unit = {},
) {
    val installed = state is ModelState.Installed
    val active = installed && selected
    Card(
        onClick = { if (installed) onSelect() },
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = if (active) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Column(Modifier.padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(spec.name, style = MaterialTheme.typography.titleMedium)
                if (spec.recommended) {
                    Spacer(Modifier.size(8.dp))
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(
                            "Aanbevolen",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (active) {
                    Icon(Icons.Rounded.CheckCircle, "In gebruik", tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.size(8.dp))
                }
            }
            Text(spec.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(formatBytes(spec.totalBytes), spec.source, spec.license).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            spec.notice?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, end = 8.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            when (state) {
                ModelState.NotInstalled, is ModelState.Failed -> {
                    if (state is ModelState.Failed) {
                        Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(6.dp))
                    }
                    val enoughSpace = freeBytes <= 0 || spec.totalBytes < freeBytes
                    if (spec.url != null) {
                        FilledTonalButton(onClick = onDownload, enabled = enoughSpace) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(if (state is ModelState.Failed) "Opnieuw proberen" else "Downloaden")
                        }
                        if (!enoughSpace) {
                            Text(
                                "Niet genoeg vrije opslag.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                is ModelState.Downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${formatBytes(state.downloadedBytes)} van " +
                                formatBytes(state.totalBytes),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Download stoppen") }
                }
                ModelState.Verifying -> Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("Controleren (SHA-256)…", style = MaterialTheme.typography.labelMedium)
                }
                is ModelState.Installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    if (active) {
                        Text(
                            if (spec.kind == ModelKind.SPEAKER) "Klaar · zet aan bij Opnemen" else "In gebruik",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        FilledTonalButton(onClick = onSelect) { Text("Gebruiken") }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Verwijderen") }
                }
            }
            if (installed && encoderState != null && encoderKind != null) {
                spec.npuEncoder(encoderKind)?.let { part: ModelPart ->
                    NpuEncoderRow(encoderKind, encoderState, part.sizeBytes, freeBytes, onEncoderDownload, onEncoderCancel, onEncoderDelete)
                }
            }
        }
    }
}

/**
 * The optional NPU version of a speech model's encoder: Core ML for the Neural Engine of a Mac with an
 * Apple chip, ONNX for the NPU of Intel Core Ultra processors.
 */
@Composable
private fun NpuEncoderRow(
    kind: NpuEncoderKind,
    state: ModelState,
    sizeBytes: Long,
    freeBytes: Long,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.padding(top = 8.dp, end = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Memory, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(8.dp))
            Text(if (kind == NpuEncoderKind.CORE_ML) "Neural Engine" else "NPU", style = MaterialTheme.typography.labelLarge)
        }
        when (state) {
            ModelState.NotInstalled, is ModelState.Failed -> {
                Text(
                    if (kind == NpuEncoderKind.CORE_ML) {
                        "Sneller transcriberen met de Neural Engine van je Mac. De eerste keer bereidt macOS " +
                            "het model een paar minuten voor."
                    } else {
                        "Sneller transcriberen met de NPU van je computer (Intel AI Boost). De eerste keer " +
                            "bereidt Spraakie het model een paar minuten voor."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state is ModelState.Failed) {
                    Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                val enoughSpace = freeBytes <= 0 || sizeBytes * 2 < freeBytes
                TextButton(onClick = onDownload, enabled = enoughSpace) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(if (state is ModelState.Failed) "Opnieuw proberen" else "Downloaden (${formatBytes(sizeBytes)})")
                }
            }
            is ModelState.Downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${formatBytes(state.downloadedBytes)} van ${formatBytes(state.totalBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Download stoppen") }
            }
            ModelState.Verifying -> Column {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    if (kind == NpuEncoderKind.CORE_ML) "Controleren en uitpakken…" else "Controleren…",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            is ModelState.Installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Geïnstalleerd · zet aan of uit bij Over",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDelete) { Text("Verwijderen") }
            }
        }
    }
}
