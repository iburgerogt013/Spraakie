package nl.spraakie.ui.record

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.spraakie.AppContainer
import nl.spraakie.audio.AudioDecoder
import nl.spraakie.audio.AudioRecorder
import nl.spraakie.data.Note
import nl.spraakie.data.NoteSource
import nl.spraakie.data.Settings
import nl.spraakie.data.SettingsRepository
import nl.spraakie.engine.DiarizationResult
import nl.spraakie.engine.TranscriptionResult
import nl.spraakie.model.ModelCatalog
import nl.spraakie.speakers.SpeakerAlignment
import nl.spraakie.speakers.SpeakerText
import nl.spraakie.speakers.SpeakerTurn
import nl.spraakie.model.ModelSpec
import nl.spraakie.model.ModelState
import nl.spraakie.summary.TextTools
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

sealed interface RecordPhase {
    data object Idle : RecordPhase
    data object Recording : RecordPhase
    data class Decoding(val progress: Float) : RecordPhase
    data class Transcribing(val progress: Int, val preview: String) : RecordPhase
    data class Diarizing(val progress: Int) : RecordPhase
}

data class RecordUiState(
    val phase: RecordPhase = RecordPhase.Idle,
    val paused: Boolean = false,
    val elapsedMs: Long = 0,
    val levels: List<Float> = emptyList(),
    val speechModel: ModelSpec? = null,
    val speechModelReady: Boolean = false,
    /** The speaker recognition model is downloaded. */
    val speakerModelReady: Boolean = false,
    val settings: Settings = Settings(),
    val threads: Int = 4,
    val error: String? = null,
)

class RecordViewModel(private val container: AppContainer) : ViewModel() {
    private val recorder = AudioRecorder()
    private val workDir = File(container.appContext.cacheDir, "audio").apply { mkdirs() }

