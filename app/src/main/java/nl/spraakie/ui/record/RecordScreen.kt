package nl.spraakie.ui.record

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.spraakie.AppContainer
import nl.spraakie.data.SettingsRepository
import nl.spraakie.ui.components.RecordButton
import nl.spraakie.ui.components.SpraakieTopBar
import nl.spraakie.ui.components.Waveform
import nl.spraakie.ui.theme.LocalSpraakieColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(
    container: AppContainer,
    onLocalClick: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenModels: () -> Unit,
) {
    val vm: RecordViewModel = viewModel { RecordViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val openNote by vm.openNote.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startRecording()
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importAudio(uri)
    }

    LaunchedEffect(openNote) {
        openNote?.let {
            onOpenNote(it)
            vm.consumeOpenNote()
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            vm.dismissError()
        }
    }
    val busy = state.phase != RecordPhase.Idle
    val view = LocalView.current
    DisposableEffect(busy) {
        view.keepScreenOn = busy
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        topBar = { SpraakieTopBar(title = "Spraakie", onLocalClick = onLocalClick) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!state.speechModelReady && state.phase == RecordPhase.Idle) {
                ModelMissingCard(onOpenModels)
                Spacer(Modifier.height(16.dp))
            }

            Spacer(Modifier.height(24.dp))
            AnimatedContent(
                targetState = headerFor(state),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "header",
            ) { (title, subtitle) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        title,
                        style = if (state.phase == RecordPhase.Recording) {
                            MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                        } else {
                            MaterialTheme.typography.headlineMedium
                        },
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            when (val phase = state.phase) {
                is RecordPhase.Transcribing -> ProgressCard(
                    title = "Transcriberen op je toestel",
                    progress = phase.progress / 100f,
                    label = "${phase.progress}%",
                    preview = phase.preview,
                    onCancel = vm::cancel,
                )
                is RecordPhase.Diarizing -> ProgressCard(
                    title = "Sprekers herkennen op je toestel",
                    progress = phase.progress / 100f,
                    label = "${phase.progress}%",
                    preview = "",
                    onCancel = vm::cancel,
                )
                is RecordPhase.Decoding -> ProgressCard(
                    title = "Audio voorbereiden",
                    progress = phase.progress,
                    label = "${(phase.progress * 100).toInt()}%",
                    preview = "",
                    onCancel = vm::cancel,
                )
                else -> {
                    val recording = phase == RecordPhase.Recording
                    Box(Modifier.heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                        if (recording) {
                            Waveform(
                                state.levels,
                                color = if (state.paused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    RecordButton(
                        recording = recording,
                        level = state.levels.lastOrNull() ?: 0f,
                        enabled = state.speechModelReady || recording,
                        onClick = {
                            if (recording) {
                                vm.stopAndTranscribe()
                            } else if (
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                vm.startRecording()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                    )
                    AnimatedVisibility(recording) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                            LabeledIconButton(
                                label = "Weggooien",
                                onClick = vm::cancel,
                            ) { Icon(Icons.Rounded.Close, contentDescription = "Opname weggooien") }
                            LabeledIconButton(
                                label = if (state.paused) "Hervatten" else "Pauze",
                                onClick = vm::togglePause,
                            ) {
                                Icon(
                                    if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (state.paused) "Hervatten" else "Pauzeren",
                                )
                            }
                        }
                    }
                    AnimatedVisibility(!recording) {
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("audio/*")) },
                            enabled = state.speechModelReady,
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Icon(Icons.Rounded.AudioFile, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Audiobestand transcriberen")
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            if (state.phase == RecordPhase.Idle) {
                SpeakersCard(
                    state = state,
                    onToggle = vm::setDiarize,
                    onCount = vm::setSpeakerCount,
                    onOpenModels = onOpenModels,
                )
                Spacer(Modifier.height(12.dp))
            }
            EngineInfo(state)
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun headerFor(state: RecordUiState): Pair<String, String> = when (state.phase) {
    RecordPhase.Recording -> formatElapsed(state.elapsedMs) to
        if (state.paused) "Gepauzeerd" else "Opname loopt · tik op stop om te transcriberen"
    is RecordPhase.Transcribing -> "Even geduld…" to "Je opname wordt omgezet naar tekst, zonder internet."
    is RecordPhase.Decoding -> "Bestand inlezen…" to "Het audiobestand wordt op je toestel gedecodeerd."
    is RecordPhase.Diarizing -> "Bijna klaar…" to "Spraakie zoekt uit wie wat zei, zonder internet."
    RecordPhase.Idle -> "Wat wil je vastleggen?" to "Tik op de microfoon en begin met praten."
}

private fun formatElapsed(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
private fun LabeledIconButton(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(52.dp)) { icon() }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ProgressCard(title: String, progress: Float, label: String, preview: String, onCancel: () -> Unit) {
    val local = LocalSpraakieColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = local.local)
                Spacer(Modifier.size(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            if (preview.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "…" + preview.takeLast(280),
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text("Annuleren") }
        }
    }
}

@Composable
private fun ModelMissingCard(onOpenModels: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("Nog één stap", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Download eenmalig een spraakmodel. Daarna werkt Spraakie volledig offline op je telefoon.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onOpenModels) {
                Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Model kiezen")
            }
        }
    }
}

@Composable
private fun EngineInfo(state: RecordUiState) {
    val local = LocalSpraakieColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Memory, null, tint = local.local, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Verwerking op dit toestel", style = MaterialTheme.typography.labelLarge)
                Text(
                    listOfNotNull(
                        state.speechModel?.name ?: "Geen spraakmodel",
                        SettingsRepository.languageName(state.settings.language),
                        "sprekers aan".takeIf { state.settings.diarize && state.speakerModelReady },
                        "${state.threads} rekenkernen",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Switch for speaker recognition, with the expected number of speakers when it is on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeakersCard(
    state: RecordUiState,
    onToggle: (Boolean) -> Unit,
    onCount: (Int) -> Unit,
    onOpenModels: () -> Unit,
) {
    val on = state.settings.diarize && state.speakerModelReady
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.RecordVoiceOver, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Sprekers herkennen", style = MaterialTheme.typography.labelLarge)
                    Text(
                        when {
                            !state.speakerModelReady -> "Download eerst het sprekermodel."
                            on -> "Spreker 1, Spreker 2, … in de tekst"
                            else -> "Voor gesprekken en vergaderingen"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.speakerModelReady) {
                    Switch(checked = on, onCheckedChange = onToggle)
                } else {
                    TextButton(onClick = onOpenModels) { Text("Modellen") }
                }
            }
            AnimatedVisibility(on) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Aantal sprekers",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    val options = listOf(0, 2, 3, 4, 5, 6)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        options.forEachIndexed { i, n ->
                            SegmentedButton(
                                selected = state.settings.speakerCount == n,
                                onClick = { onCount(n) },
                                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                icon = {},
                                label = { Text(if (n == 0) "Auto" else "$n", maxLines = 1) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (state.settings.speakerCount == 0) "Weet je hoeveel mensen er praten? Kies het aantal, dan gaat het beter."
                        else "Spraakie verdeelt de tekst over ${state.settings.speakerCount} sprekers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
