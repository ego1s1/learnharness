package com.learnharness.android.ui.mapping

import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.SessionListItem
import com.learnharness.android.ui.model.SessionPhase
import learnharness.contracts.ChatListItem
import learnharness.contracts.Phase3

/**
 * `ChatListItem` -> `SessionListItem`: the PR-2 session-list contract (a saved
 * `ChatSummary` plus live turn/compaction state) projected onto the phone's
 * sidebar row (`SessionUiModels.kt`, mirroring `components/sidebar.tsx`).
 *
 * [busy] and [compacting] default to the item's own live flags. A caller that
 * holds fresher registry state (the server's `isTurnRunning` / compaction
 * registry) passes it explicitly; nothing is inferred from the saved record.
 */
fun ChatListItem.toSessionListItem(
    busy: Boolean = this.busy,
    compacting: Boolean = this.compacting,
): SessionListItem = SessionListItem(
    id = summary.id,
    title = summary.title,
    updatedAt = summary.updatedAt,
    kind = SessionKind.fromWire(summary.kind.wire),
    phase = summary.phase.toSessionPhase(),
    messageCount = summary.messageCount,
    pendingQuestion = summary.pendingQuestion,
    pendingProblem = summary.pendingProblem,
    busy = busy,
    compacting = compacting,
)

/** The contracts' [Phase3] and the row's [SessionPhase] name the same three
 *  phases (probe -> plan -> teach); map exhaustively so a new phase is a
 *  compile error here rather than a silent fallback. */
private fun Phase3.toSessionPhase(): SessionPhase = when (this) {
    Phase3.PROBE -> SessionPhase.PROBE
    Phase3.PLAN -> SessionPhase.PLAN
    Phase3.TEACH -> SessionPhase.TEACH
}
