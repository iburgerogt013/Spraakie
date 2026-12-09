package nl.spraakie

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.spraakie.data.NotesRepository
import nl.spraakie.data.SettingsRepository
import nl.spraakie.engine.LlamaEngine
import nl.spraakie.engine.SpeakerDiarizer
import nl.spraakie.engine.WhisperEngine
import nl.spraakie.model.ModelManager
import nl.spraakie.summary.Summarizer

/** Simple manual dependency container, created once per process. */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(appContext)
    val notes = NotesRepository(appContext)
    val models = ModelManager(appContext, scope)
    val whisper = WhisperEngine(appContext)
    val llama = LlamaEngine(appContext)
    val diarizer = SpeakerDiarizer(appContext)
    val summarizer = Summarizer(llama, models)
}
