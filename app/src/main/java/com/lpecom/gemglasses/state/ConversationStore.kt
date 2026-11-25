package com.lpecom.gemglasses.state

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A single line in the conversation transcript. */
@Serializable
data class TranscriptEntry(
    val speaker: Speaker,
    val text: String,
    val seq: Long,
) {
    @Serializable
    enum class Speaker { USER, ASSISTANT, SYSTEM }
}

/** A place surfaced by Maps grounding. Displaying these is a Maps ToS requirement. */
@Serializable
data class CitedPlace(
    val title: String,
    val uri: String,
)

/** A persisted local chat conversation thread. */
@Serializable
data class ChatThread(
    val id: String,
    val title: String,
    val createdAt: Long,
    val entries: List<TranscriptEntry> = emptyList(),
    val places: List<CitedPlace> = emptyList(),
)

/**
 * Persists separate on-device conversation threads (`chats.json`). Transcripts
 * never leave the device; users can create new chats, switch between saved
 * threads, or delete individual conversations at any time.
 */
@Singleton
class ConversationStore @Inject constructor(
    @ApplicationContext context: Context,
    private val json: Json,
) {
    private val storeFile = File(context.filesDir, "chats.json")

    private val _threads = MutableStateFlow<List<ChatThread>>(emptyList())
    val threads: StateFlow<List<ChatThread>> = _threads

    private val _activeThreadId = MutableStateFlow("")
    val activeThreadId: StateFlow<String> = _activeThreadId

    private val _entries = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val entries: StateFlow<List<TranscriptEntry>> = _entries

    private val _places = MutableStateFlow<List<CitedPlace>>(emptyList())
    val places: StateFlow<List<CitedPlace>> = _places

    private var seq = 0L

    init {
        loadFromDisk()
    }

    /** Creates a fresh conversation thread and makes it active. */
    @Synchronized
    fun startNewThread(): ChatThread {
        val thread = ChatThread(
            id = UUID.randomUUID().toString(),
            title = "Chat • ${timeLabel(System.currentTimeMillis())}",
            createdAt = System.currentTimeMillis(),
        )
        _threads.update { listOf(thread) + it }
        selectThread(thread.id)
        persist()
        return thread
    }

    /** Ensures the current active thread is empty; otherwise creates a new one. */
    @Synchronized
    fun prepareForSession() {
        val active = _threads.value.firstOrNull { it.id == _activeThreadId.value }
        if (active == null || active.entries.isNotEmpty()) {
            startNewThread()
        }
    }

    @Synchronized
    fun selectThread(id: String) {
        val target = _threads.value.firstOrNull { it.id == id } ?: return
        _activeThreadId.value = target.id
        _entries.value = target.entries
        _places.value = target.places
        seq = (target.entries.maxOfOrNull { it.seq } ?: -1L) + 1L
    }

    @Synchronized
    fun deleteThread(id: String) {
        _threads.update { list -> list.filterNot { it.id == id } }
        if (_threads.value.isEmpty()) {
            startNewThread()
            return
        }
        if (_activeThreadId.value == id) {
            selectThread(_threads.value.first().id)
        }
        persist()
    }

    @Synchronized
    fun deleteAllThreads() {
        _threads.value = emptyList()
        startNewThread()
    }

    /** Appends or coalesces a streaming transcript fragment into the active thread. */
    @Synchronized
    fun appendTranscript(text: String, speaker: TranscriptEntry.Speaker) {
        if (text.isEmpty()) return
        if (_activeThreadId.value.isEmpty()) startNewThread()

        val updatedEntries = _entries.value.let { current ->
            val last = current.lastOrNull()
            if (last != null && last.speaker == speaker) {
                current.dropLast(1) + last.copy(text = last.text + text)
            } else {
                current + TranscriptEntry(speaker, text, seq++)
            }
        }
        _entries.value = updatedEntries

        val smartTitle = updatedEntries.firstOrNull { it.speaker == TranscriptEntry.Speaker.USER }
            ?.text?.trim()?.take(40)?.takeIf { it.isNotEmpty() }

        _threads.update { list ->
            list.map { thread ->
                if (thread.id == _activeThreadId.value) {
                    thread.copy(
                        title = smartTitle ?: thread.title,
                        entries = updatedEntries,
                    )
                } else thread
            }
        }
        persist()
    }

    /** Records a system note (e.g. reconnecting, vision on). */
    fun note(text: String) = appendTranscript(text, TranscriptEntry.Speaker.SYSTEM)

    /** Adds grounded places, de-duplicated by URI. */
    @Synchronized
    fun addPlaces(places: List<CitedPlace>) {
        if (places.isEmpty()) return
        val known = _places.value.mapTo(HashSet()) { it.uri }
        val updated = _places.value + places.filter { it.uri !in known }
        _places.value = updated
        _threads.update { list ->
            list.map { if (it.id == _activeThreadId.value) it.copy(places = updated) else it }
        }
        persist()
    }

    fun clear() = prepareForSession()

    private fun loadFromDisk() {
        val loaded = runCatching {
            if (!storeFile.exists()) emptyList()
            else json.decodeFromString(ListSerializer(ChatThread.serializer()), storeFile.readText())
        }.getOrDefault(emptyList())

        if (loaded.isEmpty()) {
            startNewThread()
        } else {
            _threads.value = loaded
            selectThread(loaded.first().id)
        }
    }

    private fun persist() {
        runCatching {
            val nonEmptyOrFirst = _threads.value.filterIndexed { idx, t ->
                idx == 0 || t.entries.isNotEmpty()
            }
            storeFile.writeText(
                json.encodeToString(ListSerializer(ChatThread.serializer()), nonEmptyOrFirst),
            )
        }
    }

    private fun timeLabel(ms: Long): String =
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(ms))
}
