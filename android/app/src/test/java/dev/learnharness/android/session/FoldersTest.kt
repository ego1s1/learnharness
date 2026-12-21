package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionListItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folder model, grouping projection and settings-document codec. */
class FoldersTest {

    private fun session(id: String, updatedAt: String = "2026-01-01T00:00:00Z") = SessionListItem(
        id = id,
        title = id,
        updatedAt = updatedAt,
    )

    private val algorithms = SessionFolder("f_algo", "Algorithms")
    private val systems = SessionFolder("f_sys", "Systems")

    // ─── model ──────────────────────────────────────────────────────────

    @Test
    fun assignmentResolvesToItsFolderAndNullUnfiles() {
        val state = FolderState(folders = listOf(algorithms, systems))
            .assign("chat_1", algorithms.id)

        assertEquals(algorithms, state.folderOf("chat_1"))

        val unfiled = state.assign("chat_1", null)
        assertNull(unfiled.folderOf("chat_1"))
        assertFalse("chat_1" in unfiled.assignments)
    }

    @Test
    fun removingAFolderUnfilesItsSessionsAndDropsItsCollapse() {
        val state = FolderState(folders = listOf(algorithms, systems))
            .assign("chat_1", algorithms.id)
            .assign("chat_2", systems.id)
            .setCollapsed(algorithms.id, true)
            .removeFolder(algorithms.id)

        assertEquals(listOf(systems), state.folders)
        assertNull(state.folderOf("chat_1"))
        assertEquals(systems, state.folderOf("chat_2"))
        assertFalse(state.isCollapsed(algorithms.id))
    }

    @Test
    fun collapseTogglesPerFolder() {
        val state = FolderState(folders = listOf(algorithms, systems))
            .toggleCollapsed(algorithms.id)

        assertTrue(state.isCollapsed(algorithms.id))
        assertFalse(state.isCollapsed(systems.id))
        assertFalse(state.toggleCollapsed(algorithms.id).isCollapsed(algorithms.id))
    }

    // ─── grouping ───────────────────────────────────────────────────────

    @Test
    fun sessionsGroupUnderTheirAssignedFolder() {
        val rows = listOf(session("chat_1"), session("chat_2"), session("chat_3"))
        val state = FolderState(folders = listOf(algorithms, systems))
            .assign("chat_1", algorithms.id)
            .assign("chat_3", systems.id)
            .assign("chat_2", algorithms.id)

        val sections = groupSessionsByFolder(rows, state)

        assertEquals(2, sections.size)
        val algo = sections[0] as SessionSection.Folder
        assertEquals(algorithms, algo.folder)
        assertEquals(listOf("chat_1", "chat_2"), algo.sessions.map { it.id })
        val sys = sections[1] as SessionSection.Folder
        assertEquals(listOf("chat_3"), sys.sessions.map { it.id })
    }

    @Test
    fun unassignedAndUnknownFolderAssignmentsFallToUnfiled() {
        val rows = listOf(session("chat_1"), session("chat_2"), session("chat_3"))
        val state = FolderState(folders = listOf(algorithms))
            .assign("chat_1", algorithms.id)
            .assign("chat_2", "f_gone") // stale assignment

        val sections = groupSessionsByFolder(rows, state)

        val unfiled = sections.last() as SessionSection.Unfiled
        assertEquals(listOf("chat_2", "chat_3"), unfiled.sessions.map { it.id })
    }

    @Test
    fun collapsedFolderKeepsItsHeaderAndHidesItsRows() {
        val rows = listOf(session("chat_1"), session("chat_2"))
        val state = FolderState(folders = listOf(algorithms))
            .assign("chat_1", algorithms.id)
            .setCollapsed(algorithms.id, true)

        val sections = groupSessionsByFolder(rows, state)

        val folder = sections[0] as SessionSection.Folder
        assertTrue(folder.collapsed)
        assertTrue(folder.sessions.isEmpty())
        // The uncollapsed state shows the same row again.
        val open = groupSessionsByFolder(rows, state.setCollapsed(algorithms.id, false))[0] as SessionSection.Folder
        assertEquals(listOf("chat_1"), open.sessions.map { it.id })
    }

