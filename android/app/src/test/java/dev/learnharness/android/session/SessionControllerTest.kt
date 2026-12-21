package dev.learnharness.android.session

import com.learnharness.android.ui.model.AssistantBlock
import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.TranscriptRow
import dev.learnharness.android.persistence.ContractJson
import dev.learnharness.core.ports.AuthStore
import dev.learnharness.core.ports.ChatRecord
import dev.learnharness.core.ports.ChatStore
import dev.learnharness.core.ports.ExtractionRunUsage
import dev.learnharness.core.ports.ImageSnapshot
import dev.learnharness.core.ports.RawJson
import dev.learnharness.core.ports.TurnUsage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSettings
import learnharness.contracts.ChatSummary
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhMessage
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhUserMessage
import learnharness.contracts.Phase3
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.ChatStreamHandle
import learnharness.providers.openai.ChatTransport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Session-layer behavior against hand-written doubles: an in-memory
 * [ChatStore], a mutable [AuthStore] and a scripted [ChatTransport]. No mocking
 * library; the fakes are the production interfaces.
 */
class SessionControllerTest {
    private lateinit var dispatcher: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope
    private var messageSeq = 0

    @Before
    fun setUp() {
        // The controller confines its state to one dispatcher thread.
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
        messageSeq = 0
    }

    @After
    fun tearDown() {
        scope.cancel()
        dispatcher.close()
    }

    @Test
    fun loadMapsSummariesToSessionRows() = runBlocking {
        val store = FakeChatStore()
        store.createChat("Older lesson", ChatKind.TEACH)
        store.createChat("New practice", ChatKind.PRACTICE)
        val controller = controller(store, FakeAuthStore(), FakeTransport { _, _ -> emptyList() })

        controller.load()

        val state = controller.listState.await { it.sessions?.size == 2 }
        assertEquals(listOf("New practice", "Older lesson"), state.sessions!!.map { it.title })
        assertEquals(
            SessionKind.PRACTICE,
            state.sessions!!.first().kind,
        )
    }

    @Test
    fun createChatKeepsTeachAndPracticeKinds() = runBlocking {
        val store = FakeChatStore()
        val controller = controller(store, FakeAuthStore(), FakeTransport { _, _ -> emptyList() })

        controller.createChat(ChatKind.TEACH)
        val first = controller.activeChatId.await { it != null }!!
        controller.createChat(ChatKind.PRACTICE)
        controller.activeChatId.await { it != null && it != first }

        assertEquals(listOf(ChatKind.TEACH, ChatKind.PRACTICE), store.createdKinds)
        assertEquals(2, controller.listState.await { it.sessions?.size == 2 }.sessions!!.size)
    }

    @Test
    fun sendStreamsTextAndToolCallsIntoSavedAssistantMessage() = runBlocking {
        val store = FakeChatStore()
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val transport = FakeTransport { call, _ ->
            if (call == 1) {
                sse(
                    textDelta("Hel"),
                    textDelta("lo"),
                    toolCallDelta("call_1", "quiz", "{\"nodeId\":\"n1\"}"),
                    finish("tool_calls"),
                    "[DONE]",
                )
            } else {
                sse(finish("stop"), "[DONE]")
            }
        }
        val controller = controller(store, auth, transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }

        controller.send("Explain covers")

        val state = controller.activeChat.await {
            !it.composer.busy && it.rows.count { row -> row is TranscriptRow.Assistant } == 1
        }
        assertNull(state.error)
        assertEquals(ProviderKeyState.CONFIGURED, controller.keyState.value)

        // The loop settles the call round with its answer result, then the
        // final text round; the second provider round is requested with the
        // tool exchange replayed.
        val record = store.records.values.single()
        assertEquals(3, record.messages.size)
        val stored = record.messages.map(::decode)
        assertTrue(stored[0] is LhUserMessage)
        val assistant = stored[1] as LhAssistantMessage
        assertEquals("Hello", SessionTranscript.textOf(assistant.content))
        assertEquals("tool_calls", assistant.stopReason)
        val call = assistant.content.filterIsInstance<LhToolCallBlock>().single()
        assertEquals("quiz", call.name)
        val arguments = call.arguments as JsonObject
        assertEquals("n1", (arguments["nodeId"] as JsonPrimitive).contentOrNull)

        val request = transport.requests.first()
        assertEquals("test-model", request.model)
        assertEquals("Explain covers", request.messages.single().content)
        assertEquals(listOf(LIST_SESSIONS_TOOL), request.tools.map { it.name })
        assertEquals("sk-test", transport.keys.first())
        assertEquals(ChatRole.TOOL, transport.requests[1].messages.last().role)
    }

