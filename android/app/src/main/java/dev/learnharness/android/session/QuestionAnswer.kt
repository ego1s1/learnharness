package dev.learnharness.android.session

import com.learnharness.android.ui.model.TranscriptRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhMessage
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage

/**
 * Pending-question logic for the phone question dock, the subset of the
 * desktop's question seam this layer can answer:
 *
 * - `pendingQuestionOf` / `pendingQuestionIn` mirror the pending gate of
 *   `src/core/native-messages.ts` (`questionCallsOf` + `danglingQuestionOf`)
 *   over contract messages and over projected transcript rows.
 * - `formatAnswer` is the send seam: the dock's chosen options or free text
 *   become the one learner message `SessionController.send` appends.
 * - `answerPendingQuestion` wires the two to the controller.
 *
 * Everything here is pure except the controller extension; the question
 * payloads stay opaque JSON on the record, exactly as on desktop.
 */

/**
 * Tools that pose a question in the dock (`QUESTION_TOOLS` in
 * `src/core/pending.ts`): the teach tools and the probe-phase names that
 * canonicalize onto them. Old records keep the teach names.
 */
val QUESTION_TOOLS: Set<String> = setOf("quiz", "probe", "ask_user_question", "explain", "recall")

/** The dock's kind fold (`toolQuestionKind`): probe names fold onto their
 *  teach twins. */
enum class QuestionKind {
    QUIZ,
    ASK,
    EXPLAIN;

    companion object {
        fun of(tool: String): QuestionKind = when (tool) {
            "quiz", "probe" -> QUIZ
            "explain", "recall" -> EXPLAIN
            else -> ASK
        }
    }
}

/** One answer option, normalized like `normalizeOptions`: a trimmed label and
 *  its machine value (the label when the model gave none). */
data class QuestionOption(
    val label: String,
    val value: String,
    /** Ask only: the optional subtext under the label. Quiz options never
     *  carry one (the desktop drops them so they cannot telegraph the answer). */
    val description: String? = null,
)

/**
 * A question waiting for the learner: the tool call's identity plus the
 * display payload the dock needs. Deliberately answer-free, like the desktop
 * `ClientQuestion`; the correct answer, commitment and explanation never
 * leave the record.
 */
data class PendingQuestion(
    val toolCallId: String,
    val tool: String,
    val kind: QuestionKind,
    val question: String,
    val details: String? = null,
    val options: List<QuestionOption> = emptyList(),
    val multiSelect: Boolean = false,
    /** Quiz/explain role in the teaching cycle: "predict", "check", or null
     *  on probe calls and old records. */
    val questionType: String? = null,
) {
    /** The card label (`questionCardLabel`): the tool's own name for the
     *  probe-phase calls, the cycle role for teach quizzes. */
    val label: String
        get() = when {
            tool == "probe" -> "Probe"
            tool == "recall" -> "Recall"
            kind == QuestionKind.QUIZ -> if (questionType == "predict") "Prediction" else "Check"
            kind == QuestionKind.EXPLAIN -> "Explain"
            else -> "Question"
        }
}

// ─── derivation ─────────────────────────────────────────────────────────────

/**
 * The pending question of a saved transcript, mirroring the desktop
 * `questionCallsOf` scan: only the NEWEST assistant message is examined
 * (older dangling calls are never revived), its question-tool calls are read
 * forward, and a call with a later tool result of the same id is answered.
 * Failed, aborted, still-streaming and length-cut generations pose nothing;
 * a malformed sibling never hides a later answerable one.
 */
fun pendingQuestionOf(messages: List<LhMessage>): PendingQuestion? {
    val newest = messages.indexOfLast { it is LhAssistantMessage }
    if (newest < 0) return null
    val assistant = messages[newest] as LhAssistantMessage
    if (assistant.stopReason in UNANSWERABLE_STOP_REASONS) return null
    val answered = messages.subList(newest + 1, messages.size)
        .filterIsInstance<LhToolResultMessage>()
        .mapTo(mutableSetOf()) { it.toolCallId }
    for (block in assistant.content) {
        if (block !is LhToolCallBlock) continue
        if (block.name !in QUESTION_TOOLS) continue
        if (block.id in answered) continue
        if (block.argumentsError != null) continue
        questionOf(block)?.let { return it }
    }
    return null
}

/**
 * The pending question of a live transcript tail. A question call with no
 * answer yet is the newest question-tool [TranscriptRow.ToolResult] with no
 * output and no error; its [TranscriptRow.ToolResult.input] carries the
 * call's serialized arguments (the live adapter's convention; settled
 * history keeps the result details there instead). A resolved question row
 * closes the scan, so an older dangling trace is never revived.
 */
