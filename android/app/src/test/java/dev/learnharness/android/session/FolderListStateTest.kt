package dev.learnharness.android.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * FolderListState against scripted document seams - no Room, no real settings.
 * The scope is one dispatcher thread, the same confinement the production
 * holder gets from the main thread.
 */
class FolderListStateTest {
    private lateinit var dispatcher: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope

    private val algorithms = SessionFolder("f_algo", "Algorithms")

    /** The settings document as the seams see it, plus every write. */
    private class ScriptedStore(initial: String? = null) {
        var document: String? = initial
        val saves = mutableListOf<String>()
    }

    private var nextId = 0

    @Before
    fun setUp() {
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
        nextId = 0
    }

    /** A holder over [store] with pinned folder ids (folder_1, folder_2, ...). */
    private fun holder(store: ScriptedStore): FolderListState = FolderListState(
        readDocument = { store.document },
        saveDocument = { text ->
            store.document = text
            store.saves += text
        },
        scope = scope,
        newFolderId = { "folder_${++nextId}" },
    )

    @After
    fun tearDown() {
        scope.cancel()
        dispatcher.close()
    }

    @Test
    fun anAbsentDocumentLoadsAsEmptyState() = runBlocking {
        var reads = 0
        val holder = FolderListState(
            readDocument = { reads++; null },
            saveDocument = { error("nothing to save") },
            scope = scope,
        )

        holder.load()
        idle()

        assertEquals(1, reads)
        assertEquals(FolderState(), holder.state.value)
    }

    @Test
    fun togglePersistsThroughTheSaveSeamAndKeepsUnrelatedKeys() = runBlocking {
        val first = CompletableDeferred<String>()
        val second = CompletableDeferred<String>()
        var saves = 0
        val stored = """
            {
              "version": 1,
              "appearance": {"theme": "default"},
              "sessionFolders": {"folders": [{"id": "f_algo", "name": "Algorithms"}]}
            }
        """.trimIndent()
        val holder = FolderListState(
            readDocument = { stored },
            saveDocument = { text -> if (saves++ == 0) first.complete(text) else second.complete(text) },
            scope = scope,
        )

        holder.load()
        idle()
        holder.toggleCollapsed(algorithms.id)
        val collapsed = withTimeout(5_000) { first.await() }
        holder.toggleCollapsed(algorithms.id)
        val expanded = withTimeout(5_000) { second.await() }

        // The in-memory state toggled back open.
        assertFalse(holder.state.value.isCollapsed(algorithms.id))
        // The first write carried the collapse and every unrelated key.
        val collapsedDocument = Json.parseToJsonElement(collapsed).jsonObject
        assertEquals(JsonPrimitive(1), collapsedDocument["version"])
        assertEquals(
            Json.parseToJsonElement(stored).jsonObject["appearance"],
            collapsedDocument["appearance"],
        )
        assertTrue(FolderStateJson.decode(collapsedDocument).isCollapsed(algorithms.id))
        // The second write cleared the collapse flag again.
        assertFalse(
            FolderStateJson.decode(Json.parseToJsonElement(expanded).jsonObject)
                .isCollapsed(algorithms.id),
        )
    }

    @Test
    fun anUndecodableDocumentFallsBackToEmpty() = runBlocking {
        for (text in listOf("{ not json", "[]")) {
            val holder = FolderListState(
                readDocument = { text },
                saveDocument = { error("nothing to save") },
                scope = scope,
            )

            holder.load()
            idle()

            assertEquals("for $text", FolderState(), holder.state.value)
        }
    }

    @Test
    fun createFolderTrimsTheNameAndPersistsIt() = runBlocking {
        val store = ScriptedStore("""{"version": 1}""")
        val holder = holder(store)
        holder.load()
        idle()

        assertTrue(holder.createFolder("  Algorithms  "))
        idle()

        assertEquals(listOf(SessionFolder("folder_1", "Algorithms")), holder.state.value.folders)
        assertEquals(1, store.saves.size)
        // The save carried the folder and every unrelated key.
        val saved = Json.parseToJsonElement(store.saves.single()).jsonObject
        assertEquals(JsonPrimitive(1), saved["version"])
        assertEquals(holder.state.value, FolderStateJson.decode(saved))
    }

