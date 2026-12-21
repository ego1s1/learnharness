package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionListItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Client-side session folders: the Android counterpart of the desktop
 * sidebar's folder tree (`src/core/session-folders.ts`,
 * `components/sidebar-folders.tsx`). `ChatSummary` carries no folder field, so
 * the folders, the session-to-folder assignments and the per-folder collapsed
 * state all live beside the session list, as one pure value.
 *
 * Plain data only: no Compose types, no storage. [FolderStateJson] puts the
 * state into the whole settings document, and [groupSessionsByFolder] projects
 * it over the visible session rows.
 */

/** One user-named folder. [id] is stable across renames. */
data class SessionFolder(val id: String, val name: String)

/**
 * Everything the session list needs to draw folders.
 *
 * [assignments] maps a session id to a folder id. An entry whose folder no
 * longer exists (or never did) resolves as unfiled; a session with no entry is
 * unfiled too. [collapsed] holds the folder ids whose rows are hidden.
 */
data class FolderState(
    val folders: List<SessionFolder> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
    val collapsed: Set<String> = emptySet(),
) {
    /** True when there is nothing worth storing in the settings document. */
    val isEmpty: Boolean
        get() = folders.isEmpty() && assignments.isEmpty() && collapsed.isEmpty()

    fun folder(folderId: String): SessionFolder? = folders.firstOrNull { it.id == folderId }

    /** The folder a session is filed in, or null when unfiled (no assignment,
     *  or an assignment to a folder that does not exist). */
    fun folderOf(sessionId: String): SessionFolder? = assignments[sessionId]?.let(::folder)

    fun isCollapsed(folderId: String): Boolean = folderId in collapsed

    /** Files [sessionId] into [folderId]; null files it back as unfiled.
     *  The id is stored as given: a stale folder id still reads as unfiled. */
    fun assign(sessionId: String, folderId: String?): FolderState = copy(
        assignments = if (folderId == null) assignments - sessionId else assignments + (sessionId to folderId),
    )

    /** Adds a folder; an id already present is kept as it is. */
    fun addFolder(folder: SessionFolder): FolderState =
        if (this.folder(folder.id) != null) this else copy(folders = folders + folder)

    fun renameFolder(folderId: String, name: String): FolderState =
        copy(folders = folders.map { if (it.id == folderId) it.copy(name = name) else it })

    /** Removes a folder; its sessions become unfiled and its collapse flag goes. */
    fun removeFolder(folderId: String): FolderState = copy(
        folders = folders.filterNot { it.id == folderId },
        assignments = assignments.filterValues { it != folderId },
        collapsed = collapsed - folderId,
    )

    fun setCollapsed(folderId: String, collapsed: Boolean): FolderState = copy(
        collapsed = if (collapsed) this.collapsed + folderId else this.collapsed - folderId,
    )

    fun toggleCollapsed(folderId: String): FolderState = setCollapsed(folderId, !isCollapsed(folderId))
}

/** One block of the session list, in drawing order. */
sealed interface SessionSection {
    /** A folder header and the rows it shows (empty while collapsed). */
    data class Folder(
        val folder: SessionFolder,
        val sessions: List<SessionListItem>,
        val collapsed: Boolean,
    ) : SessionSection

    /** Sessions with no (resolvable) folder; always the last section. */
    data class Unfiled(val sessions: List<SessionListItem>) : SessionSection
}

/**
 * Groups the visible session rows by folder:
 *
 * - folder sections follow [FolderState.folders] order, then the unfiled
 *   section last;
 * - rows keep the order [sessions] arrives in (the list's recency order)
 *   inside every section;
 * - a collapsed folder keeps its header but shows no rows;
 * - folders with no visible session are omitted, and so is an empty unfiled
 *   section;
 * - an assignment to an unknown folder falls back to unfiled.
 */
