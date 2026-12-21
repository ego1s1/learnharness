package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionListItem
import dev.learnharness.core.ports.ChatRecord
import dev.learnharness.core.ports.ChatStore
import kotlinx.coroutines.CancellationException

/**
 * Rename and delete logic for one session row, ported from the desktop
 * sidebar's inline rename and its delete dialog (`components/sidebar.tsx`,
 * `components/delete-session-dialog.tsx`).
 *
 * What the desktop actually does, so the phone's rules are traceable:
 *
 * - Rename commits `next.trim()` and silently discards an empty commit
 *   (`commitRename` in `components/sidebar.tsx`); `PUT /api/chats/[id]`
 *   answers 400 for a blank title (`app/api/chats/[id]/route.ts:65-70`), and
 *   the store floors a blank to "Untitled session"
 *   (`src/store/chats.ts:337-344`).
 * - Rename has NO maximum length on desktop: neither the inline input nor the
 *   route caps it. The one title cap in the desktop code is
 *   `DEEPSEEK_MAX_TITLE_CHARS = 500`, the search-result display slice
 *   (`src/server/search.ts:217`); the phone adopts that same 500 as its field
 *   cap so a pasted title can never grow unbounded.
 * - Delete is a two-step flow: the row menu's "Delete…" opens the dialog,
 *   Cancel closes it, and a successful delete drops the row from the list
 *   (`onDeleted` filters by id in `components/sidebar.tsx`). A missing id is a
 *   404 (`src/store/chats.ts:346-350`).
 * - A rename patches only the title in the list snapshot, never the
 *   timestamp: `lh:chat-renamed` maps `{ ...c, title }`
 *   (`components/sidebar.tsx:514-523`), and `renameChat` deliberately does
 *   not bump `updatedAt` (`RoomChatStore.renameChat`).
 *
 * Everything here is plain data and suspend functions over the narrow
 * [SessionActionStore] seam - no Compose, no controller. `ChatStore`
 * satisfies the seam through [asSessionActionStore].
 */

/** The phone's title cap; see the file doc for why 500 (desktop has none). */
const val SESSION_TITLE_MAX_LENGTH: Int = 500

/** The id is gone from the store (desktop's 404). */
const val SESSION_NOT_FOUND_MESSAGE: String = "Session not found."

/** Fallbacks when the store throws without a usable message. */
const val RENAME_FAILED_MESSAGE: String = "Could not rename the session."
const val DELETE_FAILED_MESSAGE: String = "Could not delete the session."

// ─── rename validation ──────────────────────────────────────────────────────

/** A rename draft after the desktop's trim rules. */
sealed interface TitleCheck {
    /** [title] is trimmed and acceptable; hand it to the store. */
    data class Ok(val title: String) : TitleCheck

    /** The field's one-line explanation; nothing should be written. */
    data class Rejected(val message: String) : TitleCheck
}

/**
 * Trims [draft] and checks it the way the desktop does before a rename:
 * surrounding space is dropped, an empty result is refused (the desktop
 * discards the commit; the route would 400), and a title longer than
 * [SESSION_TITLE_MAX_LENGTH] is refused. The length counts UTF-16 units, the
 * same measure the desktop's `title.length` uses.
 */
fun checkSessionTitle(draft: String): TitleCheck {
    val title = draft.trim()
    return when {
        title.isEmpty() -> TitleCheck.Rejected("Enter a session name.")
        title.length > SESSION_TITLE_MAX_LENGTH ->
            TitleCheck.Rejected("Keep the name to $SESSION_TITLE_MAX_LENGTH characters.")
        else -> TitleCheck.Ok(title)
    }
}

// ─── delete confirmation ────────────────────────────────────────────────────

/**
 * The row's delete flow: [Idle] -> [Confirming] -> [Done]. Cancel from any
 * non-done state returns to [Idle]; [Done] is terminal for this opening and
 * carries the removed id so the list can drop the row.
 */
sealed interface DeleteConfirmation {
    data object Idle : DeleteConfirmation

    /** The card shows the destructive confirm for [session]. */
    data class Confirming(val session: SessionListItem) : DeleteConfirmation

    /** The confirm was submitted; [id] is the row the list should drop. */
    data class Done(val id: String) : DeleteConfirmation
}

