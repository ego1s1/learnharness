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

    @Before
    fun setUp() {
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
    }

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

    /** Runs a queued task on the holder's dispatcher, after everything queued before it. */
    private suspend fun idle() {
        val marker = CompletableDeferred<Unit>()
        scope.launch { marker.complete(Unit) }
        withTimeout(5_000) { marker.await() }
    }
}
