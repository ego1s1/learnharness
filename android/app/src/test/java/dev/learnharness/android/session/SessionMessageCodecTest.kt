package dev.learnharness.android.session

import kotlinx.serialization.json.Json
import learnharness.contracts.LhMarkerMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The stored history projected into request messages: text-only history is
 * unchanged, and a recorded tool exchange replays in record order.
 */
class SessionMessageCodecTest {

    @Test
    fun textOnlyHistoryIsUnchanged() {
        val raw = listOf(
            SessionMessageCodec.encode(SessionMessageCodec.user("u1", "Explain covers", 1L)),
            SessionMessageCodec.encode(assistant("a1", "Here is the explain.", emptyList())),
        )

        assertEquals(
            listOf(
                ChatMessage(ChatRole.USER, "Explain covers"),
                ChatMessage(ChatRole.ASSISTANT, "Here is the explain."),
            ),
            SessionMessageCodec.requestMessages(raw),
        )
    }

    @Test
    fun mixedTranscriptReplaysToolExchangeInRecordOrder() {
        val raw = listOf(
            SessionMessageCodec.encode(SessionMessageCodec.user("u1", "Which sessions?", 1L)),
            SessionMessageCodec.encode(
                assistant(
                    id = "a1",
                    text = "Looking up.",
                    calls = listOf(
                        LhToolCallBlock(
                            id = "call_1",
                            name = "list_sessions",
                            arguments = Json.parseToJsonElement("""{"limit":2}"""),
                        ),
                    ),
                ),
            ),
            SessionMessageCodec.encode(
                toolResult("t1", "call_1", "list_sessions", """{"sessions":[]}"""),
            ),
            SessionMessageCodec.encode(assistant("a2", "No sessions yet.", emptyList())),
            SessionMessageCodec.encode(marker("m1")),
        )

        assertEquals(
            listOf(
                ChatMessage(ChatRole.USER, "Which sessions?"),
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    content = "Looking up.",
                    toolCalls = listOf(ToolCall("call_1", "list_sessions", """{"limit":2}""")),
                ),
                ChatMessage(
                    role = ChatRole.TOOL,
                    content = """{"sessions":[]}""",
                    toolCallId = "call_1",
                    name = "list_sessions",
                ),
                ChatMessage(ChatRole.ASSISTANT, "No sessions yet."),
            ),
            SessionMessageCodec.requestMessages(raw),
        )
    }

    @Test
    fun callArgumentsReplayVerbatimAndMissingArgumentsBecomeAnEmptyObject() {
        val raw = listOf(
            SessionMessageCodec.encode(
                assistant(
                    id = "a1",
                    text = "",
                    calls = listOf(
                        LhToolCallBlock(id = "call_2", name = "quiz", arguments = """{"nodeId":"n1"}"""),
                        LhToolCallBlock(id = "call_3", name = "noop", arguments = null),
                    ),
                ),
            ),
        )

        assertEquals(
            listOf(
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    content = null,
                    toolCalls = listOf(
                        ToolCall("call_2", "quiz", """{"nodeId":"n1"}"""),
                        ToolCall("call_3", "noop", "{}"),
                    ),
                ),
            ),
            SessionMessageCodec.requestMessages(raw),
        )
    }

    @Test
    fun errorToolResultReplaysWithItsCallIdAndName() {
        val raw = listOf(
            SessionMessageCodec.encode(
                toolResult("t1", "call_9", "quiz", "bad arguments", isError = true),
            ),
        )

        assertEquals(
            listOf(
                ChatMessage(
                    role = ChatRole.TOOL,
                    content = "bad arguments",
                    toolCallId = "call_9",
                    name = "quiz",
                ),
            ),
            SessionMessageCodec.requestMessages(raw),
        )
    }

    // ─── helpers ────────────────────────────────────────────────────────

    private fun assistant(id: String, text: String, calls: List<LhToolCallBlock>) =
        SessionMessageCodec.assistant(
            id = id,
            text = text,
            toolCalls = calls,
            model = "test-model",
            stopReason = if (calls.isEmpty()) "stop" else "tool_calls",
            timestamp = 2L,
        )

    private fun toolResult(
        id: String,
        callId: String,
        name: String,
        text: String,
        isError: Boolean = false,
    ): LhToolResultMessage = LhToolResultMessage(
        id = id,
        toolCallId = callId,
        toolName = name,
        content = listOf(LhTextBlock(text)),
        isError = isError,
        timestamp = 3L,
    )

    private fun marker(id: String): LhMarkerMessage = LhMarkerMessage(
        id = id,
        customType = "note",
        content = "",
        display = true,
        timestamp = 4L,
    )
}