    @Test
    fun folderOrderWinsUnfiledIsLastAndRecencyOrderHoldsInsideSections() {
        val rows = listOf(
            session("a", updatedAt = "2026-01-04T00:00:00Z"),
            session("u1", updatedAt = "2026-01-03T00:00:00Z"),
            session("b", updatedAt = "2026-01-02T00:00:00Z"),
            session("s1", updatedAt = "2026-01-01T00:00:00Z"),
        )
        val state = FolderState(folders = listOf(systems, algorithms, SessionFolder("f_empty", "Empty")))
            .assign("a", algorithms.id)
            .assign("b", algorithms.id)
            .assign("s1", systems.id)

        val sections = groupSessionsByFolder(rows, state)

        // Folder list order, empty folder omitted, unfiled last.
        assertEquals(listOf("f_sys", "f_algo"), sections.filterIsInstance<SessionSection.Folder>().map { it.folder.id })
        assertTrue(sections.last() is SessionSection.Unfiled)
        // Input (recency) order is preserved inside each section.
        assertEquals(listOf("a", "b"), (sections[1] as SessionSection.Folder).sessions.map { it.id })
        assertEquals(listOf("u1"), (sections.last() as SessionSection.Unfiled).sessions.map { it.id })
    }

    @Test
    fun emptyInputOrStateGivesNoSections() {
        assertEquals(emptyList<SessionSection>(), groupSessionsByFolder(emptyList(), FolderState()))
        assertTrue(groupSessionsByFolder(listOf(session("chat_1")), FolderState()).single() is SessionSection.Unfiled)
    }

    // ─── settings-document JSON ─────────────────────────────────────────

    @Test
    fun jsonRoundTripKeepsUnknownKeysTopLevelAndInsideTheFolderObject() {
        val document = Json.parseToJsonElement(
            """
            {
              "version": 1,
              "appearance": {"theme": "default"},
              "sessionFolders": {
                "folders": [{"id": "f_algo", "name": "Algorithms"}],
                "assignments": {"chat_1": "f_algo"},
                "collapsed": ["f_algo"],
                "fromTheFuture": {"sorted": true}
              },
              "futureKnob": [1, 2, 3]
            }
            """.trimIndent(),
        ).jsonObject

        val state = FolderStateJson.decode(document)
        assertEquals(listOf(algorithms), state.folders)
        assertEquals(mapOf("chat_1" to algorithms.id), state.assignments)
        assertEquals(setOf(algorithms.id), state.collapsed)

        val encoded = FolderStateJson.encode(state, document)

        assertEquals(document["futureKnob"], encoded["futureKnob"])
        assertEquals(document["appearance"], encoded["appearance"])
        assertEquals(document["version"], encoded["version"])
        val folders = encoded["sessionFolders"]!!.jsonObject
        assertEquals(document["sessionFolders"]!!.jsonObject["fromTheFuture"], folders["fromTheFuture"])
        // Decoding the re-encoded document gives the same state back.
        assertEquals(state, FolderStateJson.decode(encoded))
    }

    @Test
    fun encodeReplacesOnlyTheFolderFields() {
        val document = buildJsonObject { put("version", 1) }
        val state = FolderState(folders = listOf(systems)).assign("chat_9", systems.id)

        val encoded = FolderStateJson.encode(state, document)

        assertEquals("1", encoded["version"].toString())
        assertEquals(state, FolderStateJson.decode(encoded))
    }

    @Test
    fun emptyStateLeavesAnAbsentKeyAbsentButClearsAStoredOne() {
        val document = buildJsonObject { put("version", 1) }
        assertEquals(document, FolderStateJson.encode(FolderState(), document))

        val stored = FolderStateJson.encode(FolderState(folders = listOf(algorithms)), document)
        val cleared = FolderStateJson.encode(FolderState(), stored)
        val root = cleared["sessionFolders"]!!.jsonObject
        assertEquals(JsonArray(emptyList()), root["folders"])
        assertEquals(JsonObject(emptyMap()), root["assignments"])
        assertEquals(JsonArray(emptyList()), root["collapsed"])
    }

    @Test
    fun decodeSkipsMalformedEntriesAndAMissingKeyMeansEmpty() {
        val document = Json.parseToJsonElement(
            """
            {
              "sessionFolders": {
                "folders": [{"id": "f1"}, {"name": "no id"}, 7, {"id": "f1", "name": "duplicate"}, {"id": "f2", "name": "Two"}],
                "assignments": {"chat_1": "f2", "chat_2": 3, "": "f1"},
                "collapsed": ["f2", 4, ""]
              }
            }
            """.trimIndent(),
        ).jsonObject

        val state = FolderStateJson.decode(document)

        assertEquals(listOf(SessionFolder("f1", "f1"), SessionFolder("f2", "Two")), state.folders)
        assertEquals(mapOf("chat_1" to "f2"), state.assignments)
        assertEquals(setOf("f2"), state.collapsed)
        assertEquals(FolderState(), FolderStateJson.decode(JsonObject(emptyMap())))
    }
}
