package dev.learnharness.android.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSummary
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.Phase3
import learnharness.providers.events.FinishReason
import learnharness.providers.events.ProviderStreamEvent
import learnharness.providers.json.asArray
import learnharness.providers.json.asString
import learnharness.providers.json.get
import learnharness.providers.json.parseJson
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.ToolDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The tool-loop orchestrator against a scripted provider stream and
 * hand-written executors: no mocking library, the fakes implement the
 * production seams.
 */
class ToolLoopTest {

    @Test
    fun textOnlyTurnPassesThroughAsOneAssistantMessage() = runBlocking {
        val provider = ScriptedProvider { _, _ ->
            listOf(
                ProviderStreamEvent.Started(model = "streamed-model", responseId = "resp_1"),
                text("Hello"),
                text(", world"),
                finish(FinishReason.STOP),
                done,
            )
        }
        val loop = ToolLoop(stream = provider, newMessageId = ids(), now = { 42L })

        val result = loop.run(history = listOf(ChatMessage(ChatRole.USER, "Hi")), model = "test-model")

        assertNull(result.error)
        assertEquals("stop", result.stopReason)
        val assistant = result.messages.single() as LhAssistantMessage
        assertEquals("Hello, world", SessionTranscript.textOf(assistant.content))
        assertEquals("streamed-model", assistant.model)
        assertEquals(42L, assistant.timestamp)
        assertEquals(1, provider.requests.size)
        assertEquals("test-model", provider.requests.single().model)
        assertEquals(listOf(ChatMessage(ChatRole.USER, "Hi")), provider.requests.single().messages)
    }

    @Test
    fun oneToolRoundThenFinalTextPersistsInOrder() = runBlocking {
        val summaries = listOf(
            summary("chat_1", "First lesson", "2026-01-02T03:04:05.000Z"),
            summary("chat_2", "Practice", "2026-01-03T03:04:05.000Z"),
        )
        val provider = ScriptedProvider { requestIndex, _ ->
            when (requestIndex) {
                1 -> listOf(
                    text("Looking up sessions."),
                    ProviderStreamEvent.ToolCallStarted(0, "call_1", LIST_SESSIONS_TOOL),
                    ProviderStreamEvent.ToolCallArgumentsDelta(0, "call_1", "{}"),
                    finish(FinishReason.TOOL_CALLS),
                    done,
                )
                else -> listOf(text("Two sessions saved."), finish(FinishReason.STOP), done)
            }
        }
        val loop = ToolLoop(
            stream = provider,
            tools = listOf(listSessionsTool { summaries }),
            maxSteps = 4,
            newMessageId = ids(),
            now = { 7L },
        )

        val result = loop.run(emptyList(), "test-model")

        assertNull(result.error)
        assertEquals("stop", result.stopReason)
        assertEquals(3, result.messages.size)

        val assistant = result.messages[0] as LhAssistantMessage
        assertEquals("Looking up sessions.", SessionTranscript.textOf(assistant.content))
        val call = assistant.content.filterIsInstance<LhToolCallBlock>().single()
        assertEquals("call_1", call.id)
        assertEquals(LIST_SESSIONS_TOOL, call.name)

        val toolResult = result.messages[1] as LhToolResultMessage
        assertEquals("call_1", toolResult.toolCallId)
        assertEquals(LIST_SESSIONS_TOOL, toolResult.toolName)
        assertFalse(toolResult.isError)
        val sessions = parseJson(SessionTranscript.textOf(toolResult.content))["sessions"].asArray()!!
        assertEquals(listOf("chat_1", "chat_2"), sessions.map { it["id"].asString() })
        assertEquals("First lesson", sessions[0]["title"].asString())
        assertEquals("2026-01-02T03:04:05.000Z", sessions[0]["updatedAt"].asString())

        val final = result.messages[2] as LhAssistantMessage
        assertEquals("Two sessions saved.", SessionTranscript.textOf(final.content))

        // The follow-up request replays the assistant text and the tool result.
        val followUp = provider.requests[1]
        val assistantText = followUp.messages.single { it.role == ChatRole.ASSISTANT }
        assertEquals("Looking up sessions.", assistantText.content)
        val toolMessage = followUp.messages.last()
        assertEquals(ChatRole.TOOL, toolMessage.role)
        assertEquals("call_1", toolMessage.toolCallId)
        assertEquals(LIST_SESSIONS_TOOL, toolMessage.name)
    }

