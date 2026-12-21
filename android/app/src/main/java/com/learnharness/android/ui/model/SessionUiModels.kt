package com.learnharness.android.ui.model

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Session-list state, mirroring the desktop sidebar's row projection
 * (`components/sidebar.tsx`: `ChatListItem`, `SessionRow`, `sessionMeta`,
 * `timeAgo`) over the PR-2 contracts (`learnharness.contracts.ChatSummary` /
 * `ChatListItem`).
 *
 * Plain data only: no ViewModel, no Compose types. The screen renders a
 * snapshot and reports intent through callbacks; the integration owns the
 * store, the event bus and the refreshing.
 */

/** `ChatKind` in the contracts; an absent record kind reads as teach. */
enum class SessionKind(val wire: String) {
    TEACH("teach"),
    PRACTICE("practice");

    companion object {
        fun fromWire(value: String?): SessionKind = values().firstOrNull { it.wire == value } ?: TEACH
    }
}

/** `Phase3` in the contracts: probe -> plan -> teach, derived from history. */
enum class SessionPhase(val label: String) {
    PROBE("Probing"),
    PLAN("Planning"),
    TEACH("Teaching"),
}

/** The sidebar's three-way kind filter, persisted client-side on desktop. */
enum class SessionKindFilter(val label: String) {
    TEACHING("Teaching"),
    PRACTICE("Practice"),
    ALL("All");

    fun accepts(kind: SessionKind): Boolean = when (this) {
        TEACHING -> kind == SessionKind.TEACH
        PRACTICE -> kind == SessionKind.PRACTICE
        ALL -> true
    }
}

/**
 * One session row: the fields `SessionRow` reads off a `ChatListItem` plus
 * the summary fields `sessionMeta` uses. Adapters fill it from
 * `ChatListItem.summary` and the two live flags.
 */
data class SessionListItem(
    val id: String,
    val title: String,
    /** ISO-8601, as stored in `ChatSummary.updatedAt`. */
    val updatedAt: String,
    val kind: SessionKind = SessionKind.TEACH,
    val phase: SessionPhase = SessionPhase.PROBE,
    val messageCount: Int = 0,
    /** An unanswered quiz/ask question is waiting for the learner. */
    val pendingQuestion: Boolean = false,
    /** A practice problem is posed but not concluded. */
    val pendingProblem: Boolean = false,
    /** A conversation turn is in flight (detached jobs do not count). */
    val busy: Boolean = false,
    /** Background compaction holds the chat's model gate. */
    val compacting: Boolean = false,
)

/**
 * Everything the session list screen draws. [sessions] is null while the
 * first read is in flight, matching the sidebar's `chats === null`.
 */
data class SessionListState(
    val sessions: List<SessionListItem>? = null,
    val activeSessionId: String? = null,
    val query: String = "",
    val kindFilter: SessionKindFilter = SessionKindFilter.ALL,
    /** A failed list read; the screen shows it quietly under the filter. */
    val error: String? = null,
) {
    /** The visible rows: the kind filter first, then the title query. */
    fun visibleSessions(): List<SessionListItem> {
        val rows = sessions ?: return emptyList()
        val needle = query.trim()
        return rows.filter { item ->
            kindFilter.accepts(item.kind) &&
                (needle.isEmpty() || item.title.contains(needle, ignoreCase = true))
        }
    }
}

/**
 * The row's second line (`sessionMeta` in components/sidebar.tsx):
 * compaction, then a waiting question, then a waiting practice problem,
 * then a running turn, otherwise how long ago.
 */
fun sessionMeta(item: SessionListItem, nowMillis: Long): String = when {
    item.compacting -> "Compacting context · ${timeAgo(item.updatedAt, nowMillis)}"
    item.pendingQuestion -> "Waiting for input · ${timeAgo(item.updatedAt, nowMillis)}"
    item.kind == SessionKind.PRACTICE && item.pendingProblem ->
        "Problem waiting · ${timeAgo(item.updatedAt, nowMillis)}"
    item.busy -> "Working…"
    else -> timeAgo(item.updatedAt, nowMillis)
}

/**
 * Compact "how long ago", ported from `timeAgo`: "just now", "5m ago",
 * "3h ago", "2d ago", then an ISO date (YYYY-MM-DD) after a week.
 * Pure, so the integration and tests can pin the clock.
 */
fun timeAgo(iso: String, nowMillis: Long): String {
    val instant = parseIsoInstant(iso) ?: return iso.take(10)
    val ms = nowMillis - instant.toEpochMilli()
    if (ms < 60_000) return "just now"
    val min = ms / 60_000
    if (min < 60) return "${min}m ago"
    val hours = min / 60
    if (hours < 24) return "${hours}h ago"
    val days = hours / 24
    if (days < 7) return "${days}d ago"
    val date = instant.atZone(ZoneId.systemDefault()).toLocalDate()
    return String.format(Locale.US, "%04d-%02d-%02d", date.year, date.monthValue, date.dayOfMonth)
}

private fun parseIsoInstant(iso: String): Instant? =
    runCatching { Instant.parse(iso) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
