package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.TranscriptRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The practice loop's record-derived state for the phone practice dock, the
 * subset of the desktop practice fold this layer can answer:
 *
 * - `practiceTail` mirrors `activeProblemOf` (`src/core/native-messages.ts`):
 *   the NEWEST clean problem call with nothing concluding after it. A pose
 *   activates on its clean ack, a conclude frees on its clean ack; errored or
 *   dangling calls never happened. Only practice chats carry a problem.
 * - `formatNextProblemMessage` is the learner message the Next problem
 *   affordance sends, single-sourced from the desktop `NEXT_PROBLEM_TEXT`
 *   (`src/core/contracts/chat.ts`).
 * - `requestNextProblem` wires the pause gate to the controller
 *   (`SessionController.send` appends the message and streams the reply).
 *
 * Everything here is pure except the controller extension. The problem
 * payload stays opaque JSON on the row, exactly as on desktop.
 */

/** The practice pair's tool names (`PRACTICE_PROBLEM_TOOL` / `PRACTICE_CONCLUDE_TOOL`). */
const val PRACTICE_PROBLEM_TOOL: String = "problem"
const val PRACTICE_CONCLUDE_TOOL: String = "conclude"

/**
 * The learner's explicit move-on message, verbatim from the desktop
 * `NEXT_PROBLEM_TEXT`: the model reads it as the go-ahead to pose or wrap.
 */
const val NEXT_PROBLEM_TEXT: String =
    "[NEXT PROBLEM] — the learner's explicit go-ahead: pose the next problem now per the selection rules, or wrap the session in text if the arc is complete."

/**
 * One posed, not yet concluded problem. Deliberately answer-free, like the
 * desktop `ClientProblem`: the commitment (`modelSolution`) never reaches the
 * dock while the problem is active.
 */
data class PendingPracticeProblem(
    /**
     * The pose row's identity, the handle a thinking submission targets. The
     * live adapter keys rows by the originating call (the same convention
     * `pendingQuestionIn` reads); settled history keys them by the result id.
     */
    val problemId: String,
    /** The problem as the learner sees it (markdown + LaTeX). Empty when the
     *  row carries no readable pose arguments. */
    val statement: String = "",
    /** The demand mode from the pose arguments, when the row carries them. */
    val mode: String? = null,
    /** The proposition ids the problem exercises, when tagged. */
    val targets: List<String> = emptyList(),
)

/**
 * The newest concluded problem, the reveal the dock shows in the pause. Field
 * values come from whatever the rows kept: a live row's `input` carries the
 * call arguments, settled history keeps the result details there instead.
 */
data class ConcludedPracticeProblem(
    /** The concluded pose's id when the rows still join it, else the conclude
     *  row's id. */
    val problemId: String,
    val outcome: String? = null,
    val verdict: String? = null,
    /** The committed solution, joined from the newest clean pose before the
     *  conclude (`modelSolutionForConclude`). Shown only after conclusion. */
    val modelSolution: String? = null,
)

/**
 * The practice transcript at its tail. [pending] is the active problem (the
 * dock's subject), [concluded] the reveal of the problem that just ended, and
 * [posed] says a problem was ever posed cleanly.
 */
data class PracticeTail(
    val pending: PendingPracticeProblem? = null,
    val concluded: ConcludedPracticeProblem? = null,
    val posed: Boolean = false,
) {
    /** The between-problems pause: nothing active, but a problem exists to
     *  move on from (the desktop `nextReady` record half; the turn and
     *  question gates live in `nextProblemAllowed`). */
    val nextProblemReady: Boolean get() = pending == null && posed
}

/**
 * Folds [rows] into the practice tail. Non-practice chats return the empty
 * tail: practice tools in a teach transcript are just traces.
 *
 * The scan is the desktop's, newest-first: the first clean problem or conclude
 * result decides. A failed pose never activates, a failed conclusion keeps the
 * problem waiting, and a rejected newer pose leaves the prior problem waiting.
 *
 * Markers are display-only here. The `problem-dismissed` marker projects as
 * [com.learnharness.android.ui.model.MarkerKind.OTHER] today, so the fold does
 * not special-case it; the synthesized conclude pair that follows it is the
 * decisive clean conclude row.
 */
fun practiceTail(rows: List<TranscriptRow>, kind: SessionKind): PracticeTail {
    if (kind != SessionKind.PRACTICE) return PracticeTail()
    var posed = false
    var decided = false
    var pending: PendingPracticeProblem? = null
    var concluded: ConcludedPracticeProblem? = null
    for (index in rows.indices.reversed()) {
        val row = rows[index] as? TranscriptRow.ToolResult ?: continue
        if (!row.isCleanResult()) continue
        when (row.toolName) {
            PRACTICE_PROBLEM_TOOL -> {
                posed = true
                if (!decided) {
                    decided = true
                    pending = row.toPendingProblem()
                }
            }
            PRACTICE_CONCLUDE_TOOL -> if (!decided) {
                decided = true
                concluded = row.toConcludedProblem(rows, index)
            }
        }
    }
    return PracticeTail(pending = pending, concluded = concluded, posed = posed)
}