    private val phase = MutableStateFlow<RecordPhase>(RecordPhase.Idle)
    private val levels = MutableStateFlow<List<Float>>(emptyList())
    private val paused = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)

    private val _openNote = MutableStateFlow<String?>(null)
    /** Set when a note has been created; the screen navigates to it and calls [consumeOpenNote]. */
    val openNote: StateFlow<String?> = _openNote.asStateFlow()

    private var recordJob: Job? = null
    private var workJob: Job? = null
    private var currentFile: File? = null

    private data class Live(val phase: RecordPhase, val levels: List<Float>, val paused: Boolean, val error: String?, val elapsed: Long)

    private val live = combine(phase, levels, paused, error, recorder.elapsedMs) { p, l, pa, e, el -> Live(p, l, pa, e, el) }

    val state: StateFlow<RecordUiState> = combine(
        live,
        container.settings.settings,
        container.models.states,
    ) { l, settings, states ->
        val spec = container.models.spec(settings.speechModelId)
            ?: container.models.installed(nl.spraakie.model.ModelKind.SPEECH).firstOrNull()
        RecordUiState(
            phase = l.phase,
            paused = l.paused,
            elapsedMs = l.elapsed,
            levels = l.levels,
            speechModel = spec,
            speechModelReady = spec != null && states[spec.id] is ModelState.Installed,
            speakerModelReady = states[ModelCatalog.speakerModelId] is ModelState.Installed,
            settings = settings,
            threads = SettingsRepository.effectiveThreads(settings.threads),
            error = l.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecordUiState())

    fun startRecording() {
        if (phase.value != RecordPhase.Idle) return
        error.value = null
        levels.value = emptyList()
        paused.value = false
        recorder.paused = false
        val file = File(workDir, "opname-${System.currentTimeMillis()}.pcm")
        currentFile = file
        phase.value = RecordPhase.Recording
        recordJob = viewModelScope.launch {
            try {
                recorder.record(file)
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    error.value = e.message ?: "Opnemen mislukt."
                    phase.value = RecordPhase.Idle
                } else {
                    throw e
                }
            }
        }
        viewModelScope.launch {
            while (isActive && phase.value == RecordPhase.Recording) {
                val level = recorder.level.value
                levels.update { (it + level).takeLast(MAX_LEVELS) }
                delay(60)
            }
        }
    }

    fun togglePause() {
        val p = !paused.value
        paused.value = p
        recorder.paused = p
    }

    fun stopAndTranscribe() {
        val job = recordJob ?: return
        recordJob = null
        workJob = viewModelScope.launch {
            job.cancel()
            job.join()
            val file = currentFile ?: return@launch
            transcribe(file, NoteSource.RECORDING)
        }
    }

    /** Throws away the running recording or stops the running transcription. */
    fun cancel() {
        recordJob?.cancel()
        recordJob = null
        workJob?.cancel()
        workJob = null
        phase.value = RecordPhase.Idle
        currentFile?.delete()
        currentFile = null
    }

    fun importAudio(uri: Uri) {
        if (phase.value != RecordPhase.Idle) return
        error.value = null
        workJob = viewModelScope.launch {
            val file = File(workDir, "import-${System.currentTimeMillis()}.pcm")
            currentFile = file
            phase.value = RecordPhase.Decoding(0f)
            try {
                AudioDecoder.decodeToPcm16(container.appContext, uri, file) { p -> phase.value = RecordPhase.Decoding(p) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                file.delete()
                throw e
            } catch (e: Exception) {
                file.delete()
                error.value = "Dit audiobestand kon niet worden gelezen."
                phase.value = RecordPhase.Idle
                return@launch
            }
            transcribe(file, NoteSource.IMPORTED_AUDIO)
        }
    }

    fun setDiarize(on: Boolean) {
        viewModelScope.launch { container.settings.setDiarize(on) }
    }

    fun setSpeakerCount(n: Int) {
        viewModelScope.launch { container.settings.setSpeakerCount(n) }
    }

    fun dismissError() {
        error.value = null
    }

    fun consumeOpenNote() {
        _openNote.value = null
    }

    private suspend fun transcribe(pcm: File, source: NoteSource) {
        val settings = container.settings.settings.first()
        val spec = container.models.spec(settings.speechModelId)?.takeIf { container.models.isInstalled(it.id) }
            ?: container.models.installed(nl.spraakie.model.ModelKind.SPEECH).firstOrNull()
        val model = spec?.let { container.models.installedFile(it.id) }
        if (spec == null || model == null) {
            error.value = "Download eerst een spraakmodel."
            phase.value = RecordPhase.Idle
            pcm.delete()
            return
        }
        val durationMs = AudioRecorder.durationMs(pcm)
        if (durationMs < 500) {
            error.value = "De opname is te kort."
            phase.value = RecordPhase.Idle
            pcm.delete()
            return
        }

        val speakerSpec = container.models.spec(ModelCatalog.speakerModelId)
        val speakerModel = speakerSpec?.let { container.models.installedFile(it.id) }
        val diarize = settings.diarize && speakerModel != null

        phase.value = RecordPhase.Transcribing(0, "")
        val preview = StringBuilder()
        val result = try {
            container.whisper.transcribe(
                model = model,
                pcmFile = pcm,
                language = settings.language,
                threads = SettingsRepository.effectiveThreads(settings.threads),
                accurate = settings.accurateMode,
                wordTimestamps = diarize,
                onProgress = { p ->
                    phase.update { if (it is RecordPhase.Transcribing) it.copy(progress = p) else it }
                },
                onSegment = { segment ->
                    if (preview.isNotEmpty()) preview.append(' ')
                    preview.append(segment.text)
                    val text = preview.toString()
                    phase.update { if (it is RecordPhase.Transcribing) it.copy(preview = text) else it }
                },
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            pcm.delete()
            if (currentFile == pcm) currentFile = null
            throw e
        }

        // Who spoke when. Failure here is not fatal: the note is saved without speakers.
        var turns: List<SpeakerTurn>? = null
        var speakerWarning: String? = null
        if (diarize && result is TranscriptionResult.Success && result.text.isNotBlank()) {
            phase.value = RecordPhase.Diarizing(0)
            container.whisper.release() // frees the speech model's memory for the speaker models
            val outcome = try {
                container.diarizer.diarize(
                    pcm = pcm,
                    segmentationModel = container.models.partFile(speakerSpec!!.parts.single()),
                    embeddingModel = speakerModel!!,
                    numSpeakers = settings.speakerCount,
                    threads = SettingsRepository.effectiveThreads(settings.threads),
                    onProgress = { p -> phase.value = RecordPhase.Diarizing(p) },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcm.delete()
                if (currentFile == pcm) currentFile = null
                throw e
            }
            when (outcome) {
                is DiarizationResult.Success ->
                    if (outcome.spans.isNotEmpty()) turns = SpeakerAlignment.turns(result.segments, outcome.spans)
                is DiarizationResult.Failed -> speakerWarning = outcome.message + " De tekst is zonder sprekers bewaard."
            }
        }
        pcm.delete()
        if (currentFile == pcm) currentFile = null

        when (result) {
            is TranscriptionResult.Success -> {
                if (result.text.isBlank()) {
                    error.value = "Er is geen spraak herkend. Probeer het nog eens, dichter bij de microfoon."
                } else {
                    val now = System.currentTimeMillis()
                    val speakerCount = turns?.maxOfOrNull { it.speaker + 1 } ?: 0
                    val names = List(speakerCount) { SpeakerText.defaultName(it) }
                    val transcript = if (turns != null) SpeakerText.format(turns, names) else result.text
                    val title = TextTools.titleFrom(result.text).ifBlank {
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(now))
                    }
                    val note = Note(
                        id = UUID.randomUUID().toString(),
                        createdAt = now,
                        title = title,
                        transcript = transcript,
                        durationMs = durationMs,
                        language = settings.language,
                        speechModel = spec.name,
                        source = source,
                        speakers = names,
                    )
                    container.notes.upsert(note)
                    speakerWarning?.let { error.value = it }
                    _openNote.value = note.id
                }
            }
            TranscriptionResult.Cancelled -> Unit
            is TranscriptionResult.Failed -> error.value = result.message
        }
        phase.value = RecordPhase.Idle
    }

    override fun onCleared() {
        recordJob?.cancel()
        workJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val MAX_LEVELS = 120
    }
}