fun pendingQuestionIn(rows: List<TranscriptRow>): PendingQuestion? {
    for (row in rows.asReversed()) {
        if (row !is TranscriptRow.ToolResult || row.toolName !in QUESTION_TOOLS) continue
        if (row.error != null || row.output != null) return null
        val call = LhToolCallBlock(id = row.id, name = row.toolName, arguments = row.input.asJsonObject())
        questionOf(call)?.let { return it }
        // The payload is unreadable but the trace is unresolved: the headline
        // is all the dock can show, and free text can still answer it.
        val headline = row.headline.trim()
        if (headline.isNotEmpty()) {
            return PendingQuestion(
                toolCallId = row.id,
                tool = row.toolName,
                kind = QuestionKind.of(row.toolName),
                question = headline,
            )
        }
        return null
    }
    return null
}

/** Statuses the desktop treats as unanswerable: failed, streaming, malformed. */
private val UNANSWERABLE_STOP_REASONS = setOf("error", "aborted", "pending", "length")

/** Parse one question-tool call. Null when the model-authored payload cannot
 *  be shown (missing question, missing quiz options). */
private fun questionOf(call: LhToolCallBlock): PendingQuestion? {
    val args = call.arguments.asJsonObject() ?: return null
    val question = args.text("question")?.trim().orEmpty()
    if (question.isEmpty()) return null
    val kind = QuestionKind.of(call.name)
    val options = if (kind == QuestionKind.EXPLAIN) emptyList() else args.options(kind)
    if (kind == QuestionKind.QUIZ && options.isEmpty()) return null
    return PendingQuestion(
        toolCallId = call.id,
        tool = call.name,
        kind = kind,
        question = question,
        details = args.text("details")?.trim()?.takeIf { it.isNotEmpty() },
        options = options,
        multiSelect = args.flag("multiSelect") && options.isNotEmpty(),
        questionType = args.text("type")?.let(::normalizeQuestionType),
    )
}

private fun normalizeQuestionType(raw: String): String? = when (val value = raw.trim().trim('"')) {
    "predict", "check" -> value
    else -> null
}

// ─── formatting: the learner message send() receives ───────────────────────

/** One chosen option as learner text: its label, trimmed. */
fun formatOption(option: QuestionOption): String = option.label.trim()

/** Chosen options as one learner message, in display order; null when none. */
fun formatOptions(options: List<QuestionOption>): String? =
    options.map(::formatOption)
        .filter { it.isNotEmpty() }
        .joinToString(", ")
        .takeIf { it.isNotEmpty() }

/**
 * The learner message for the send seam: the chosen option labels when the
 * learner picked any, otherwise the trimmed free text. Null when the draft
 * carries nothing to send.
 */
fun formatAnswer(options: List<QuestionOption>, text: String): String? =
    formatOptions(options) ?: text.trim().takeIf { it.isNotEmpty() }

/**
 * The message the answer seam may send, or null when it must no-op: nothing
 * is pending, a turn already streams, or the draft is blank.
 */
internal fun answerMessage(text: String, pending: Boolean, streaming: Boolean): String? {
    if (!pending || streaming) return null
    return text.trim().takeIf { it.isNotEmpty() }
}

// ─── the controller seam ───────────────────────────────────────────────────

/**
 * Answers the pending question by sending [text] as the learner message
 * (`SessionController.send` appends it and streams the reply).
 *
 * No-ops when no chat is open, nothing is pending (the active session
 * summary's flag or a live question row), a turn is running, or the draft is
 * blank. Pending authority is the record-derived summary flag first: the row
 * projection is settled history and only carries a question while the live
 * layer projects one.
 */
fun SessionController.answerPendingQuestion(text: String) {
    val chatId = activeChatId.value ?: return
    val state = activeChat.value
    val pending = pendingQuestionIn(state.rows) != null ||
        listState.value.sessions?.firstOrNull { it.id == chatId }?.pendingQuestion == true
    val message = answerMessage(
        text = text,
        pending = pending,
        streaming = state.composer.busy || state.streaming != null,
    ) ?: return
    send(message)
}

// ─── JSON helpers ──────────────────────────────────────────────────────────

/** Opaque arguments arrive as JSON from the storage adapter, but hand-built
 *  records (tests, ports) may pass plain values; normalize both to one tree. */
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

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

/**
 * Options in display order. The GLM wobble guard (`parseOptionsIfString`) is
 * kept: the persisted call may carry options as a JSON-encoded string.
 * Duplicate values are dropped rather than thrown (the boundary rejected
 * those; a hand-built record must never crash the dock).
 */
private fun JsonObject.options(kind: QuestionKind): List<QuestionOption> {
    val array = when (val raw = this["options"]) {
        is JsonArray -> raw
        is JsonPrimitive -> runCatching { Json.parseToJsonElement(raw.content) as? JsonArray }.getOrNull()
        else -> null
    } ?: return emptyList()
    val seen = mutableSetOf<String>()
    return array.mapNotNull { element ->
        val option = element as? JsonObject ?: return@mapNotNull null
        val label = option.text("label")?.trim().orEmpty()
        if (label.isEmpty()) return@mapNotNull null
        val value = option.text("value")?.trim()?.takeIf { it.isNotEmpty() } ?: label
        if (!seen.add(value)) return@mapNotNull null
        QuestionOption(
            label = label,
            value = value,
            description = if (kind == QuestionKind.ASK) {
                option.text("description")?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            },
        )
    }
}
