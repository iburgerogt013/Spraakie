package nl.spraakie.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import nl.spraakie.model.ModelCatalog


data class Settings(
    val speechModelId: String = ModelCatalog.defaultSpeechModelId,
    val languageModelId: String = ModelCatalog.defaultLanguageModelId,
    /** Whisper language code, or "auto". */
    val language: String = "nl",
    /** Beam search: slower but more accurate transcription. */
    val accurateMode: Boolean = false,
    /** 0 = automatic. */
    val threads: Int = 0,
    /** "nl" = always Dutch, "same" = language of the recording. */
    val summaryLanguage: String = "nl",
    val lastStyle: String = "BULLETS",
    /** Recognise who is speaking (needs the speaker model). */
    val diarize: Boolean = false,
    /** Expected number of speakers; 0 = detect automatically. */
    val speakerCount: Int = 0,
    /** Desktop zoom in percent, on top of the automatic screen scaling (100 = normal). */
    val zoom: Int = 100,
    /** Use the GPU (graphics card) for speech recognition and summaries when there is a suitable one. */
    val gpu: Boolean = true,
    /** Neural Engine (Mac): whisper's encoder via Core ML when its download is installed. */
    val npu: Boolean = true,
)

class SettingsRepository(file: File) {
    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(produceFile = { file })

    private object Keys {
        val speechModel = stringPreferencesKey("speech_model")
        val languageModel = stringPreferencesKey("language_model")
        val language = stringPreferencesKey("language")
        val accurate = booleanPreferencesKey("accurate")
        val threads = intPreferencesKey("threads")
        val summaryLanguage = stringPreferencesKey("summary_language")
        val lastStyle = stringPreferencesKey("last_style")
        val diarize = booleanPreferencesKey("diarize")
        val speakerCount = intPreferencesKey("speaker_count")
        val zoom = intPreferencesKey("zoom")
        val gpu = booleanPreferencesKey("gpu")
        val npu = booleanPreferencesKey("npu")
    }

    val settings: Flow<Settings> = dataStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        return Settings(
            speechModelId = this[Keys.speechModel] ?: d.speechModelId,
            languageModelId = this[Keys.languageModel] ?: d.languageModelId,
            language = this[Keys.language] ?: d.language,
            accurateMode = this[Keys.accurate] ?: d.accurateMode,
            threads = this[Keys.threads] ?: d.threads,
            summaryLanguage = this[Keys.summaryLanguage] ?: d.summaryLanguage,
            lastStyle = this[Keys.lastStyle] ?: d.lastStyle,
            diarize = this[Keys.diarize] ?: d.diarize,
            speakerCount = this[Keys.speakerCount] ?: d.speakerCount,
            zoom = this[Keys.zoom] ?: d.zoom,
            gpu = this[Keys.gpu] ?: d.gpu,
            npu = this[Keys.npu] ?: d.npu,
        )
    }

    suspend fun setSpeechModel(id: String) = dataStore.edit { it[Keys.speechModel] = id }
    suspend fun setLanguageModel(id: String) = dataStore.edit { it[Keys.languageModel] = id }
    suspend fun setLanguage(code: String) = dataStore.edit { it[Keys.language] = code }
    suspend fun setAccurateMode(on: Boolean) = dataStore.edit { it[Keys.accurate] = on }
    suspend fun setThreads(n: Int) = dataStore.edit { it[Keys.threads] = n }
    suspend fun setSummaryLanguage(code: String) = dataStore.edit { it[Keys.summaryLanguage] = code }
    suspend fun setLastStyle(style: String) = dataStore.edit { it[Keys.lastStyle] = style }
    suspend fun setDiarize(on: Boolean) = dataStore.edit { it[Keys.diarize] = on }
    suspend fun setSpeakerCount(n: Int) = dataStore.edit { it[Keys.speakerCount] = n }
    suspend fun setGpu(on: Boolean) = dataStore.edit { it[Keys.gpu] = on }
    suspend fun setNpu(on: Boolean) = dataStore.edit { it[Keys.npu] = on }

    suspend fun setZoom(percent: Int) = dataStore.edit { it[Keys.zoom] = percent.coerceIn(MIN_ZOOM, MAX_ZOOM) }

    companion object {
        const val MIN_ZOOM = 50
        const val MAX_ZOOM = 300

        /** Zoom steps offered in the app (and used by Ctrl +/- on the desktop). */
        val zoomSteps = listOf(75, 90, 100, 110, 125, 150, 175, 200, 250)

        fun effectiveThreads(setting: Int): Int {
            if (setting > 0) return setting
            val cores = Runtime.getRuntime().availableProcessors()
            return (cores - 2).coerceIn(2, 6)
        }

        val languages = listOf(
            "nl" to "Nederlands",
            "auto" to "Automatisch herkennen",
            "en" to "Engels",
            "de" to "Duits",
            "fr" to "Frans",
            "es" to "Spaans",
            "it" to "Italiaans",
            "pt" to "Portugees",
            "pl" to "Pools",
            "tr" to "Turks",
            "ar" to "Arabisch",
        )

        fun languageName(code: String?): String = languages.firstOrNull { it.first == code }?.second ?: (code ?: "Onbekend")
    }
}