    @Test
    fun sendRunsTheSessionIndexToolAndPersistsItsAnswer() = runBlocking {
        val store = FakeChatStore()
        store.createChat("Saved lesson", ChatKind.TEACH)
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val transport = FakeTransport { call, _ ->
            if (call == 1) {
                sse(toolCallDelta("call_1", LIST_SESSIONS_TOOL, "{}"), finish("tool_calls"), "[DONE]")
            } else {
                sse(textDelta("Done"), finish("stop"), "[DONE]")
            }
        }
        val controller = controller(store, auth, transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }

        controller.send("Which sessions are saved?")

        controller.activeChat.await {
            !it.composer.busy && it.rows.any { row -> row is TranscriptRow.ToolResult }
        }
        val result = store.records.getValue(controller.activeChatId.value!!).messages.map(::decode)
            .filterIsInstance<LhToolResultMessage>()
            .single()
        assertFalse(result.isError)
        assertEquals(LIST_SESSIONS_TOOL, result.toolName)
        assertTrue(SessionTranscript.textOf(result.content).contains("Saved lesson"))
        assertEquals(listOf(LIST_SESSIONS_TOOL), transport.requests.first().tools.map { it.name })
    }

    @Test
    fun liveRowShowsTheToolCallBeforeTheTurnSettles() = runBlocking {
        val store = FakeChatStore()
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val callLineSeen = CountDownLatch(1)
        val release = CountDownLatch(1)
        var held = false
        val transport = FakeTransport(
            onLine = { call, index ->
                // Hold the first round open right after its tool-call chunk
                // dispatched (the blank line ends the SSE event), so the live
                // row is observed before anything settles.
                if (call == 1 && index == 1 && !held) {
                    held = true
                    callLineSeen.countDown()
                    release.await(3, TimeUnit.SECONDS)
                }
            },
            script = { call, _ ->
                if (call == 1) {
                    sse(toolCallDelta("call_1", "quiz", "{\"nodeId\":\"n1\"}"), finish("tool_calls"), "[DONE]")
                } else {
                    sse(textDelta("Done"), finish("stop"), "[DONE]")
                }
            },
        )
        val controller = controller(store, auth, transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }

        controller.send("Go")
        assertTrue("the tool round never reached the transport", callLineSeen.await(5, TimeUnit.SECONDS))
        controller.activeChat.await { state ->
            state.rows.any { row ->
                row is TranscriptRow.Assistant && row.streaming && row.blocks.any { block ->
                    block is AssistantBlock.Text && "quiz" in block.text && "nodeId" in block.text
                }
            }
        }
        // The turn is still running while the live row shows the call.
        assertTrue(controller.activeChat.value.composer.busy)
        release.countDown()

        controller.activeChat.await { !it.composer.busy }
        assertTrue(controller.activeChat.value.rows.none { it is TranscriptRow.Assistant && it.streaming })
        val call = store.records.values.single().messages.map(::decode)
            .filterIsInstance<LhAssistantMessage>()
            .first()
            .content
            .filterIsInstance<LhToolCallBlock>()
            .single()
        assertEquals("quiz", call.name)
    }

    @Test
    fun sendWithoutApiKeyReportsNotConfiguredAndNeverCallsProvider() = runBlocking {
        val store = FakeChatStore()
        val transport = FakeTransport { _, _ -> throw IllegalStateException("the provider must not be called") }
        val controller = controller(store, FakeAuthStore(), transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }

        controller.send("Hello?")

        val state = controller.activeChat.await { it.error != null && !it.composer.busy }
        assertEquals(NOT_CONFIGURED_MESSAGE, state.error!!.message)
        assertEquals(ProviderKeyState.NOT_CONFIGURED, controller.keyState.value)
        assertEquals(0, transport.opens)
        assertTrue(store.records.values.single().messages.isEmpty())
    }

