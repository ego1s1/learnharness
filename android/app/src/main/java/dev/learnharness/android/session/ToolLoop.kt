package dev.learnharness.android.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import learnharness.contracts.ChatSummary
import learnharness.contracts.LhMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.providers.events.ProviderStreamEvent
import learnharness.providers.json.JsonValue
import learnharness.providers.json.jsonArray
import learnharness.providers.json.jsonObject
import learnharness.providers.json.toJson
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.ToolDefinition
import java.util.UUID

/** What one model-facing tool run produced. */
data class ToolOutput(
    /** Text the model reads back as the tool result. */
    val content: String,
    val isError: Boolean = false,
    /** Opaque UI payload stored beside the result; never model input. */
    val details: Any? = null,
)

/** The execution seam: one fully accumulated call in, one [ToolOutput] out. */
fun interface ToolExecutor {
    suspend fun execute(call: LhToolCallBlock): ToolOutput
}

/** A tool the loop advertises to the model: its wire definition and its run. */
data class RegisteredTool(
    val definition: ToolDefinition,
    val executor: ToolExecutor,
)

/**
 * One looped turn, settled.
 *
 * [messages] holds only the NEW messages the turn produced, in record order:
 * each assistant message followed by the results of its tool calls. The caller
 * appends them to the stored transcript.
 */
data class ToolLoopResult(
    val messages: List<LhMessage>,
    /** Provider stop reason of the last round, or "error" when the turn failed. */
    val stopReason: String,
    /** Why the turn settled without a final answer; null on a clean stop. */
    val error: String? = null,
)

/**
 * Drives one turn that may call tools, as a pure orchestrator over two seams:
 * the provider [stream] (one request in, decoded events out) and the
 * registered tools' [ToolExecutor]s.
 *
 * Each round accumulates one assistant message (text plus tool-call
 * fragments) and streams both kinds of fragment out live ([onTextDelta],
 * [onToolCall]); the message is appended to the turn only when the round
 * settles. Every call then runs, and the results go back in the next request.
 * The turn ends at the first assistant message with no calls, at a stream
 * failure, or at the [maxSteps] guard, which settles with
 * [ToolLoopResult.error] instead of looping forever.
 *
 * Everything is injectable ([newMessageId], [now]) and no I/O happens here, so
 * the loop is deterministic under test.
 *
 * Request-history note: [ChatMessage] carries assistant tool calls
 * (`tool_calls`) beside tool results (`tool_call_id` + `name`), so the
 * originating call block can be replayed paired with its result.
 */
