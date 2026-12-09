package nl.spraakie.ui.note

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.spraakie.ui.components.capitalized
import nl.spraakie.ui.components.LocalDeviceWords
import nl.spraakie.speakers.SpeakerText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import nl.spraakie.AppContainer
import nl.spraakie.data.Note
import nl.spraakie.data.SettingsRepository
import nl.spraakie.data.Summary
import nl.spraakie.summary.SummaryStyle
import nl.spraakie.ui.components.MarkdownLite
import nl.spraakie.ui.components.MarkdownText
import nl.spraakie.ui.components.SpraakieTopBar
import nl.spraakie.ui.theme.LocalSpraakieColors
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteScreen(
    container: AppContainer,
    noteId: String,
    onLocalClick: () -> Unit,
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
) {
    val words = LocalDeviceWords.current
    val vm: NoteViewModel = viewModel(key = noteId) { NoteViewModel(container, noteId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val platform = container.platform
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun copy(text: String) {
        platform.copyToClipboard("Spraakie", text)
        scope.launch { snackbar.showSnackbar("Gekopieerd") }
    }
    fun share(title: String, text: String) {
        if (!platform.share(title, text)) {
            platform.copyToClipboard(title, text)
            scope.launch { snackbar.showSnackbar("Gekopieerd. Plak de tekst waar je hem wilt delen.") }
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var reporting by remember { mutableStateOf<Summary?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.dismissMessage()
        }
    }
    LaunchedEffect(state.loaded, state.note) {
        if (state.loaded && state.note == null && container.notes.isLoaded) onBack()
    }

    Scaffold(
        topBar = {
            SpraakieTopBar(
                // The note's own title is shown large right below; leave room for the actions.
                title = "",
                showVersion = false,
                onLocalClick = onLocalClick,
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Terug") }
                },
                actions = {
                    IconButton(onClick = { state.note?.let { share(it.title, noteAsText(it)) } }) {
                        Icon(Icons.Rounded.Share, "Delen")
                    }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "Meer") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Naam wijzigen") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menuOpen = false; renaming = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Notitie verwijderen") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menuOpen = false; confirmDelete = true },
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val note = state.note ?: return@Scaffold
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { NoteHeader(note) }
            item { TranscriptCard(note, onSave = vm::updateTranscript, onRenameSpeaker = vm::renameSpeaker, onCopy = ::copy) }
            item {
                SummarizeCard(
                    state = state,
                    onStyle = vm::selectStyle,
                    onUseAi = vm::setUseAi,
                    onCustom = vm::setCustomInstruction,
                    onSummarize = vm::summarize,
                    onStop = vm::stop,
                    onOpenModels = onOpenModels,
                )
            }
            if (note.summaries.isNotEmpty()) {
                item {
                    Text(
                        "Samenvattingen",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    )
                }
            }
            items(note.summaries, key = { it.id }) { summary ->
                SummaryCard(
                    summary = summary,
                    onCopy = { copy(MarkdownLite.toPlainText(summary.text)) },
                    onShare = { share(note.title, MarkdownLite.toPlainText(summary.text)) },
                    onDelete = { vm.deleteSummary(summary.id) },
                    onReport = { reporting = summary },
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    reporting?.let { summary ->
        ReportDialog(
            summary = summary,
            platform = platform,
            onDismiss = { reporting = null },
            onSent = { opened ->
                vm.markReported(summary.id)
                reporting = null
                if (!opened) scope.launch { snackbar.showSnackbar("Geen e-mailapp gevonden. De melding staat op het klembord.") }
            },
        )
    }

    if (renaming) {
        var title by rememberSaveable { mutableStateOf(state.note?.title.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Naam wijzigen") },
            text = { OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(title); renaming = false }) { Text("Opslaan") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Annuleren") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Notitie verwijderen?") },
            text = { Text("De transcriptie en alle samenvattingen worden van ${words.thisOne} verwijderd.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteNote(onBack) }) { Text("Verwijderen") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuleren") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteHeader(note: Note) {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text(note.title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetaPill(Icons.Rounded.CalendarToday, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(note.createdAt)))
            if (note.durationMs > 0) MetaPill(Icons.Rounded.Timer, formatDuration(note.durationMs))
            note.language?.let { MetaPill(Icons.Rounded.Language, SettingsRepository.languageName(it)) }
            note.speechModel?.let { MetaPill(Icons.Rounded.GraphicEq, it) }
            if (note.speakers.isNotEmpty()) {
                MetaPill(Icons.Rounded.RecordVoiceOver, if (note.speakers.size == 1) "1 spreker" else "${note.speakers.size} sprekers")
            }
        }
    }
}

@Composable
private fun MetaPill(icon: ImageVector, text: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TranscriptCard(
    note: Note,
    onSave: (String) -> Unit,
    onRenameSpeaker: (Int, String) -> Unit,
    onCopy: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<Int?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(note.id) { mutableStateOf(note.transcript) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Transcriptie", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { onCopy(note.transcript) }) { Icon(Icons.Rounded.ContentCopy, "Kopiëren") }
                IconButton(onClick = { draft = note.transcript; editing = !editing }) { Icon(Icons.Rounded.Edit, "Bewerken") }
            }
            Column(Modifier.padding(end = 12.dp)) {
                if (editing) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp),
                    )
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = { editing = false }) { Text("Annuleren") }
                        TextButton(onClick = { onSave(draft); editing = false }) { Text("Opslaan") }
                    }
                } else if (note.speakers.isNotEmpty()) {
                    val paragraphs = SpeakerText.parse(note.transcript, note.speakers)
                    SpeakerChips(note.speakers, onRename = { renaming = it })
                    Spacer(Modifier.height(14.dp))
                    SpeakerParagraphs(paragraphs, note.speakers, if (expanded) Int.MAX_VALUE else 3)
                    if (paragraphs.size > 3 || note.transcript.length > 600) {
                        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.End)) {
                            Text(if (expanded) "Minder tonen" else "Alles tonen")
                        }
                    }
                } else {
                    Text(
                        note.transcript,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (expanded) Int.MAX_VALUE else 7,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (note.transcript.length > 350) {
                        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.End)) {
                            Text(if (expanded) "Minder tonen" else "Alles tonen")
                        }
                    }
                }
            }
        }
    }
    renaming?.let { index ->
        if (index in note.speakers.indices) {
            RenameSpeakerDialog(
                names = note.speakers,
                index = index,
                onDismiss = { renaming = null },
                onConfirm = { name -> onRenameSpeaker(index, name); renaming = null },
            )
        }
    }
}

