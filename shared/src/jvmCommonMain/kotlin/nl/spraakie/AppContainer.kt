package nl.spraakie

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.spraakie.data.NotesRepository
import nl.spraakie.data.SettingsRepository
import nl.spraakie.engine.LlamaEngine
import nl.spraakie.engine.SpeakerDiarizer
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.model.ModelManager
import nl.spraakie.platform.Platform
import nl.spraakie.summary.Summarizer

/** Simple manual dependency container, created once per process. */
class AppContainer(val platform: Platform) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(platform.settingsFile)
    val notes = NotesRepository(platform.dataDir)
    val models = ModelManager(platform.dataDir, scope)
    val whisper = WhisperEngine(platform)
    val llama = LlamaEngine(platform)
    val diarizer = SpeakerDiarizer(platform)
    val summarizer = Summarizer(llama, models)
}