class ToolLoop(
    /** One provider round-trip: the request in, the decoded events out. */
    private val stream: (ChatCompletionRequest) -> Flow<ProviderStreamEvent>,
    /** The tools offered this turn; a call outside this set answers an error. */
    private val tools: List<RegisteredTool> = emptyList(),
    /** Provider round-trips allowed in one turn before the loop settles. */
    private val maxSteps: Int = DEFAULT_MAX_STEPS,
    private val newMessageId: () -> String = { "msg_${UUID.randomUUID().toString().take(12)}" },
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Called after each text delta with the round's full accumulated text so
     * far. A [CancellationException] propagates like stream cancellation; the
     * default keeps the loop silent.
     */
    private val onTextDelta: suspend (String) -> Unit = {},
    /** Stamped on every request; providers such as OpenCode Go route on it. */
    private val sessionId: String? = null,
    /**
     * Called on each tool-call event with the call's accumulated state for
     * that index: the id and name known so far (null until the provider sends
     * them) and the JSON arguments text received so far (empty on the call's
     * first appearance). A [CancellationException] propagates like stream
     * cancellation; the default keeps the loop silent.
     */
    private val onToolCall: suspend (index: Int, id: String?, name: String?, argumentsSoFar: String) -> Unit =
        { _, _, _, _ -> },
) {
    init {
        require(maxSteps > 0) { "maxSteps must be positive, was $maxSteps" }
    }

    private val toolsByName = tools.associateBy { it.definition.name }

    /**
     * Runs the turn from [history] (the provider projection of the stored
     * record) and returns every new message in order.
     *
     * A round that fails mid-stream keeps its partial assistant message, with
     * the failure as [ToolLoopResult.error]. A call to an unregistered tool or
     * a throwing executor becomes an error tool result; it never aborts the
     * turn or escapes as an exception. Cancellation propagates untouched.
     */
    suspend fun run(history: List<ChatMessage>, model: String): ToolLoopResult {
        val newMessages = mutableListOf<LhMessage>()
        val requestMessages = history.toMutableList()
        var steps = 0
        while (true) {
            steps++
            val round = collectRound(
                ChatCompletionRequest(
                    model = model,
                    messages = requestMessages.toList(),
                    tools = tools.map { it.definition },
                    sessionId = sessionId,
                ),
            )
            val assistant = SessionMessageCodec.assistant(
                id = newMessageId(),
                text = round.text.toString(),
                toolCalls = round.calls.map { (index, call) -> call.toBlock(index) },
                model = round.model,
                stopReason = round.stopReason,
                timestamp = now(),
                errorMessage = round.failure,
            )
            if (assistant.content.isNotEmpty()) newMessages += assistant
            if (round.text.isNotEmpty()) {
                requestMessages += ChatMessage(role = ChatRole.ASSISTANT, content = round.text.toString())
            }
            round.failure?.let { return ToolLoopResult(newMessages, "error", it) }
            if (round.calls.isEmpty()) return ToolLoopResult(newMessages, round.stopReason)
            if (steps >= maxSteps) {
                return ToolLoopResult(newMessages, "error", "Tool loop stopped after $maxSteps steps.")
            }
            for ((index, call) in round.calls) {
                val block = call.toBlock(index)
                val output = execute(block)
                newMessages += toolResult(block, output)
                requestMessages += ChatMessage(
                    role = ChatRole.TOOL,
                    content = output.content,
                    toolCallId = block.id,
                    name = block.name,
                )
            }
        }
    }

    /** Reads one stream into text and indexed call fragments. Never throws
     *  except on cancellation: a stream error settles the round. */
    private suspend fun collectRound(request: ChatCompletionRequest): Round {
        val round = Round(model = request.model)
        try {
            stream(request).collect { event ->
                when (event) {
                    is ProviderStreamEvent.Started ->
                        event.model?.takeIf { it.isNotBlank() }?.let { round.model = it }
                    is ProviderStreamEvent.TextDelta -> {
                        round.text.append(event.text)
                        onTextDelta(round.text.toString())
                    }
                    is ProviderStreamEvent.ToolCallStarted -> {
                        val call = round.calls.getOrPut(event.index) { CallAccumulator() }
                        event.callId?.let { call.id = it }
                        event.name?.let { call.name = it }
                        onToolCall(event.index, call.id, call.name, call.arguments.toString())
                    }
                    is ProviderStreamEvent.ToolCallArgumentsDelta -> {
                        val call = round.calls.getOrPut(event.index) { CallAccumulator() }
                        call.arguments.append(event.fragment)
                        onToolCall(event.index, call.id, call.name, call.arguments.toString())
                    }
                    is ProviderStreamEvent.Finished -> round.stopReason = event.reason.wire
                    is ProviderStreamEvent.Failed -> {
                        round.failure = event.message
                        round.stopReason = "error"
                    }
                    ProviderStreamEvent.Done -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            round.failure = e.message ?: TURN_FAILED_MESSAGE
            round.stopReason = "error"
        }
        return round
    }

    /** Runs one call; unknown names and executor failures become error results. */
    private suspend fun execute(call: LhToolCallBlock): ToolOutput {
        val tool = toolsByName[call.name]
            ?: return ToolOutput("Unknown tool: ${call.name}", isError = true)
        return try {
            tool.executor.execute(call)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolOutput(e.message ?: "Tool ${call.name} failed.", isError = true)
        }
    }

    private fun toolResult(call: LhToolCallBlock, output: ToolOutput): LhToolResultMessage {
        val text = output.content.ifEmpty { if (output.isError) "Tool failed" else "" }
        return LhToolResultMessage(
            id = newMessageId(),
            toolCallId = call.id,
            toolName = call.name,
            content = if (text.isEmpty()) emptyList() else listOf(LhTextBlock(text)),
            details = output.details,
            isError = output.isError,
            timestamp = now(),
        )
    }

    /** One provider round's accumulated reply. */
    private class Round(var model: String) {
        val text = StringBuilder()
        val calls = sortedMapOf<Int, CallAccumulator>()
        var stopReason: String = "stop"
        var failure: String? = null
    }

    /** Tool-call fragments arrive across chunks; one accumulator per index. */
    private class CallAccumulator {
        var id: String? = null
        var name: String? = null
        val arguments = StringBuilder()

        fun toBlock(index: Int): LhToolCallBlock {
            val raw = arguments.toString()
            val parsed = raw.takeIf { it.isNotEmpty() }
                ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            return LhToolCallBlock(
                id = id ?: "call_$index",
                name = name ?: UNKNOWN_TOOL,
                arguments = parsed ?: raw.takeIf { it.isNotEmpty() },
                argumentsError = if (raw.isNotEmpty() && parsed == null) "invalid JSON arguments" else null,
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_STEPS: Int = 8
        private const val UNKNOWN_TOOL = "unknown"
        private const val TURN_FAILED_MESSAGE = "The turn failed."
    }
}

// ─── read-only session tools ────────────────────────────────────────────────

/** Name of the read-only session index tool. */
const val LIST_SESSIONS_TOOL: String = "list_sessions"

/** Wire definition of [LIST_SESSIONS_TOOL]: it takes no arguments. */
val LIST_SESSIONS_DEFINITION: ToolDefinition = ToolDefinition(
    name = LIST_SESSIONS_TOOL,
    description = "List saved learning sessions with their id, title and last-updated time.",
    parameters = jsonObject("type" to JsonValue.of("object")),
)

/**
 * The first read-only agent tool: the session index over the ChatStore list
 * seam ([ChatSummarySource], the same read [SessionController] takes).
 *
 * The model reads `{"sessions":[{"id","title","updatedAt"}]}`. The source's
 * order is kept as-is: the store owns recency ordering. A read that throws
 * becomes an error tool result in [ToolLoop], never a crash.
 */
fun listSessionsTool(summaries: ChatSummarySource): RegisteredTool = RegisteredTool(
    definition = LIST_SESSIONS_DEFINITION,
    executor = ToolExecutor {
        val sessions = summaries().map { summary ->
            jsonObject(
                "id" to JsonValue.of(summary.id),
                "title" to JsonValue.of(summary.title),
                "updatedAt" to JsonValue.of(summary.updatedAt),
            )
        }
        ToolOutput(content = jsonObject("sessions" to jsonArray(sessions)).toJson())
    },
)