/** Opens the confirm step for [session]. */
fun requestDelete(session: SessionListItem): DeleteConfirmation =
    DeleteConfirmation.Confirming(session)

/** Backs out of the confirm (or clears a finished one). */
fun DeleteConfirmation.cancelDelete(): DeleteConfirmation = DeleteConfirmation.Idle

/** Marks the submitted confirm done; only a [DeleteConfirmation.Confirming] advances. */
fun DeleteConfirmation.settleDelete(): DeleteConfirmation = when (this) {
    is DeleteConfirmation.Confirming -> DeleteConfirmation.Done(session.id)
    else -> this
}

// ─── store seam and results ────────────────────────────────────────────────

/**
 * The two writes this slice needs. Production adapts the Room-backed
 * `ChatStore` with [asSessionActionStore]; tests script a tiny fake.
 */
interface SessionActionStore {
    suspend fun renameChat(id: String, title: String): ChatRecord
    suspend fun deleteChat(id: String): Boolean
}

/** Adapts the full chat port to the narrow seam. */
fun ChatStore.asSessionActionStore(): SessionActionStore = object : SessionActionStore {
    override suspend fun renameChat(id: String, title: String): ChatRecord =
        this@asSessionActionStore.renameChat(id, title)

    override suspend fun deleteChat(id: String): Boolean =
        this@asSessionActionStore.deleteChat(id)
}

/** Why an action was refused; the message is what the card shows. */
enum class Rejection { INVALID_TITLE, NOT_FOUND, STORE_FAILED }

/** One action's settled result, ready to patch the session list. */
sealed interface SessionActionResult {
    /** The store's record, already trimmed and floored by it. */
    data class Renamed(val record: ChatRecord) : SessionActionResult

    /** The row [id] is gone from the store. */
    data class Deleted(val id: String) : SessionActionResult

    /** Nothing changed; [message] is user-facing. */
    data class Rejected(val message: String, val reason: Rejection) : SessionActionResult
}

/**
 * Validates [draft] and renames [id] through [store]. Blank/oversized drafts
 * never reach the store; a missing id and a thrown failure both come back as
 * [SessionActionResult.Rejected] with a message the card can show.
 */
suspend fun renameSession(store: SessionActionStore, id: String, draft: String): SessionActionResult {
    val check = checkSessionTitle(draft)
    if (check is TitleCheck.Rejected) {
        return SessionActionResult.Rejected(check.message, Rejection.INVALID_TITLE)
    }
    val title = (check as TitleCheck.Ok).title
    return try {
        SessionActionResult.Renamed(store.renameChat(id, title))
    } catch (e: CancellationException) {
        throw e
    } catch (_: NoSuchElementException) {
        SessionActionResult.Rejected(SESSION_NOT_FOUND_MESSAGE, Rejection.NOT_FOUND)
    } catch (e: Exception) {
        SessionActionResult.Rejected(
            e.message?.takeIf { it.isNotBlank() } ?: RENAME_FAILED_MESSAGE,
            Rejection.STORE_FAILED,
        )
    }
}

/**
 * Deletes [id] through [store]. `false` is the store's unknown-id answer
 * (desktop turns it into a 404), so it reads as [Rejection.NOT_FOUND]; a
 * thrown failure surfaces its message.
 */
suspend fun deleteSession(store: SessionActionStore, id: String): SessionActionResult = try {
    if (store.deleteChat(id)) {
        SessionActionResult.Deleted(id)
    } else {
        SessionActionResult.Rejected(SESSION_NOT_FOUND_MESSAGE, Rejection.NOT_FOUND)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    SessionActionResult.Rejected(
        e.message?.takeIf { it.isNotBlank() } ?: DELETE_FAILED_MESSAGE,
        Rejection.STORE_FAILED,
    )
}

/**
 * Applies a settled result to the visible rows: a rename replaces the title
 * (the desktop patches only `title`), a delete drops the id, and a rejection
 * leaves the list exactly as it was.
 */
fun SessionActionResult.applyTo(sessions: List<SessionListItem>): List<SessionListItem> = when (this) {
    is SessionActionResult.Renamed -> sessions.map { item ->
        if (item.id == record.id) item.copy(title = record.title) else item
    }
    is SessionActionResult.Deleted -> sessions.filterNot { it.id == id }
    is SessionActionResult.Rejected -> sessions
}
