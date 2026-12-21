package dev.learnharness.android.session

import dev.learnharness.core.ports.SettingsStore
import dev.learnharness.core.ports.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/**
 * Session-folder state for the Android session list: the holder around the
 * pure [FolderState] and [FolderStateJson] codec.
 *
 * The whole settings document is read and written as exact text through two
 * seams, so the holder never touches Room and tests script both sides:
 * [readDocument] returns the stored document (null when nothing is stored) and
 * [saveDocument] receives the whole next document. Every save merges into the
 * last document read or written, so unrelated settings keys survive.
 *
 * Writes are serialized with a mutex, like [ModelPickerState]: a slow save can
 * never resurrect an older collapse set after a newer toggle.
 *
 * Folder creation, renames and session assignments are mutations of the same
 * kind: validate against the current state, then go through the one [persist]
 * path, so the document on disk always holds the latest complete state.
 *
 * The holder is confined to the dispatcher of the scope it is given: the UI
 * main thread in production, one dispatcher thread in tests.
 */
class FolderListState(
    private val readDocument: suspend () -> String?,
    private val saveDocument: suspend (String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /** New folder ids; injectable so tests can pin the document. */
    private val newFolderId: () -> String = { "folder_${UUID.randomUUID()}" },
) {
    private val _state = MutableStateFlow(FolderState())
    val state: StateFlow<FolderState> = _state.asStateFlow()

    /** The last document read or written; every save merges into it. */
    private var document: JsonObject? = null

    private var loadJob: Job? = null
    private val saveMutex = Mutex()

    /**
     * Reads the settings document into [state]. A missing document, text that
     * is not a JSON object, and a failed read all mean the empty folder state.
     * A newer read cancels a pending one.
     */
    fun load() {
        loadJob?.cancel()
        loadJob = scope.launch {
            val raw = try {
                readDocument()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val parsed = raw?.let(::parseDocument)
            document = parsed
            _state.value = parsed?.let(FolderStateJson::decode) ?: FolderState()
        }
    }

    /**
     * Collapses or expands [folderId] immediately and writes the result in the
     * background. A failed write keeps the toggle on screen; the next save
     * writes the latest state again.
     */
    fun toggleCollapsed(folderId: String) {
        _state.update { it.toggleCollapsed(folderId) }
        persist()
    }

    /**
     * Creates a folder named [name] and persists it like a toggle. The name is
     * trimmed; a blank name, or one an existing folder already has (compared
     * case-insensitively), is refused. Returns whether the folder was created.
     */
    fun createFolder(name: String): Boolean {
        val trimmed = validFolderName(name) ?: return false
        val folder = SessionFolder(id = newFolderId(), name = trimmed)
        _state.update { it.addFolder(folder) }
        persist()
        return true
    }

    /**
     * Renames [folderId] to [name], with the trimming and refusal rules of
     * [createFolder] (a folder never collides with its own name). Returns
     * whether the folder now has that name: an unknown id is refused, and
     * renaming to the current name succeeds without a write.
     */
    fun renameFolder(folderId: String, name: String): Boolean {
        val current = _state.value.folder(folderId) ?: return false
        val trimmed = validFolderName(name, exceptId = folderId) ?: return false
        if (current.name == trimmed) return true
        _state.update { it.renameFolder(folderId, trimmed) }
        persist()
        return true
    }

    /**
     * Files [sessionId] into [folderId], or back as unfiled for null, and
     * persists it. Returns whether the session is now filed that way: a blank
     * session id, or a folder id that does not exist, is refused, and an
     * unchanged assignment succeeds without a write.
     */
    fun assignSession(sessionId: String, folderId: String?): Boolean {
        if (sessionId.isBlank()) return false
        if (folderId != null && _state.value.folder(folderId) == null) return false
        if (_state.value.assignments[sessionId] == folderId) return true
        _state.update { it.assign(sessionId, folderId) }
        persist()
        return true
    }

    /** The trimmed name, or null when it is blank or another folder's. */
    private fun validFolderName(name: String, exceptId: String? = null): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val taken = _state.value.folders.any { it.id != exceptId && it.name.equals(trimmed, ignoreCase = true) }
        return if (taken) null else trimmed
    }

    private fun persist() {
        scope.launch {
            saveMutex.withLock {
                val next = FolderStateJson.encode(_state.value, document ?: JsonObject(emptyMap()))
                try {
                    saveDocument(next.toString())
                    document = next
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep the visible toggle; the next save rewrites the latest state.
                }
            }
        }
    }
}

/** The settings document as an object; null when the text is not a JSON object. */
private fun parseDocument(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

/** [FolderListState] over the app's settings port. */
fun SettingsStore.folderListState(scope: CoroutineScope): FolderListState = FolderListState(
    readDocument = { readSettings()?.text },
    saveDocument = { writeSettings(UserSettings(it)) },
    scope = scope,
)