    @Test
    fun anUnknownToolSettlesAsAnErrorResultAndTheTurnContinues() = runBlocking {
        var executed = false
        val known = RegisteredTool(
            definition = ToolDefinition(name = "known"),
            executor = ToolExecutor {
                executed = true
                ToolOutput("ran")
            },
        )
        val provider = ScriptedProvider { requestIndex, _ ->
            when (requestIndex) {
                1 -> toolCall(id = "call_x", name = "mystery") +
                    listOf(finish(FinishReason.TOOL_CALLS), done)
                else -> listOf(text("Recovered."), finish(FinishReason.STOP), done)
            }
        }
        val loop = ToolLoop(provider, listOf(known), maxSteps = 4, newMessageId = ids())

        val result = loop.run(emptyList(), "test-model")

        assertNull(result.error)
        assertFalse(executed)
        val toolResult = result.messages.filterIsInstance<LhToolResultMessage>().single()
        assertTrue(toolResult.isError)
        assertTrue(SessionTranscript.textOf(toolResult.content).contains("Unknown tool: mystery"))
        assertEquals(
            "Recovered.",
            SessionTranscript.textOf((result.messages.last() as LhAssistantMessage).content),
        )
    }

    @Test
    fun theMaxStepsGuardSettlesWithAnErrorInsteadOfLooping() = runBlocking {
        val provider = ScriptedProvider { requestIndex, _ ->
            toolCall(id = "call_$requestIndex", name = "echo") +
                listOf(finish(FinishReason.TOOL_CALLS), done)
        }
        val echo = RegisteredTool(
            definition = ToolDefinition(name = "echo"),
            executor = ToolExecutor { ToolOutput("ok") },
        )
        val loop = ToolLoop(provider, listOf(echo), maxSteps = 2, newMessageId = ids())

        val result = loop.run(emptyList(), "test-model")

        assertNotNull(result.error)
        assertTrue(result.error!!.contains("2 steps"))
        assertEquals("error", result.stopReason)
        assertEquals(2, provider.requests.size)
        // Round 1: assistant call + its result. Round 2: assistant call only.
        assertEquals(3, result.messages.size)
        assertEquals(1, result.messages.filterIsInstance<LhToolResultMessage>().size)
    }

    @Test
    fun anExecutorFailureBecomesAnErrorResultRatherThanACrash() = runBlocking {
        val failing = RegisteredTool(
            definition = ToolDefinition(name = "explode"),
            executor = ToolExecutor { throw IllegalStateException("kaboom") },
        )
        val provider = ScriptedProvider { requestIndex, _ ->
            when (requestIndex) {
                1 -> toolCall(id = "call_1", name = "explode") +
                    listOf(finish(FinishReason.TOOL_CALLS), done)
                else -> listOf(text("Recovered."), finish(FinishReason.STOP), done)
            }
        }
        val loop = ToolLoop(provider, listOf(failing), maxSteps = 4, newMessageId = ids())

        val result = loop.run(emptyList(), "test-model")

        assertNull(result.error)
        val toolResult = result.messages.filterIsInstance<LhToolResultMessage>().single()
        assertTrue(toolResult.isError)
        assertEquals("kaboom", SessionTranscript.textOf(toolResult.content))
        assertEquals(
            "Recovered.",
            SessionTranscript.textOf((result.messages.last() as LhAssistantMessage).content),
        )
    }

    @Test
    fun aFailedStreamSettlesWithItsPartialMessageAndError() = runBlocking {
        val provider = ScriptedProvider { _, _ ->
            listOf(text("Par"), ProviderStreamEvent.Failed("boom"))
        }
        val loop = ToolLoop(stream = provider, newMessageId = ids())

        val result = loop.run(emptyList(), "test-model")

        assertEquals("boom", result.error)
        assertEquals("error", result.stopReason)
        val assistant = result.messages.single() as LhAssistantMessage
        assertEquals("Par", SessionTranscript.textOf(assistant.content))
        assertEquals("error", assistant.stopReason)
        assertEquals("boom", assistant.errorMessage)
    }

    @Test
    fun theTextCallbackReceivesGrowingPrefixesInOrder() = runBlocking {
        val provider = ScriptedProvider { _, _ ->
            listOf(
                text("Hel"),
                text("lo"),
                text(", world"),
                finish(FinishReason.STOP),
                done,
            )
        }
        val seen = mutableListOf<String>()
        val loop = ToolLoop(
            stream = provider,
            newMessageId = ids(),
            onTextDelta = { seen += it },
        )

        loop.run(emptyList(), "test-model")

        assertEquals(listOf("Hel", "Hello", "Hello, world"), seen)
    }