/** The pending problem of a practice transcript; null in the pause (or a
 *  teach chat). */
fun pendingPracticeProblem(rows: List<TranscriptRow>, kind: SessionKind): PendingPracticeProblem? =
    practiceTail(rows, kind).pending

/**
 * A result is clean when it exists and did not fail: the desktop
 * `cleanToolCallIds` (`!isError`). An unresolved call projects as a row with no
 * output (its arguments in `input`), so it never counts: "either it goes
 * through or it doesn't".
 */
private fun TranscriptRow.ToolResult.isCleanResult(): Boolean =
    error == null && !running && output != null

private fun TranscriptRow.ToolResult.toPendingProblem(): PendingPracticeProblem {
    val args = input.asJsonObject()
    return PendingPracticeProblem(
        problemId = id,
        // The question dock's fallback: an unreadable payload still has the
        // row's one-line subject to show.
        statement = args.string("statement")?.trim().orEmpty().ifEmpty { headline.trim() },
        mode = args.string("mode"),
        targets = args.stringList("target"),
    )
}

private fun TranscriptRow.ToolResult.toConcludedProblem(
    rows: List<TranscriptRow>,
    index: Int,
): ConcludedPracticeProblem {
    val args = input.asJsonObject()
    // The reveal belongs to the pose, not the conclude: join the newest clean
    // pose BEFORE this physical conclude row (`modelSolutionForConclude`).
    val pose = rows.subList(0, index).asReversed()
        .filterIsInstance<TranscriptRow.ToolResult>()
        .firstOrNull { it.toolName == PRACTICE_PROBLEM_TOOL && it.isCleanResult() }
    val poseArgs = pose?.input.asJsonObject()
    return ConcludedPracticeProblem(
        problemId = pose?.id ?: id,
        outcome = args.string("outcome")?.trim()?.takeIf { it.isNotEmpty() },
        verdict = args.string("verdict")?.trim()?.takeIf { it.isNotEmpty() },
        modelSolution = (poseArgs.string("modelSolution") ?: args.string("solutionReveal"))
            ?.trim()
            ?.takeIf { it.isNotEmpty() },
    )
}

/** The learner message the Next problem affordance sends (desktop
 *  `send({ type: "next" })` -> the `practice-next` marker content). */
fun formatNextProblemMessage(): String = NEXT_PROBLEM_TEXT

/**
 * The pause gate, the desktop `nextReady` fold minus the plugin dock:
 * practice only, no active problem (mid-problem input rides the dock), no
 * question waiting in the dock, no turn in flight, and at least one problem
 * ever posed (a fresh session's opening turn is owed, not the move-on).
 */
internal fun nextProblemAllowed(
    kind: SessionKind,
    tail: PracticeTail,
    questionPending: Boolean,
    streaming: Boolean,
): Boolean =
    kind == SessionKind.PRACTICE && tail.pending == null && tail.posed && !questionPending && !streaming

/**
 * Sends the next-problem signal for the open chat.
 *
 * No-ops when no chat is open, the chat is not a practice chat, a problem is
 * still pending (or none was ever posed), a question waits in the dock, or a
 * turn is running. The kind comes from the session list, the same read
 * `answerPendingQuestion` makes for its pending flag: the chat snapshot
 * carries no kind.
 */
fun SessionController.requestNextProblem() {
    val chatId = activeChatId.value ?: return
    val state = activeChat.value
    val kind = listState.value.sessions?.firstOrNull { it.id == chatId }?.kind ?: return
    val tail = practiceTail(state.rows, kind)
    val allowed = nextProblemAllowed(
        kind = kind,
        tail = tail,
        questionPending = pendingQuestionIn(state.rows) != null,
        streaming = state.composer.busy || state.streaming != null,
    )
    if (!allowed) return
    send(formatNextProblemMessage())
}

// ─── JSON helpers ──────────────────────────────────────────────────────────

/** Opaque arguments arrive as JSON from the adapter, but hand-built rows
 *  (tests, previews) may pass plain values; normalize both to one tree. */
private fun Any?.asJsonElement(): JsonElement? = when (this) {
    null -> null
    is JsonElement -> this
    is String -> runCatching { Json.parseToJsonElement(this) }.getOrElse { JsonPrimitive(this) }
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Map<*, *> -> JsonObject(
        entries.mapNotNull { (key, value) ->
            val name = key as? String ?: return@mapNotNull null
            val element = value.asJsonElement() ?: return@mapNotNull null
            name to element
        }.toMap(),
    )
    is List<*> -> JsonArray(mapNotNull { it.asJsonElement() })
    else -> runCatching { Json.parseToJsonElement(toString()) }.getOrNull()
}

private fun Any?.asJsonObject(): JsonObject? = asJsonElement() as? JsonObject

private fun JsonObject?.string(key: String): String? =
    ((this?.get(key)) as? JsonPrimitive)?.contentOrNull

private fun JsonObject?.stringList(key: String): List<String> {
    val array = this?.get(key) as? JsonArray ?: return emptyList()
    return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
}