    @Test
    fun createFolderRefusesBlankNames() = runBlocking {
        val store = ScriptedStore()
        val holder = holder(store)

        assertFalse(holder.createFolder(""))
        assertFalse(holder.createFolder("   "))
        idle()

        assertTrue(holder.state.value.folders.isEmpty())
        assertTrue(store.saves.isEmpty())
    }

    @Test
    fun createFolderRefusesDuplicateNamesCaseInsensitively() = runBlocking {
        val store = ScriptedStore()
        val holder = holder(store)

        assertTrue(holder.createFolder("Algorithms"))
        assertFalse(holder.createFolder("algorithms"))
        assertFalse(holder.createFolder("  ALGORITHMS  "))
        idle()

        assertEquals(1, holder.state.value.folders.size)
        assertEquals(1, store.saves.size)
    }

    @Test
    fun renameFolderValidatesAndPersists() = runBlocking {
        val store = ScriptedStore()
        val holder = holder(store)
        holder.load()
        idle()
        holder.createFolder("Algorithms")
        idle()
        val id = holder.state.value.folders.single().id

        assertTrue(holder.renameFolder(id, "Data structures"))
        idle()
        assertEquals("Data structures", holder.state.value.folder(id)?.name)

        assertFalse(holder.renameFolder(id, "   "))
        assertFalse(holder.renameFolder("missing", "Anything"))
        holder.createFolder("Systems")
        idle()
        assertFalse(holder.renameFolder(id, "systems"))

        // Renaming to the name it already has is a success, not a write.
        val saves = store.saves.size
        assertTrue(holder.renameFolder(id, "Data structures"))
        idle()
        assertEquals(saves, store.saves.size)
        assertEquals(
            holder.state.value,
            FolderStateJson.decode(Json.parseToJsonElement(store.document!!).jsonObject),
        )
    }

    @Test
    fun assignSessionMovesBetweenFoldersAndBackToUnfiled() = runBlocking {
        val store = ScriptedStore()
        val holder = holder(store)
        holder.createFolder("Algorithms")
        holder.createFolder("Systems")
        idle()
        val (algorithmsFolder, systemsFolder) = holder.state.value.folders

        assertTrue(holder.assignSession("chat_1", algorithmsFolder.id))
        idle()
        assertEquals(algorithmsFolder.id, holder.state.value.assignments["chat_1"])

        assertTrue(holder.assignSession("chat_1", systemsFolder.id))
        idle()
        assertEquals(systemsFolder, holder.state.value.folderOf("chat_1"))

        assertTrue(holder.assignSession("chat_1", null))
        idle()
        assertFalse("chat_1" in holder.state.value.assignments)
        assertNull(holder.state.value.folderOf("chat_1"))

        assertFalse(holder.assignSession("chat_1", "missing"))
        assertFalse(holder.assignSession("  ", algorithmsFolder.id))
    }

    @Test
    fun folderEditsRoundTripThroughTheDocumentSeams() = runBlocking {
        val store = ScriptedStore("""{"appearance": {"theme": "default"}}""")
        val first = holder(store)
        first.load()
        idle()
        first.createFolder("Algorithms")
        idle()
        val id = first.state.value.folders.single().id
        first.assignSession("chat_1", id)
        idle()
        first.renameFolder(id, "Data structures")
        idle()
        first.toggleCollapsed(id)
        idle()

        // A fresh holder reads what the first one wrote.
        val second = holder(store)
        second.load()
        idle()

        assertEquals(first.state.value, second.state.value)
        assertEquals(
            Json.parseToJsonElement("""{"theme":"default"}"""),
            Json.parseToJsonElement(store.document!!).jsonObject["appearance"],
        )
    }

    /** Runs a queued task on the holder's dispatcher, after everything queued before it. */
    private suspend fun idle() {
        val marker = CompletableDeferred<Unit>()
        scope.launch { marker.complete(Unit) }
        withTimeout(5_000) { marker.await() }
    }
}
