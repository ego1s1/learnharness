package dev.learnharness.android.session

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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSettings
import learnharness.contracts.ChatSummary
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhContentBlock
import learnharness.contracts.LhCost
import learnharness.contracts.LhMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhUsage
import learnharness.contracts.LhUserMessage
import learnharness.contracts.LhUserText
import learnharness.contracts.Phase3
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatStreamHandle
import learnharness.providers.openai.ChatTransport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The question-answer seam against hand-built rows, messages and a real
 * [SessionController] over in-memory doubles. No mocking library: the fakes
 * are the production interfaces.
 */
class QuestionAnswerTest {
    private lateinit var dispatcher: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope
    private var messageSeq = 0

    @Before
    fun setUp() {
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
        messageSeq = 0
    }

    @After
    fun tearDown() {
        scope.cancel()
        dispatcher.close()
    }

    // ─── derivation from transcript rows ────────────────────────────────

    @Test
    fun pendingQuestionInReadsAnUnresolvedQuestionRow() {
        val rows = listOf(questionRow(arguments = quizArgs().toString()))

        val pending = pendingQuestionIn(rows)

        assertNotNull(pending)
        assertEquals("What is 2 + 2?", pending!!.question)
        assertEquals(QuestionKind.QUIZ, pending.kind)
        assertEquals("call-row", pending.toolCallId)
        assertEquals(listOf("Four", "Five"), pending.options.map { it.label })
        assertEquals("Check", pending.label)
    }

    @Test
    fun pendingQuestionInIgnoresAResolvedQuestionRow() {
        assertNull(pendingQuestionIn(listOf(questionRow(output = """{"kind":"quiz"}"""))))
    }

    @Test
    fun pendingQuestionInNeverRevivesAnOlderRow() {
        val rows = listOf(questionRow(id = "old"), questionRow(id = "new", output = "answered"))

        assertNull(pendingQuestionIn(rows))
    }

    @Test
    fun pendingQuestionInIgnoresNonQuestionTools() {
        val rows = listOf(TranscriptRow.ToolResult(id = "t1", toolName = "read", input = """{"path":"a"}"""))

        assertNull(pendingQuestionIn(rows))
    }

    @Test
    fun pendingQuestionInFallsBackToTheHeadlineWhenThePayloadIsUnreadable() {
        val rows = listOf(questionRow(arguments = "not json", headline = "Explain what a monad is"))

        assertEquals("Explain what a monad is", pendingQuestionIn(rows)?.question)
    }