private fun SummaryStyle.icon(): ImageVector = when (this) {
    SummaryStyle.SHORT -> Icons.AutoMirrored.Rounded.ShortText
    SummaryStyle.BULLETS -> Icons.AutoMirrored.Rounded.FormatListBulleted
    SummaryStyle.ACTIONS -> Icons.Rounded.Checklist
    SummaryStyle.MINUTES -> Icons.AutoMirrored.Rounded.EventNote
    SummaryStyle.SIMPLE -> Icons.Rounded.Lightbulb
    SummaryStyle.DETAILED -> Icons.AutoMirrored.Rounded.Article
    SummaryStyle.CUSTOM -> Icons.Rounded.Tune
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummarizeCard(
    state: NoteUiState,
    onStyle: (SummaryStyle) -> Unit,
    onUseAi: (Boolean) -> Unit,
    onCustom: (String) -> Unit,
    onSummarize: () -> Unit,
    onStop: () -> Unit,
    onOpenModels: () -> Unit,
) {
    val words = LocalDeviceWords.current
    val local = LocalSpraakieColors.current
    val aiActive = state.useAi && state.aiModel != null
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(10.dp))
                Text("Samenvatten", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Surface(shape = MaterialTheme.shapes.small, color = local.localContainer, contentColor = local.onLocalContainer) {
                    Text("op ${words.yours}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            Spacer(Modifier.height(14.dp))

            Text("Methode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = aiActive,
                    onClick = { onUseAi(true) },
                    enabled = state.aiModel != null && !state.generating,
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) {
                    Text(state.aiModel?.let { "AI · ${it.name}" } ?: "AI-model", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SegmentedButton(
                    selected = !aiActive,
                    onClick = { onUseAi(false) },
                    enabled = !state.generating,
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("Basis (snel)", maxLines = 1) }
            }
            if (state.aiModel == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Download een taalmodel voor AI-samenvattingen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenModels) { Text("Modellen") }
                }
            } else if (!aiActive) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Basis kiest de belangrijkste zinnen uit de tekst, zonder AI-model. Direct klaar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text("Stijl", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryStyle.entries.forEach { style ->
                    val available = aiActive || style.basicSupported
                    FilterChip(
                        selected = state.style == style,
                        onClick = { onStyle(style) },
                        enabled = available && !state.generating,
                        label = { Text(style.label) },
                        leadingIcon = { Icon(style.icon(), null, Modifier.size(18.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
            Text(
                if (state.styleAvailable) state.style.description else "${state.style.label} vereist een AI-model.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            AnimatedVisibility(state.style == SummaryStyle.CUSTOM && aiActive) {
                OutlinedTextField(
                    value = state.customInstruction,
                    onValueChange = onCustom,
                    label = { Text("Wat moet Spraakie doen?") },
                    placeholder = { Text("Bijv. schrijf een e-mail aan het team met de afspraken") },
                    minLines = 2,
                    enabled = !state.generating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                )
            }

            Spacer(Modifier.height(16.dp))
            val progress = state.progress
            if (progress == null) {
                Button(
                    onClick = onSummarize,
                    enabled = state.styleAvailable &&
                        (state.style != SummaryStyle.CUSTOM || state.customInstruction.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Samenvatten")
                }
                if (aiActive) {
                    Text(
                        "AI kan fouten maken. Controleer namen, data en bedragen.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                progress.stage,
                                style = MaterialTheme.typography.labelLarge,
                                color = local.local,
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(onClick = onStop) {
                                Icon(Icons.Rounded.Stop, null, Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Stop")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (progress.steps > 1) {
                            LinearProgressIndicator(
                                progress = { (progress.step - 1f) / progress.steps },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (progress.text.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            MarkdownText(progress.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(
    summary: Summary,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
) {
    val style = SummaryStyle.fromName(summary.style)
    var menu by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(style.icon(), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(style.label, style = MaterialTheme.typography.titleSmall)
                    Text(
                        listOfNotNull(
                            summary.engine,
                            summary.tokensPerSecond?.let { "%.1f tokens/s".format(it) },
                            "gemeld".takeIf { summary.reported },
                            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(summary.createdAt)),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, "Kopiëren") }
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Meer") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Delen") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menu = false; onShare() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (summary.reported) "Opnieuw melden" else "Melden") },
                        leadingIcon = { Icon(Icons.Rounded.Flag, null) },
                        onClick = { menu = false; onReport() },
                    )
                    DropdownMenuItem(
                        text = { Text("Verwijderen") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
            summary.customInstruction?.let {
                Text(
                    "“$it”",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, end = 12.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            MarkdownText(summary.text, Modifier.padding(end = 12.dp))
        }
    }
}

private fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun noteAsText(note: Note): String = buildString {
    append(note.title).append("\n\n")
    note.summaries.firstOrNull()?.let {
        append("Samenvatting (").append(SummaryStyle.fromName(it.style).label).append(")\n")
        append(MarkdownLite.toPlainText(it.text)).append("\n\n")
    }
    append("Transcriptie\n").append(note.transcript)
}
