package nl.spraakie.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/** Stores notes as a JSON file in app-private storage on this device. */
class NotesRepository(context: Context) {
    private val file = File(context.filesDir, "notes.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false; encodeDefaults = true }
    private val mutex = Mutex()
    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    @Volatile
    private var loaded = false

    val isLoaded: Boolean get() = loaded

    suspend fun load() = mutex.withLock {
        if (loaded) return@withLock
        _notes.value = withContext(Dispatchers.IO) {
            if (file.exists()) {
                runCatching { json.decodeFromString<List<Note>>(file.readText()) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }.sortedByDescending { it.createdAt }
        loaded = true
    }

    fun note(id: String): Flow<Note?> = notes.map { list -> list.firstOrNull { it.id == id } }

    suspend fun upsert(note: Note) = edit { list ->
        val without = list.filterNot { it.id == note.id }
        (without + note).sortedByDescending { it.createdAt }
    }

    suspend fun update(id: String, transform: (Note) -> Note) = edit { list ->
        list.map { if (it.id == id) transform(it) else it }
    }

    suspend fun delete(id: String) = edit { list -> list.filterNot { it.id == id } }

    private suspend fun edit(transform: (List<Note>) -> List<Note>) {
        load()
        mutex.withLock {
            val updated = transform(_notes.value)
            _notes.value = updated
            withContext(Dispatchers.IO) {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(updated))
                if (!tmp.renameTo(file)) {
                    file.writeText(tmp.readText())
                    tmp.delete()
                }
            }
        }
    }
}