fun groupSessionsByFolder(
    sessions: List<SessionListItem>,
    state: FolderState,
): List<SessionSection> {
    val known = state.folders.mapTo(HashSet()) { it.id }
    val byFolder = LinkedHashMap<String, MutableList<SessionListItem>>()
    val unfiled = mutableListOf<SessionListItem>()
    for (session in sessions) {
        val folderId = state.assignments[session.id]?.takeIf { it in known }
        if (folderId == null) unfiled += session else byFolder.getOrPut(folderId) { mutableListOf() } += session
    }
    val sections = mutableListOf<SessionSection>()
    val seen = HashSet<String>()
    for (folder in state.folders) {
        if (!seen.add(folder.id)) continue // a duplicated id draws once
        val rows = byFolder[folder.id] ?: continue
        val collapsed = state.isCollapsed(folder.id)
        sections += SessionSection.Folder(folder, if (collapsed) emptyList() else rows, collapsed)
    }
    if (unfiled.isNotEmpty()) sections += SessionSection.Unfiled(unfiled)
    return sections
}

/**
 * The folder state inside the whole settings document (`UserSettings` is one
 * delta-shaped JSON object; `RoomSettingsStore` keeps it verbatim).
 *
 * Shape under [KEY]:
 * ```
 * "sessionFolders": {
 *   "folders":     [{"id": "f1", "name": "Algorithms"}],
 *   "assignments": {"chat_1": "f1"},
 *   "collapsed":   ["f1"]
 * }
 * ```
 *
 * [encode] replaces only those three fields: every other top-level key, and
 * unknown fields inside the `sessionFolders` object, survive verbatim, so a
 * document written by a newer app round-trips through an older one.
 * [decode] is lenient: malformed entries are skipped rather than failing the
 * whole settings read.
 */
object FolderStateJson {
    /** Top-level key in the settings document. */
    const val KEY: String = "sessionFolders"

    private const val FOLDERS = "folders"
    private const val ASSIGNMENTS = "assignments"
    private const val COLLAPSED = "collapsed"
    private const val ID = "id"
    private const val NAME = "name"

    /** The folder state in [document]; empty when absent or malformed. */
    fun decode(document: JsonObject): FolderState {
        val root = document[KEY] as? JsonObject ?: return FolderState()
        val folders = (root[FOLDERS] as? JsonArray).orEmpty().mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val id = entry.string(ID)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // A nameless entry still shows: the id is the only label it has.
            SessionFolder(id = id, name = entry.string(NAME) ?: id)
        }.distinctBy { it.id }
        val assignments = (root[ASSIGNMENTS] as? JsonObject).orEmpty().mapNotNull { (sessionId, value) ->
            val folderId = (value as? JsonPrimitive)?.stringOrNull()?.takeIf { it.isNotBlank() }
            if (sessionId.isBlank() || folderId == null) null else sessionId to folderId
        }.toMap()
        val collapsed = (root[COLLAPSED] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.stringOrNull()?.takeIf { id -> id.isNotBlank() } }
            .toSet()
        return FolderState(folders = folders, assignments = assignments, collapsed = collapsed)
    }

    /**
     * [document] with [state] written under [KEY]. An empty state leaves a
     * document that never had the key untouched (the settings record is
     * delta-shaped: absent means default).
     */
    fun encode(state: FolderState, document: JsonObject = JsonObject(emptyMap())): JsonObject {
        val existing = document[KEY] as? JsonObject
        if (state.isEmpty && existing == null) return document
        val merged = JsonObject(
            (existing ?: JsonObject(emptyMap())) + mapOf(
                FOLDERS to buildJsonArray {
                    state.folders.forEach { folder ->
                        add(buildJsonObject {
                            put(ID, folder.id)
                            put(NAME, folder.name)
                        })
                    }
                },
                ASSIGNMENTS to buildJsonObject {
                    state.assignments.forEach { (sessionId, folderId) -> put(sessionId, folderId) }
                },
                COLLAPSED to buildJsonArray { state.collapsed.forEach { add(JsonPrimitive(it)) } },
            ),
        )
        return JsonObject(document + (KEY to merged))
    }
}

/** A string member of a JSON object, or null when absent or not a string. */
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.stringOrNull()

/** The content of a JSON string primitive; numbers and booleans are not names. */
private fun JsonPrimitive.stringOrNull(): String? = if (isString) content else null