    @Test
    fun stopMidStreamSettlesThePartialReplyAsAborted() = runBlocking {
        val store = FakeChatStore()
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        lateinit var controller: SessionController
        val transport = FakeTransport(
            script = { _, _ ->
                sse(textDelta("Par"), textDelta("tial"), finish("stop"), "[DONE]")
            },
            onLine = { _, index ->
                if (index == 1) {
                    // Stop only once a delta has reached the controller, so the
                    // partial reply is deterministic instead of racing the
                    // transport's producer.
                    val deadline = System.currentTimeMillis() + 3_000
                    while (System.currentTimeMillis() < deadline &&
                        controller.activeChat.value.rows.none { it is TranscriptRow.Assistant }
                    ) {
                        Thread.sleep(1)
                    }
                    controller.stop()
                }
            },
        )
        controller = controller(store, auth, transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }

        controller.send("Go")

        controller.activeChat.await {
            !it.composer.busy && it.rows.count { row -> row is TranscriptRow.Assistant } == 1
        }
        val assistant = store.records.values.single().messages.map(::decode)
            .filterIsInstance<LhAssistantMessage>()
            .single()
        val partial = SessionTranscript.textOf(assistant.content)
        assertTrue(partial.isNotEmpty())
        assertTrue("Partial".startsWith(partial))
        assertEquals("aborted", assistant.stopReason)
        assertNull(controller.activeChat.value.error)
    }

    @Test
    fun retryResendsTheLastLearnerTextWithoutDuplicatingIt() = runBlocking {
        val store = FakeChatStore()
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val transport = FakeTransport { call, _ ->
            if (call == 1) {
                sse(textDelta("Par"), providerError("boom"))
            } else {
                sse(textDelta("Complete"), finish("stop"), "[DONE]")
            }
        }
        val controller = controller(store, auth, transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }
        controller.send("Question")
        controller.activeChat.await { it.error != null && !it.composer.busy }

        controller.retry()

        controller.activeChat.await {
            it.error == null && !it.composer.busy &&
                it.rows.count { row -> row is TranscriptRow.Assistant } == 2
        }
        assertEquals(2, transport.opens)
        assertEquals(2, transport.requests.size)
        val userMessages = store.records.values.single().messages.map(::decode)
            .filterIsInstance<LhUserMessage>()
        assertEquals(1, userMessages.size)
        assertEquals("Question", SessionTranscript.userText(userMessages.single().content))
    }

    // ─── doubles ────────────────────────────────────────────────────────

    private fun controller(
        store: FakeChatStore,
        auth: AuthStore,
        transport: ChatTransport,
    ): SessionController = SessionController(
        chatStore = store,
        summaries = { store.summaries() },
        authStore = auth,
        transport = transport,
        defaultModel = "test-model",
        scope = scope,
        now = { 1_700_000_000_000 },
        newMessageId = { "msg_${++messageSeq}" },
    )

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withTimeout(5_000) { first(predicate) }

    private fun decode(raw: RawJson): LhMessage =
        ContractJson.message(Json.parseToJsonElement(raw.text))

    private class FakeAuthStore(
        var vars: MutableMap<String, String> = mutableMapOf(),
    ) : AuthStore {
        override suspend fun authVars(): Map<String, String> = vars.toMap()

        override suspend fun setAuthVar(name: String, value: String) {
            vars[name] = value
        }

        override suspend fun deleteAuthVar(name: String) {
            vars.remove(name)
        }
    }

    private class FakeChatStore : ChatStore {
        val records = linkedMapOf<String, ChatRecord>()
        val createdKinds = mutableListOf<ChatKind>()
        private var clock = 0L
        private var seq = 0

