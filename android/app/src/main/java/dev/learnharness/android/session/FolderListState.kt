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
 * The holder is confined to the dispatcher of the scope it is given: the UI
 * main thread in production, one dispatcher thread in tests.
 */
class FolderListState(
    private val readDocument: suspend () -> String?,
    private val saveDocument: suspend (String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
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
