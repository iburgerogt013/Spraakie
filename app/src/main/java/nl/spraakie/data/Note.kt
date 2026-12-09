package nl.spraakie.data

import kotlinx.serialization.Serializable

@Serializable
data class Note(
    val id: String,
    val createdAt: Long,
    val title: String,
    val transcript: String,
    val durationMs: Long = 0,
    val language: String? = null,
    val speechModel: String? = null,
    val source: NoteSource = NoteSource.RECORDING,
    val summaries: List<Summary> = emptyList(),
    /**
     * Speaker names in order of first appearance ("Spreker 1", … or names the user gave them).
     * When not empty, the transcript consists of paragraphs that start with "<name>: ".
     */
    val speakers: List<String> = emptyList(),
)

@Serializable
enum class NoteSource { RECORDING, IMPORTED_AUDIO }

@Serializable
data class Summary(
    val id: String,
    val style: String,
    val text: String,
    /** Model name, or "Basis" for the built-in method without an AI model. */
    val engine: String,
    val createdAt: Long,
    val customInstruction: String? = null,
    val tokensPerSecond: Double? = null,
    /** The user reported this AI text to the developer. */
    val reported: Boolean = false,
)
