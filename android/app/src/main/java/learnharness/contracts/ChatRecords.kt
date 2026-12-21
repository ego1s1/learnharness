package learnharness.contracts

/**
 * Chat-session record shapes: the on-disk `ChatRecord`, its summary/list
 * projections, usage logs, side-question threads, and the native message
 * union stored in `ChatRecord.messages`
 * (`src/core/contracts/chat.ts`, `src/core/native-messages.ts`).
 *
 * Opaque JSON payloads (`details`, tool arguments, plugin metadata) are
 * modeled as `Any?`. They stay opaque in the domain; the JSON adapter lands
 * with PR-3's persistence work and is expected to supply
 * `kotlinx.serialization.json.JsonElement`.
 *
 * Pure Kotlin declarations only: no Android framework types.
 */

/** The chat record format this build writes and understands. */
const val CURRENT_CHAT_VERSION: Int = 2

/** Records without a version stamp read as version 1. */
const val LEGACY_CHAT_VERSION: Int = 1

/** Session kind. An absent record field reads as [TEACH]. */
enum class ChatKind(val wire: String) {
    TEACH("teach"),
    PRACTICE("practice");

    companion object {
        fun fromWire(value: String?): ChatKind? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** The two mime types accepted for learner images. */
enum class ImageMimeType(val wire: String) {
    PNG("image/png"),
    JPEG("image/jpeg")
}

/** The role of one side-thread message. */
enum class SideChatRole(val wire: String) {
    USER("user"),
    ASSISTANT("assistant")
}

/** Known `customType` values of [LhMarkerMessage]. Kept as a lookup beside the
 *  raw string field so an older build never loses a newer marker on read. */
enum class MarkerType(val wire: String) {
    GRAPH_CONTEXT("graph-context"),
    PROBE_HANDOFF("probe-handoff"),
    SUBAGENT_STEER("subagent-steer"),
    SUBAGENT_ABORT("subagent-abort"),
    PLAN_BLOCK("plan-block"),
    PRACTICE_THINKING("practice-thinking"),
    PLUGIN_PROBLEM_SUBMISSION("plugin-problem-submission"),
    PRACTICE_NEXT("practice-next"),
    PROBLEM_DISMISSED("problem-dismissed"),
    COMPACTION("compaction"),
    SIDE_QUESTION("side-question"),
    SIDE_QUESTION_TOLD("side-question-told");

    companion object {
        fun fromWire(value: String?): MarkerType? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** The persisted plan-block UI part kind. Only "full" survives the
 *  2026-09-11 pivot. */
enum class PlanBlockKind(val wire: String) {
    FULL("full")
}

// ─── Native message record ───────────────────────────────────────────────────

/** One content block of a native assistant/tool message. */
sealed interface LhContentBlock

data class LhTextBlock(val text: String) : LhContentBlock

data class LhThinkingBlock(
    val thinking: String,
    val thinkingSignature: String? = null
) : LhContentBlock

data class LhToolCallBlock(
    val id: String,
    val name: String,
    /** Opaque JSON arguments (the JSON adapter supplies the concrete tree). */
    val arguments: Any? = null,
    val argumentsError: String? = null
) : LhContentBlock

data class LhImageBlock(
    /** Base64 payload. */
    val data: String,
    val mimeType: String
) : LhContentBlock

/** A user message body: either the legacy plain string or native blocks. */
sealed interface LhUserContent

data class LhUserText(val text: String) : LhUserContent

data class LhUserBlocks(val blocks: List<LhContentBlock>) : LhUserContent

/** Provider-reported cost for one call, in USD. */
data class LhCost(
    val input: Double,
    val output: Double,
    val cacheRead: Double,
    val cacheWrite: Double,
    val total: Double
)

/** One native model call's usage as stamped by pi. Token fields are nullable:
 *  a provider that did not report a field must never read as zero. */
data class LhUsage(
    val input: Long,
    val output: Long,
    val cacheRead: Long,
    val cacheWrite: Long,
    val totalTokens: Long,
    val cost: LhCost,
    val reasoning: Long? = null
)

/** A record message: a native pi message (or our marker) plus the record id.
 *  `id` exists because pi messages themselves carry no id. */
sealed interface LhMessage {
    val id: String
}

data class LhUserMessage(
    override val id: String,
    val content: LhUserContent,
    val timestamp: Long
) : LhMessage

data class LhAssistantMessage(
    override val id: String,
    val content: List<LhContentBlock> = emptyList(),
    val api: String,
    val provider: String,
    val model: String,
    val usage: LhUsage,
    /** Provider stop reason: "stop", "length", "toolUse", "error", "aborted",
     *  "pending". Kept as the raw string because it is pi's open vocabulary. */
    val stopReason: String,
    val timestamp: Long,
    val responseId: String? = null,
    val rawStopReason: String? = null,
    val thinkingLevel: ThinkingLevel? = null,
    val errorMessage: String? = null,
    /** CLI-reported effective context budget (app-only metadata). */
    val cliContextWindow: Long? = null,
    /** Antigravity ACP usage_update.used (app-only metadata). */
    val cliContextUsed: Long? = null
) : LhMessage

data class LhToolResultMessage(
    override val id: String,
    val toolCallId: String,
    val toolName: String,
    val content: List<LhContentBlock> = emptyList(),
    /** Opaque JSON details: the full UI payload, never model input. */
    val details: Any? = null,
    val isError: Boolean,
    val timestamp: Long,
    /** Host-owned plugin-question occurrence binding (PR-9 owns the type). */
    val lhQuestionOccurrence: Any? = null
) : LhMessage

/** The app's custom marker message: UI-only content plus a model-facing text
 *  field. [details] is the per-[customType] UI payload. */
data class LhMarkerMessage(
    override val id: String,
    /** Raw on-disk marker name; see [markerType] for the known set. */
    val customType: String,
    /** Model-facing text ("" for plan blocks). */
    val content: String,
    val display: Boolean,
    val details: Any? = null,
    val timestamp: Long
) : LhMessage {
    val markerType: MarkerType? get() = MarkerType.fromWire(customType)
}

// ─── Chat records ───────────────────────────────────────────────────────────

/** Per-session model and thinking choices for the conversation agents. */
data class ChatSettings(
    val model: ModelRef? = null,
    val thinkingLevel: ThinkingLevel? = null
)

/** Persisted token accounting for one model call. Absent fields mean the
 *  provider did not report them. */
data class CallUsage(
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val cacheReadTokens: Long? = null,
    val cacheWriteTokens: Long? = null,
    val cacheWrite1hTokens: Long? = null,
    val reasoningTokens: Long? = null
)

/** Usage for one native conversation-handler invocation. */
data class TurnUsage(
    /** Request identity; the append-only log's idempotency key. */
    val id: String,
    /** The assistant message the turn produced (transcript provenance). */
    val messageId: String,
    val at: String,
    /** Provider-qualified model ("provider:id"). */
    val model: String,
    /** One entry per agent step (model call) in this turn. */
    val steps: List<CallUsage> = emptyList()
)

/** One extraction stage's model usage. */
data class ExtractionStageUsage(
    /** Provider-qualified model ("provider:id"). */
    val model: String,
    val steps: List<CallUsage> = emptyList()
)

data class ExtractionStages(
    val extractor: ExtractionStageUsage,
    val auditor: ExtractionStageUsage
)

/** One finished (or failed mid-flight) extraction run's usage record. */
data class ExtractionRunUsage(
    /** Registry startedAt (ms): the idempotency key. */
    val startedAt: Long,
    val at: String,
    val durationMs: Long,
    val stages: ExtractionStages,
    /** What the run merged into the graph; absent when it failed first. */
    val stats: EmissionStats? = null
)

/** Where a side thread sits in the transcript. */
data class SideChatAnchor(
    val messageId: String,
    val partId: String,
    val blockIndex: Int,
    val blockText: String
)

/** One message in a side thread: plain text, never native pi history. */
data class SideChatMessage(
    val id: String,
    val role: SideChatRole,
    val text: String,
    /** ISO time the message was saved. */
    val at: String,
    /** user only: attached passages. */
    val quotes: List<String> = emptyList(),
    /** user only: canonical Tutor quote links. */
    val quoteCitations: List<String> = emptyList(),
    /** assistant only: provider-qualified model. */
    val model: String? = null,
    /** Idempotency identity of the ask/retry producing this reply. */
    val requestId: String? = null,
    /** assistant only: the learner stopped the answer; [text] is partial. */
    val stopped: Boolean? = null,
    /** Delivery snapshot only: still generating at capture. */
    val pending: Boolean? = null,
    /** assistant only: the call failed; [text] is whatever arrived. */
    val error: String? = null
)

/** One side thread per explanation and associated question. */
data class SideChatThread(
    val id: String,
    val anchor: SideChatAnchor,
    val open: Boolean,
    val createdAt: String,
    val messages: List<SideChatMessage> = emptyList(),
    /** Compatibility snapshot for one-shot context-cutoff records. */
    val contextSnapshot: List<SideChatMessage> = emptyList()
)

/** One upright, metadata-free picture, stored once per session. */
data class ImageSnapshot(
    val mimeType: ImageMimeType,
    /** Base64 image data. */
    val data: String,
    val width: Int,
    val height: Int
)

/** The show_image record payload. */
data class ShowImageDetails(
    /** The absolute path the image was read from. */
    val path: String,
    val mimeType: ImageMimeType,
    /** SHA-256 identity in `ChatRecord.imageSnapshots`. */
    val snapshotId: String,
    val width: Int,
    val height: Int,
    val caption: String? = null
)

/** One persisted native session under `data/chats/<id>.json`. */
data class ChatRecord(
    val id: String,
    val title: String,
    val createdAt: String,
    val updatedAt: String,
    val messages: List<LhMessage> = emptyList(),
    /** Session-local processed pictures; artifact records carry references. */
    val imageSnapshots: Map<String, ImageSnapshot> = emptyMap(),
    /** The session's kind; absent reads as teach. */
    val kind: ChatKind? = null,
    /** The session's plan tree. */
    val tree: PlanTree? = null,
    /** Append-only usage log, one entry per billed turn. */
    val turns: List<TurnUsage> = emptyList(),
    /** Append-only background-extraction usage, idempotent per startedAt. */
    val extractions: List<ExtractionRunUsage> = emptyList(),
    /** Per-chat model/thinking overrides. */
    val settings: ChatSettings? = null,
    /** Durable clarification threads. */
    val sideChats: List<SideChatThread> = emptyList(),
    /** Schema version; absence denotes version 1. */
    val version: Int? = null
) {
    fun effectiveKind(): ChatKind = kind ?: ChatKind.TEACH

    /** A downgraded app must refuse a record stamped newer than this build. */
    fun isReadableByThisBuild(): Boolean =
        (version ?: LEGACY_CHAT_VERSION) <= CURRENT_CHAT_VERSION
}

/** Saved-session summary: a message count instead of full history. */
data class ChatSummary(
    val id: String,
    val title: String,
    val createdAt: String,
    val updatedAt: String,
    /** Normalized kind (an absent record field reads as teach). */
    val kind: ChatKind,
    val messageCount: Int,
    val phase: Phase3,
    /** An unanswered quiz/ask question is waiting for the learner. */
    val pendingQuestion: Boolean,
    /** A practice problem is posed but not concluded. */
    val pendingProblem: Boolean,
    val settings: ChatSettings? = null
)

/** A session-list row: a saved summary plus live state. The TypeScript type
 *  extends ChatSummary; Kotlin data classes cannot inherit, so the row holds
 *  the summary by composition. `busy` means a conversation turn is in flight;
 *  detached background jobs do not make a session busy. */
data class ChatListItem(
    val summary: ChatSummary,
    val busy: Boolean,
    /** True while background compaction holds the chat's model gate. */
    val compacting: Boolean
) {
    val id: String get() = summary.id
    val title: String get() = summary.title
}

/** Payload of the persisted `data-plan-block` UI part: a frozen plan snapshot. */
data class PlanBlockNode(
    val id: String,
    val title: String,
    val status: PlanNodeStatus
)

data class PlanBlockData(
    val at: String,
    val nodes: List<PlanBlockNode> = emptyList(),
    val edges: List<PlanEdge> = emptyList(),
    val kind: PlanBlockKind = PlanBlockKind.FULL,
    /** Current node at snapshot time; null = none. */
    val current: String? = null
)