    @Test
    fun theToolCallCallbackReceivesStartedThenGrowingArguments() = runBlocking {
        val provider = ScriptedProvider { requestIndex, _ ->
            when (requestIndex) {
                1 -> listOf(
                    ProviderStreamEvent.ToolCallStarted(0, "call_1", "quiz"),
                    ProviderStreamEvent.ToolCallArgumentsDelta(0, "call_1", "{\"node"),
                    ProviderStreamEvent.ToolCallArgumentsDelta(0, "call_1", "Id\":\"n1\"}"),
                    finish(FinishReason.TOOL_CALLS),
                    done,
                )
                else -> listOf(text("Done."), finish(FinishReason.STOP), done)
            }
        }
        val seen = mutableListOf<String>()
        val loop = ToolLoop(
            stream = provider,
            newMessageId = ids(),
            onToolCall = { index, id, name, argumentsSoFar ->
                seen += "$index|$id|$name|$argumentsSoFar"
            },
        )

        loop.run(emptyList(), "test-model")

        assertEquals(
            listOf(
                "0|call_1|quiz|",
                "0|call_1|quiz|{\"node",
                "0|call_1|quiz|{\"nodeId\":\"n1\"}",
            ),
            seen,
        )
    }

    @Test
    fun theTextCallbackIsSilentForToolOnlyRounds() = runBlocking {
        val provider = ScriptedProvider { requestIndex, _ ->
            when (requestIndex) {
                1 -> toolCall(id = "call_1", name = "echo") +
                    listOf(finish(FinishReason.TOOL_CALLS), done)
                else -> listOf(text("Done."), finish(FinishReason.STOP), done)
            }
        }
        val echo = RegisteredTool(
            definition = ToolDefinition(name = "echo"),
            executor = ToolExecutor { ToolOutput("ok") },
        )
        val seen = mutableListOf<String>()
        val loop = ToolLoop(
            provider,
            listOf(echo),
            maxSteps = 4,
            newMessageId = ids(),
            onTextDelta = { seen += it },
        )

        loop.run(emptyList(), "test-model")

        assertEquals(listOf("Done."), seen)
    }

    @Test
    fun aCancellationFromTheTextCallbackPropagatesLikeStreamCancellation() = runBlocking {
        val provider = ScriptedProvider { _, _ ->
            listOf(text("Par"), text("tial"))
        }
        val loop = ToolLoop(
            stream = provider,
            newMessageId = ids(),
            onTextDelta = { throw CancellationException("stopped") },
        )

        try {
            loop.run(emptyList(), "test-model")
            fail("expected the callback's cancellation to propagate")
        } catch (e: CancellationException) {
            assertEquals("stopped", e.message)
        }
    }

    @Test
    fun listSessionsAnswersAnEmptyIndexHonestly() = runBlocking {
        val tool = listSessionsTool { emptyList() }

        val output = tool.executor.execute(LhToolCallBlock(id = "call_1", name = LIST_SESSIONS_TOOL))

        assertFalse(output.isError)
        assertEquals("""{"sessions":[]}""", output.content)
    }

    // ─── doubles and builders ──────────────────────────────────────────

    /** A provider stream whose events are scripted per request, in order. */
    private class ScriptedProvider(
        private val script: (requestIndex: Int, request: ChatCompletionRequest) -> List<ProviderStreamEvent>,
    ) : (ChatCompletionRequest) -> Flow<ProviderStreamEvent> {
        val requests = mutableListOf<ChatCompletionRequest>()

        override fun invoke(request: ChatCompletionRequest): Flow<ProviderStreamEvent> {
            requests += request
            val events = script(requests.size, request)
            return flow { events.forEach { emit(it) } }
        }
    }

    private fun ids(): () -> String {
        var seq = 0
        return { "new_${++seq}" }
    }

    private fun summary(id: String, title: String, updatedAt: String): ChatSummary = ChatSummary(
        id = id,
        title = title,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        kind = ChatKind.TEACH,
        messageCount = 0,
        phase = Phase3.PROBE,
        pendingQuestion = false,
        pendingProblem = false,
    )

    private fun text(value: String): ProviderStreamEvent = ProviderStreamEvent.TextDelta(value)

    private fun toolCall(
        id: String,
        name: String,
        index: Int = 0,
        arguments: String = "{}",
    ): List<ProviderStreamEvent> = listOf(
        ProviderStreamEvent.ToolCallStarted(index, id, name),
        ProviderStreamEvent.ToolCallArgumentsDelta(index, id, arguments),
    )

    private fun finish(reason: FinishReason): ProviderStreamEvent =
        ProviderStreamEvent.Finished(reason)

    private val done: ProviderStreamEvent = ProviderStreamEvent.Done
}
