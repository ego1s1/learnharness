package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionListItem
import dev.learnharness.core.ports.ChatRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The session row's rename/delete logic over the narrow [SessionActionStore]
 * seam - no Room, no Compose. The fake keeps records in a map so the unknown-id
 * paths are the real store's (`false` for delete, a throw for rename).
 */
class SessionActionsTest {

    // ─── rename ────────────────────────────────────────────────────────

    @Test
    fun renameTrimsAndPatchesOnlyTheTitle() = runBlocking {
        val store = FakeSessionActionStore(records = listOf(record("a", "Old name")))
        val row = session("a", "Old name")

        val result = renameSession(store, "a", "  New name  ")

        assertEquals(listOf("a" to "New name"), store.renames)
        assertTrue(result is SessionActionResult.Renamed)
        assertEquals("New name", (result as SessionActionResult.Renamed).record.title)
        // The desktop's lh:chat-renamed patches only { ...c, title }: the
        // timestamp (and every other row field) survives.
        val patched = result.applyTo(listOf(row))
        assertEquals(listOf(row.copy(title = "New name")), patched)
        assertEquals(row.updatedAt, patched.single().updatedAt)
    }

    @Test
    fun blankAndOversizedDraftsNeverReachTheStore() = runBlocking {
        val store = FakeSessionActionStore(records = listOf(record("a", "Old name")))

        val blank = renameSession(store, "a", "   ")
        val oversized = renameSession(store, "a", "a".repeat(SESSION_TITLE_MAX_LENGTH + 1))

        assertEquals(
            SessionActionResult.Rejected("Enter a session name.", Rejection.INVALID_TITLE),
            blank,
        )
        assertEquals(
            SessionActionResult.Rejected(
                "Keep the name to $SESSION_TITLE_MAX_LENGTH characters.",
                Rejection.INVALID_TITLE,
            ),
            oversized,
        )
        assertTrue(store.renames.isEmpty())

        // The boundary itself is accepted (500 characters is the cap).
        val atCap = renameSession(store, "a", "a".repeat(SESSION_TITLE_MAX_LENGTH))
        assertTrue(atCap is SessionActionResult.Renamed)
    }

    @Test
    fun renamingAnUnknownIdIsNotFound() = runBlocking {
        val store = FakeSessionActionStore()

        val result = renameSession(store, "ghost", "New name")

        assertEquals(
            SessionActionResult.Rejected(SESSION_NOT_FOUND_MESSAGE, Rejection.NOT_FOUND),
            result,
        )
    }

    @Test
    fun renameFailureSurfacesTheStoreMessage() = runBlocking {
        val store = FakeSessionActionStore(renameFailure = IllegalStateException("Disk full"))

        val result = renameSession(store, "a", "New name")

        assertEquals(
            SessionActionResult.Rejected("Disk full", Rejection.STORE_FAILED),
            result,
        )
    }

    // ─── delete ────────────────────────────────────────────────────────

    @Test
    fun deleteConfirmationWalksIdleConfirmingDone() {
        val row = session("a", "Session A")

        assertEquals(
            DeleteConfirmation.Confirming(row),
            requestDelete(row),
        )
        assertEquals(
            DeleteConfirmation.Done("a"),
            requestDelete(row).settleDelete(),
        )
        assertEquals(
            DeleteConfirmation.Idle,
            requestDelete(row).cancelDelete(),
        )
        // Settling or cancelling from idle changes nothing.
        assertEquals(DeleteConfirmation.Idle, DeleteConfirmation.Idle.settleDelete())
        assertEquals(DeleteConfirmation.Idle, DeleteConfirmation.Idle.cancelDelete())
    }

    @Test
    fun deleteDropsTheRowOnSuccess() = runBlocking {
        val store = FakeSessionActionStore(
            records = listOf(record("a", "Session A"), record("b", "Session B")),
        )
        val rows = listOf(session("a", "Session A"), session("b", "Session B"))

        val result = deleteSession(store, "a")

        assertEquals(SessionActionResult.Deleted("a"), result)
        assertEquals(listOf("a"), store.deletes)
        assertEquals(listOf(session("b", "Session B")), result.applyTo(rows))
    }

    @Test
    fun unknownIdDeleteIsNotFoundAndLeavesTheListAlone() = runBlocking {
        val store = FakeSessionActionStore()
        val rows = listOf(session("a", "Session A"))

        val result = deleteSession(store, "ghost")

        assertEquals(
            SessionActionResult.Rejected(SESSION_NOT_FOUND_MESSAGE, Rejection.NOT_FOUND),
            result,
        )
        assertEquals(rows, result.applyTo(rows))
    }

    @Test
    fun deleteFailureSurfacesTheStoreMessage() = runBlocking {
        val withMessage = FakeSessionActionStore(deleteFailure = IllegalStateException("Locked"))
        assertEquals(
            SessionActionResult.Rejected("Locked", Rejection.STORE_FAILED),
            deleteSession(withMessage, "a"),
        )

        // A failure with no message falls back to the card's own line.
        val silent = FakeSessionActionStore(deleteFailure = RuntimeException())
        assertEquals(
            SessionActionResult.Rejected(DELETE_FAILED_MESSAGE, Rejection.STORE_FAILED),
            deleteSession(silent, "a"),
        )
    }

    // ─── helpers ──────────────────────────────────────────────────────

    /** The two-method seam, in memory: the store's own unknown-id answers. */
    private class FakeSessionActionStore(
        records: List<ChatRecord> = emptyList(),
        private val renameFailure: Exception? = null,
        private val deleteFailure: Exception? = null,
    ) : SessionActionStore {
        private val records = records.associateBy { it.id }.toMutableMap()
        val renames = mutableListOf<Pair<String, String>>()
        val deletes = mutableListOf<String>()

        override suspend fun renameChat(id: String, title: String): ChatRecord {
            renames += id to title
            renameFailure?.let { throw it }
            val record = records[id] ?: throw NoSuchElementException("Chat not found: $id")
            return record.copy(title = title).also { records[id] = it }
        }

        override suspend fun deleteChat(id: String): Boolean {
            deletes += id
            deleteFailure?.let { throw it }
            return records.remove(id) != null
        }
    }

    private fun record(id: String, title: String): ChatRecord = ChatRecord(
        id = id,
        title = title,
        createdAt = UPDATED_AT,
        updatedAt = UPDATED_AT,
    )

    private fun session(id: String, title: String): SessionListItem = SessionListItem(
        id = id,
        title = title,
        updatedAt = UPDATED_AT,
    )

    private companion object {
        const val UPDATED_AT = "2023-11-13T00:00:00Z"
    }
}