        override suspend fun createChat(title: String, kind: ChatKind): ChatRecord {
            createdKinds += kind
            val at = Instant.ofEpochMilli(BASE_MILLIS + clock).toString()
            clock += 1_000
            val record = ChatRecord(
                id = "chat_${++seq}",
                title = title.trim().ifEmpty { "Untitled session" },
                createdAt = at,
                updatedAt = at,
                kind = kind,
                version = 2,
            )
            records[record.id] = record
            return record
        }

        override suspend fun getChat(id: String): ChatRecord? = records[id]

        override suspend fun saveMessages(id: String, messages: List<RawJson>) {
            val record = records.getValue(id)
            records[id] = record.copy(
                messages = messages,
                updatedAt = Instant.ofEpochMilli(BASE_MILLIS + clock).toString(),
            )
            clock += 1_000
        }

        fun summaries(): List<ChatSummary> = records.values
            .sortedByDescending { it.updatedAt }
            .map { record ->
                ChatSummary(
                    id = record.id,
                    title = record.title,
                    createdAt = record.createdAt,
                    updatedAt = record.updatedAt,
                    kind = record.kind,
                    messageCount = record.messages.size,
                    phase = Phase3.PROBE,
                    pendingQuestion = false,
                    pendingProblem = false,
                    settings = record.settings,
                )
            }

        override suspend fun saveImageSnapshot(id: String, snapshotId: String, image: ImageSnapshot) = unsupported()

        override suspend fun saveTree(id: String, tree: RawJson) = unsupported()

        override suspend fun appendTurnUsage(id: String, entry: TurnUsage) = unsupported()

        override suspend fun appendExtractionUsage(id: String, entry: ExtractionRunUsage) = unsupported()

        override suspend fun saveSettings(id: String, settings: ChatSettings) = unsupported()

        override suspend fun renameChat(id: String, title: String): ChatRecord = unsupported()

        override suspend fun deleteChat(id: String): Boolean = unsupported()

        private fun unsupported(): Nothing =
            throw UnsupportedOperationException("not needed by the session tests")

        companion object {
            const val BASE_MILLIS = 1_700_000_000_000L
        }
    }

    private class FakeTransport(
        private val onLine: (call: Int, lineIndex: Int) -> Unit = { _, _ -> },
        private val script: (call: Int, request: ChatCompletionRequest) -> List<String>,
    ) : ChatTransport {
        var opens = 0
            private set
        val requests = mutableListOf<ChatCompletionRequest>()
        val keys = mutableListOf<String>()

        override fun open(request: ChatCompletionRequest, apiKey: String): ChatStreamHandle {
            opens++
            requests += request
            keys += apiKey
            val call = opens
            val lines = script(call, request)
            return object : ChatStreamHandle {
                override val lines: Sequence<String> = sequence {
                    for ((index, line) in lines.withIndex()) {
                        yield(line)
                        onLine(call, index)
                    }
                }

                override fun close() = Unit
            }
        }
    }

    // ─── SSE chunk builders ─────────────────────────────────────────────

    private fun sse(vararg payloads: String): List<String> =
        payloads.flatMap { payload -> listOf("data: $payload", "") }

    private fun chunk(delta: String, finishReason: String? = null): String = buildJsonObject {
        put("id", "resp_1")
        put("model", "streamed-model")
        put("choices", buildJsonArray {
            add(buildJsonObject {
                put("index", 0)
                put("delta", Json.parseToJsonElement(delta))
                finishReason?.let { put("finish_reason", it) }
            })
        })
    }.toString()

    private fun textDelta(text: String): String =
        chunk(buildJsonObject { put("content", text) }.toString())

    private fun toolCallDelta(id: String, name: String, arguments: String): String =
        chunk(
            buildJsonObject {
                put("tool_calls", buildJsonArray {
                    add(buildJsonObject {
                        put("index", 0)
                        put("id", id)
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", name)
                            put("arguments", arguments)
                        })
                    })
                })
            }.toString(),
        )

    private fun finish(reason: String): String = chunk("{}", finishReason = reason)

    private fun providerError(message: String): String =
        buildJsonObject { put("error", buildJsonObject { put("message", message) }) }.toString()
}
