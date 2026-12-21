package dev.learnharness.android.providers

import learnharness.providers.json.JsonValue
import learnharness.providers.json.jsonObject
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.ToolCall
import learnharness.providers.openai.ToolDefinition
import learnharness.providers.openai.toJsonText
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The request wire shape: a golden body for a turn that offers tools and
 * replays a tool exchange, plus the optional fields staying absent.
 */
class ChatCompletionRequestTest {

    @Test
    fun requestWithToolsAndReplayedToolExchangeMatchesGoldenJson() {
        val request = ChatCompletionRequest(
            model = "gpt-test",
            messages = listOf(
                ChatMessage(ChatRole.USER, "hello"),
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    content = "Looking up.",
                    toolCalls = listOf(ToolCall("call_1", "list_sessions", "{}")),
                ),
                ChatMessage(
                    role = ChatRole.TOOL,
                    content = """{"sessions":[]}""",
                    toolCallId = "call_1",
                    name = "list_sessions",
                ),
            ),
            tools = listOf(
                ToolDefinition(
                    name = "list_sessions",
                    description = "List saved sessions.",
                    parameters = jsonObject(
                        "type" to JsonValue.of("object"),
                        "properties" to jsonObject(
                            "limit" to jsonObject("type" to JsonValue.of("number")),
                        ),
                    ),
                ),
            ),
        )

        assertEquals(
            """{"model":"gpt-test","stream":true,"messages":[""" +
                """{"role":"user","content":"hello"},""" +
                """{"role":"assistant","content":"Looking up.","tool_calls":[{"id":"call_1","type":"function","function":{"name":"list_sessions","arguments":"{}"}}]},""" +
                """{"role":"tool","content":"{\"sessions\":[]}","tool_call_id":"call_1","name":"list_sessions"}""" +
                """],"tools":[{"type":"function","function":{"name":"list_sessions","description":"List saved sessions.","parameters":{"type":"object","properties":{"limit":{"type":"number"}}}}}]}""",
            request.toJsonText(),
        )
    }

    @Test
    fun optionalFieldsAreOmittedWhenAbsent() {
        val request = ChatCompletionRequest(
            model = "gpt-test",
            messages = listOf(ChatMessage(ChatRole.USER, "hi")),
            stream = false,
        )

        assertEquals(
            """{"model":"gpt-test","stream":false,"messages":[{"role":"user","content":"hi"}]}""",
            request.toJsonText(),
        )
    }

    @Test
    fun assistantToolCallsSerializeWithoutContent() {
        val request = ChatCompletionRequest(
            model = "gpt-test",
            messages = listOf(
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    toolCalls = listOf(
                        ToolCall("call_1", "quiz", """{"nodeId":"n1"}"""),
                        ToolCall("call_2", "explain", "{}"),
                    ),
                ),
            ),
        )

        assertEquals(
            """{"model":"gpt-test","stream":true,"messages":[{"role":"assistant","tool_calls":[""" +
                """{"id":"call_1","type":"function","function":{"name":"quiz","arguments":"{\"nodeId\":\"n1\"}"}},""" +
                """{"id":"call_2","type":"function","function":{"name":"explain","arguments":"{}"}}]}]}""",
            request.toJsonText(),
        )
    }

    @Test
    fun temperatureIsWrittenWhenSet() {
        val request = ChatCompletionRequest(
            model = "gpt-test",
            messages = emptyList(),
            temperature = 0.5,
        )

        assertEquals(
            """{"model":"gpt-test","stream":true,"temperature":0.5,"messages":[]}""",
            request.toJsonText(),
        )
    }
}