    @Test
    fun pendingQuestionInKeepsAskOptionsAndMultiSelect() {
        val ask = buildJsonObject {
            put("question", "Which shapes?")
            put("multiSelect", true)
            put(
                "options",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("label", "Circle")
                            put("description", "Round and soft")
                        },
                    )
                    add(buildJsonObject { put("label", "Square") })
                },
            )
        }

        val pending = pendingQuestionIn(listOf(questionRow(tool = "ask_user_question", arguments = ask.toString())))

        assertEquals(QuestionKind.ASK, pending?.kind)
        assertTrue(pending!!.multiSelect)
        assertEquals("Round and soft", pending.options.first().description)
        assertEquals("Question", pending.label)
    }

    // ─── derivation from contract messages ─────────────────────────────

    @Test
    fun pendingQuestionOfReadsTheNewestAssistantQuestion() {
        val messages = listOf(
            userMessage("Hi"),
            assistantMessage(toolCall(arguments = quizArgs())),
        )

        val pending = pendingQuestionOf(messages)

        assertNotNull(pending)
        assertEquals("call_1", pending!!.toolCallId)
        assertEquals("quiz", pending.tool)
        assertEquals(QuestionKind.QUIZ, pending.kind)
    }

    @Test
    fun pendingQuestionOfIgnoresAnsweredCalls() {
        val messages = listOf(
            assistantMessage(toolCall(arguments = quizArgs())),
            toolResult(callId = "call_1"),
        )

        assertNull(pendingQuestionOf(messages))
    }

    @Test
    fun pendingQuestionOfIgnoresFailedGenerations() {
        assertNull(pendingQuestionOf(listOf(assistantMessage(toolCall(arguments = quizArgs()), stopReason = "error"))))
    }

    @Test
    fun pendingQuestionOfNeverRevivesAnOlderCall() {
        val messages = listOf(
            assistantMessage(toolCall(arguments = quizArgs())),
            assistantMessage(LhTextBlock("Done."), stopReason = "stop"),
        )

        assertNull(pendingQuestionOf(messages))
    }

    @Test
    fun pendingQuestionOfSkipsAMalformedSibling() {
        val messages = listOf(
            assistantMessage(
                toolCall(id = "bad", arguments = JsonPrimitive("not an object")),
                toolCall(id = "good", arguments = quizArgs()),
            ),
        )

        assertEquals("good", pendingQuestionOf(messages)?.toolCallId)
    }

    @Test
    fun pendingQuestionOfReadsStringEncodedOptions() {
        val encoded = buildJsonObject {
            put("question", "Pick one")
            put("options", quizArgs()["options"].toString())
            put("correctAnswer", "4")
        }

        val pending = pendingQuestionOf(listOf(assistantMessage(toolCall(arguments = encoded))))

        assertEquals(listOf("Four", "Five"), pending?.options?.map { it.label })
    }

    @Test
    fun pendingQuestionOfDropsQuizOptionDescriptions() {
        val quiz = buildJsonObject {
            put("question", "Pick one")
            put(
                "options",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("label", "A")
                            put("description", "telegraphs correctness")
                        },
                    )
                    add(buildJsonObject { put("label", "B") })
                },
            )
            put("correctAnswer", "A")
        }

        assertNull(pendingQuestionOf(listOf(assistantMessage(toolCall(arguments = quiz))))!!.options.first().description)
    }

    @Test
    fun aPredictQuizLabelsItselfAPrediction() {
        val args = buildJsonObject {
            put("question", "What comes next?")
            put(
                "options",
                buildJsonArray {
                    add(buildJsonObject { put("label", "A") })
                    add(buildJsonObject { put("label", "B") })
                },
            )
            put("correctAnswer", "A")
            put("type", "predict")
        }

        assertEquals("Prediction", pendingQuestionOf(listOf(assistantMessage(toolCall(arguments = args))))?.label)
    }

    @Test
    fun anExplainQuestionIsTextMode() {
        val args = buildJsonObject {
            put("question", "Why is the sky blue?")
            put("correctAnswer", "Rayleigh scattering.")
        }

        val pending = pendingQuestionOf(listOf(assistantMessage(toolCall(name = "explain", arguments = args))))

        assertEquals(QuestionKind.EXPLAIN, pending?.kind)
        assertTrue(pending!!.options.isEmpty())
        assertEquals("Explain", pending.label)
    }

    // ─── formatting the learner message ────────────────────────────────

    @Test
    fun formatOptionsUsesTheLabelsInDisplayOrder() {
        val options = listOf(QuestionOption("  Four ", "4"), QuestionOption("Five", "5"))

        assertEquals("Four, Five", formatOptions(options))
        assertNull(formatOptions(emptyList()))
    }

    @Test
    fun formatAnswerPrefersTheChosenOptions() {
        assertEquals("Four", formatAnswer(listOf(QuestionOption("Four", "4")), "  typed  "))
    }

    @Test
    fun formatAnswerTrimsFreeText() {
        assertEquals("my answer", formatAnswer(emptyList(), "  my answer  "))
        assertNull(formatAnswer(emptyList(), "   "))
    }

    @Test
    fun answerMessageNoOpsWithoutAPendingQuestion() {
        assertNull(answerMessage("text", pending = false, streaming = false))
    }

    @Test
    fun answerMessageNoOpsWhileATurnStreams() {
        assertNull(answerMessage("text", pending = true, streaming = true))
    }

    @Test
    fun answerMessageNoOpsOnABlankDraft() {
        assertNull(answerMessage("   ", pending = true, streaming = false))
    }

    @Test
    fun answerMessageTrimsTheAnswer() {
        assertEquals("text", answerMessage("  text  ", pending = true, streaming = false))
    }

    // ─── the controller seam ───────────────────────────────────────────

    @Test
    fun answerPendingQuestionNoOpsWhenNothingIsPending() = runBlocking {
        val store = FakeChatStore()
        val transport = EmptyTransport()
        val controller = controller(store, transport = transport)
        controller.createChat(ChatKind.TEACH)
        controller.activeChatId.await { it != null }

        controller.answerPendingQuestion("ignored")
        // Drain the controller's dispatcher: a launched turn would be visible now.
        withContext(dispatcher) { }

        assertEquals(0, transport.opens)
        assertTrue(store.records.values.single().messages.isEmpty())
    }

    @Test
    fun answerPendingQuestionSendsTheTrimmedAnswerWhenPending() = runBlocking {
        val store = FakeChatStore().apply { pendingQuestion = true }
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val controller = controller(store, auth)
        controller.createChat(ChatKind.TEACH)
        val chatId = controller.activeChatId.await { it != null }!!
        controller.listState.await { state ->
            state.sessions?.any { it.id == chatId && it.pendingQuestion } == true
        }

        controller.answerPendingQuestion("  42  ")

        controller.activeChat.await { state ->
            !state.composer.busy && state.rows.any { it is TranscriptRow.User }
        }
        val learner = store.records.values.single().messages.map(::decode)
            .filterIsInstance<LhUserMessage>()
            .single()
        assertEquals("42", SessionTranscript.userText(learner.content))
    }

    @Test
    fun answerPendingQuestionNoOpsWhileATurnRuns() = runBlocking {
        val store = FakeChatStore().apply { pendingQuestion = true }
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val controller = controller(store, auth, BlockingTransport(started, release))
        controller.createChat(ChatKind.TEACH)
        val chatId = controller.activeChatId.await { it != null }!!
        controller.listState.await { state ->
            state.sessions?.any { it.id == chatId && it.pendingQuestion } == true
        }

        controller.send("first")
        assertTrue(started.await(5, TimeUnit.SECONDS))
        controller.answerPendingQuestion("second")
        release.countDown()

        controller.activeChat.await { state -> !state.composer.busy }
        val learnerTexts = store.records.values.single().messages.map(::decode)
            .filterIsInstance<LhUserMessage>()
            .map { SessionTranscript.userText(it.content) }
        assertEquals(listOf("first"), learnerTexts)
    }

    // ─── hand-built rows, messages and JSON ────────────────────────────

    private fun questionRow(
        id: String = "call-row",
        tool: String = "quiz",
        arguments: String? = quizArgs().toString(),
        headline: String = "",
        running: Boolean = false,
        output: String? = null,
        error: String? = null,
    ): TranscriptRow.ToolResult = TranscriptRow.ToolResult(
        id = id,
        toolName = tool,
        headline = headline,
        input = arguments,
        output = output,
        error = error,
        running = running,
    )

    private fun userMessage(text: String): LhUserMessage =
        LhUserMessage(id = "user_1", content = LhUserText(text), timestamp = 0L)

    private fun assistantMessage(
        vararg blocks: LhContentBlock,
        stopReason: String = "tool_calls",
    ): LhAssistantMessage = LhAssistantMessage(
        id = "assistant_1",
        content = blocks.toList(),
        api = "openai-completions",
        provider = "openai",
        model = "test-model",
        usage = LhUsage(0L, 0L, 0L, 0L, 0L, LhCost(0.0, 0.0, 0.0, 0.0, 0.0)),
        stopReason = stopReason,
        timestamp = 0L,
    )

    private fun toolCall(
        id: String = "call_1",
        name: String = "quiz",
        arguments: Any?,
    ): LhToolCallBlock = LhToolCallBlock(id = id, name = name, arguments = arguments)

    private fun toolResult(callId: String, name: String = "quiz"): LhToolResultMessage =
        LhToolResultMessage(id = "result_1", toolCallId = callId, toolName = name, isError = false, timestamp = 0L)

    private fun quizArgs(question: String = "What is 2 + 2?"): JsonObject = buildJsonObject {
        put("question", question)
        put(
            "options",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("label", "Four")
                        put("value", "4")
                    },
                )
                add(
                    buildJsonObject {
                        put("label", "Five")
                        put("value", "5")
                    },
                )
            },
        )
        put("correctAnswer", "4")
        put("explanation", "Two pairs make four.")
    }

    // ─── controller doubles ────────────────────────────────────────────

    private fun controller(
        store: FakeChatStore,
        auth: AuthStore = FakeAuthStore(),
        transport: ChatTransport = EmptyTransport(),
    ): SessionController = SessionController(
        chatStore = store,
        summaries = { store.summaries() },
        authStore = auth,
        transport = transport,
        defaultModel = "test-model",
        scope = scope,
        now = { FakeChatStore.BASE_MILLIS },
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

        @Volatile
        var pendingQuestion: Boolean = false

        private var seq = 0
        private var clock = 0L

        override suspend fun createChat(title: String, kind: ChatKind): ChatRecord {
            val at = Instant.ofEpochMilli(BASE_MILLIS + clock++).toString()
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
                updatedAt = Instant.ofEpochMilli(BASE_MILLIS + clock++).toString(),
            )
        }

        fun summaries(): List<ChatSummary> = records.values.map { record ->
            ChatSummary(
                id = record.id,
                title = record.title,
                createdAt = record.createdAt,
                updatedAt = record.updatedAt,
                kind = record.kind,
                messageCount = record.messages.size,
                phase = Phase3.PROBE,
                pendingQuestion = pendingQuestion,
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
            throw UnsupportedOperationException("not needed by the question tests")

        companion object {
            const val BASE_MILLIS = 1_700_000_000_000L
        }
    }

    /** Ends the stream at once: a turn that settles with an empty reply. */
    private class EmptyTransport : ChatTransport {
        var opens = 0
            private set

        override fun open(request: ChatCompletionRequest, apiKey: String): ChatStreamHandle {
            opens++
            return object : ChatStreamHandle {
                override val lines: Sequence<String> = emptySequence()

                override fun close() = Unit
            }
        }
    }

    /** Holds the turn open between [started] and [release], so a test can
     *  observe the controller while a turn is genuinely running. */
    private class BlockingTransport(
        private val started: CountDownLatch,
        private val release: CountDownLatch,
    ) : ChatTransport {
        override fun open(request: ChatCompletionRequest, apiKey: String): ChatStreamHandle {
            started.countDown()
            release.await()
            return object : ChatStreamHandle {
                override val lines: Sequence<String> = emptySequence()

                override fun close() = Unit
            }
        }
    }
}
