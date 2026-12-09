package nl.spraakie.ui.note

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.spraakie.AppContainer
import nl.spraakie.data.Note
import nl.spraakie.data.Settings
import nl.spraakie.data.SettingsRepository
import nl.spraakie.data.Summary
import nl.spraakie.model.ModelKind
import nl.spraakie.model.ModelSpec
import nl.spraakie.speakers.SpeakerText
import nl.spraakie.summary.SummaryEngine
import nl.spraakie.summary.SummaryOutcome
import nl.spraakie.summary.SummaryProgress
import nl.spraakie.summary.SummaryStyle
import java.util.UUID

data class NoteUiState(
    val loaded: Boolean = false,
    val note: Note? = null,
    val style: SummaryStyle = SummaryStyle.BULLETS,
    val useAi: Boolean = true,
    val aiModel: ModelSpec? = null,
    val customInstruction: String = "",
    val progress: SummaryProgress? = null,
    val settings: Settings = Settings(),
    val message: String? = null,
) {
    val generating: Boolean get() = progress != null
    val engine: SummaryEngine get() = if (useAi && aiModel != null) SummaryEngine.Ai(aiModel) else SummaryEngine.Basic
    val styleAvailable: Boolean get() = engine is SummaryEngine.Ai || style.basicSupported
}

class NoteViewModel(private val container: AppContainer, private val noteId: String) : ViewModel() {
    private val style = MutableStateFlow<SummaryStyle?>(null)
    private val useAi = MutableStateFlow(true)
    private val custom = MutableStateFlow("")
    private val progress = MutableStateFlow<SummaryProgress?>(null)
    private val message = MutableStateFlow<String?>(null)
    private var job: Job? = null

    private data class Local(
        val style: SummaryStyle?,
        val useAi: Boolean,
        val custom: String,
        val progress: SummaryProgress?,
        val message: String?,
    )

    private val local = combine(style, useAi, custom, progress, message) { s, a, c, p, m -> Local(s, a, c, p, m) }

    val state: StateFlow<NoteUiState> = combine(
        container.notes.note(noteId),
        container.settings.settings,
        container.models.states,
        local,
    ) { note, settings, _, l ->
        val ai = container.models.spec(settings.languageModelId)?.takeIf { container.models.isInstalled(it.id) }
            ?: container.models.installed(ModelKind.LANGUAGE).firstOrNull()
        NoteUiState(
            loaded = true,
            note = note,
            style = l.style ?: SummaryStyle.fromName(settings.lastStyle),
            useAi = l.useAi,
            aiModel = ai,
            customInstruction = l.custom,
            progress = l.progress,
            settings = settings,
            message = l.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoteUiState())

    init {
        viewModelScope.launch { container.notes.load() }
    }

    fun selectStyle(s: SummaryStyle) {
        style.value = s
        viewModelScope.launch { container.settings.setLastStyle(s.name) }
    }

    fun setUseAi(on: Boolean) {
        useAi.value = on
    }

    fun setCustomInstruction(text: String) {
        custom.value = text
    }

    fun dismissMessage() {
        message.value = null
    }

    fun summarize() {
        if (job?.isActive == true) return
        val current = state.value
        val note = current.note ?: return
        val engine = current.engine
        val chosenStyle = current.style
        job = viewModelScope.launch {
            progress.value = SummaryProgress("Voorbereiden…")
            val settings = container.settings.settings.first()
            try {
                val outcome = container.summarizer.summarize(
                    transcript = note.transcript,
                    speakers = note.speakers,
                    style = chosenStyle,
                    engine = engine,
                    customInstruction = current.customInstruction,
                    summaryLanguage = settings.summaryLanguage,
                    threads = SettingsRepository.effectiveThreads(settings.threads),
                ) { p -> progress.value = p }
                when (outcome) {
                    is SummaryOutcome.Success -> {
                        val summary = Summary(
                            id = UUID.randomUUID().toString(),
                            style = chosenStyle.name,
                            text = outcome.text,
                            engine = engine.displayName,
                            createdAt = System.currentTimeMillis(),
                            customInstruction = current.customInstruction.takeIf { chosenStyle == SummaryStyle.CUSTOM },
                            tokensPerSecond = outcome.tokensPerSecond,
                        )
                        container.notes.update(noteId) { it.copy(summaries = listOf(summary) + it.summaries) }
                    }
                    SummaryOutcome.Cancelled -> message.value = "Samenvatten gestopt."
                    is SummaryOutcome.Failed -> message.value = outcome.message
                }
            } finally {
                progress.value = null
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun markReported(id: String) = viewModelScope.launch {
        container.notes.update(noteId) { n -> n.copy(summaries = n.summaries.map { if (it.id == id) it.copy(reported = true) else it }) }
    }

    fun deleteSummary(id: String) = viewModelScope.launch {
        container.notes.update(noteId) { n -> n.copy(summaries = n.summaries.filterNot { it.id == id }) }
    }

    fun rename(title: String) = viewModelScope.launch {
        if (title.isNotBlank()) container.notes.update(noteId) { it.copy(title = title.trim()) }
    }

    /** Gives speaker [index] a name, in the transcript and in this note's summaries. */
    fun renameSpeaker(index: Int, name: String) = viewModelScope.launch {
        container.notes.update(noteId) { n ->
            val old = n.speakers.getOrNull(index) ?: return@update n
            if (SpeakerText.nameError(name, n.speakers, index) != null) return@update n
            n.copy(
                speakers = n.speakers.toMutableList().also { it[index] = name.trim() },
                transcript = SpeakerText.renameInTranscript(n.transcript, old, name.trim()),
                summaries = n.summaries.map { s -> s.copy(text = SpeakerText.renameMentions(s.text, old, name.trim())) },
            )
        }
    }

    fun updateTranscript(text: String) = viewModelScope.launch {
        container.notes.update(noteId) { it.copy(transcript = text.trim()) }
    }

    fun deleteNote(onDone: () -> Unit) = viewModelScope.launch {
        job?.cancel()
        container.notes.delete(noteId)
        onDone()
    }
}
