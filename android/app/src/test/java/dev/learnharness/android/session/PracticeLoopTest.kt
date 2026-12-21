package dev.learnharness.android.session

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
import org.junit.Assert.assertFalse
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
 * The practice loop against hand-built rows, messages and a real
 * [SessionController] over in-memory doubles. No mocking library: the fakes
 * are the production interfaces.
 */
class PracticeLoopTest {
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
    fun aCleanPoseBecomesThePendingProblem() {
        val tail = practiceTail(listOf(poseRow()), SessionKind.PRACTICE)

        val pending = tail.pending
        assertNotNull(pending)
        assertEquals("pose_1", pending!!.problemId)
        assertEquals("Show that the sum of two evens is even.", pending.statement)
        assertEquals("recall", pending.mode)
        assertEquals(listOf("prop_1"), pending.targets)
        assertTrue(tail.posed)
        assertNull(tail.concluded)
        assertFalse(tail.nextProblemReady)
    }

    @Test
    fun aPoseWithoutReadableArgumentsFallsBackToTheHeadline() {
        val tail = practiceTail(
            listOf(poseRow(input = "not json", headline = "Show that 2 + 2 = 4.")),
            SessionKind.PRACTICE,
        )

        assertEquals("Show that 2 + 2 = 4.", tail.pending?.statement)
    }

    @Test
    fun anErroredPoseNeverActivates() {
        val tail = practiceTail(
            listOf(poseRow(output = null, error = "invalid target")),
            SessionKind.PRACTICE,
        )

        assertNull(tail.pending)
        assertFalse(tail.posed)
    }

    @Test
    fun anUnresolvedPoseNeverActivates() {
        val tail = practiceTail(
            listOf(poseRow(output = null)),
            SessionKind.PRACTICE,
        )

        assertNull(tail.pending)
        assertFalse(tail.posed)
    }

    @Test
    fun aCleanConcludeEndsTheProblemAndJoinsTheReveal() {
        val tail = practiceTail(
            listOf(poseRow(), concludeRow()),
            SessionKind.PRACTICE,
        )

        assertNull(tail.pending)
        assertTrue(tail.posed)
        assertTrue(tail.nextProblemReady)
        val concluded = tail.concluded
        assertNotNull(concluded)
        assertEquals("pose_1", concluded!!.problemId)
        assertEquals("solved", concluded.outcome)
        assertEquals("All three ingredients correct.", concluded.verdict)
        assertEquals("2a + 2b = 2(a + b).", concluded.modelSolution)
    }

    @Test
    fun aFailedConcludeKeepsTheProblemWaiting() {
        val tail = practiceTail(
            listOf(poseRow(), concludeRow(output = null, error = "the turn failed")),
            SessionKind.PRACTICE,
        )

        assertEquals("pose_1", tail.pending?.problemId)
        assertNull(tail.concluded)
        assertFalse(tail.nextProblemReady)
    }

    @Test
    fun aRejectedNewerPoseLeavesThePriorProblemWaiting() {
        val tail = practiceTail(
            listOf(poseRow(id = "pose_1"), poseRow(id = "pose_2", output = null, error = "a problem is already active")),
            SessionKind.PRACTICE,
        )

        assertEquals("pose_1", tail.pending?.problemId)
    }

    @Test
    fun aNewProblemAfterAConclusionWaitsAgain() {
        val tail = practiceTail(
            listOf(poseRow(id = "pose_1"), concludeRow(), poseRow(id = "pose_2", statement = "Next one.")),
            SessionKind.PRACTICE,
        )

        assertEquals("pose_2", tail.pending?.problemId)
        assertEquals("Next one.", tail.pending?.statement)
        assertNull(tail.concluded)
    }

    @Test
    fun teachChatsNeverCarryAPracticeProblem() {
        val rows = listOf(poseRow(), concludeRow())

        val tail = practiceTail(rows, SessionKind.TEACH)

        assertNull(tail.pending)
        assertNull(tail.concluded)
        assertFalse(tail.posed)
        assertNull(pendingPracticeProblem(rows, SessionKind.TEACH))
    }

    @Test
    fun aDismissedConclusionKeepsItsOneLineRegister() {
        val tail = practiceTail(
            listOf(poseRow(), concludeRow(outcome = "dismissed", verdict = "")),
            SessionKind.PRACTICE,
        )

        assertEquals("dismissed", tail.concluded?.outcome)
        assertNull("a blank verdict is no verdict", tail.concluded?.verdict)
        assertTrue(tail.nextProblemReady)
    }

    // ─── the next-problem message and gate ──────────────────────────────

    @Test
    fun theNextProblemMessageIsTheDesktopSignal() {
        assertEquals(NEXT_PROBLEM_TEXT, formatNextProblemMessage())
        assertTrue(formatNextProblemMessage().startsWith("[NEXT PROBLEM]"))
    }

    @Test
    fun thePauseGateAcceptsOnlyThePracticePause() {
        val pause = practiceTail(listOf(poseRow(), concludeRow()), SessionKind.PRACTICE)

        assertTrue(nextProblemAllowed(SessionKind.PRACTICE, pause, questionPending = false, streaming = false))
        assertFalse(
            "teach chats have no practice pause",
            nextProblemAllowed(SessionKind.TEACH, pause, questionPending = false, streaming = false),
        )
        assertFalse(
            "a waiting question owns the dock",
            nextProblemAllowed(SessionKind.PRACTICE, pause, questionPending = true, streaming = false),
        )
        assertFalse(
            "a running turn disables the move-on",
            nextProblemAllowed(SessionKind.PRACTICE, pause, questionPending = false, streaming = true),
        )
    }

    @Test
    fun thePauseGateRejectsAFreshSessionAndAnActiveProblem() {
        assertFalse(
            "nothing posed yet: the opening turn is owed",
            nextProblemAllowed(SessionKind.PRACTICE, PracticeTail(), questionPending = false, streaming = false),
        )
        val active = practiceTail(listOf(poseRow()), SessionKind.PRACTICE)
        assertFalse(
            "a pending problem owns the dock",
            nextProblemAllowed(SessionKind.PRACTICE, active, questionPending = false, streaming = false),
        )
    }

    // ─── the controller seam ───────────────────────────────────────────

    @Test
    fun requestNextProblemNoOpsOutsidePractice() = runBlocking {
        val store = FakeChatStore().apply {
            seed("chat_teach", ChatKind.TEACH, practiceMessages())
        }
        val transport = EmptyTransport()
        val controller = controller(store, transport = transport)
        controller.load()
        controller.listState.await { it.sessions?.any { row -> row.id == "chat_teach" } == true }
        controller.openChat("chat_teach")
        controller.activeChat.await { it.rows.isNotEmpty() }

        controller.requestNextProblem()
        withContext(dispatcher) { }

        assertEquals(0, transport.opens)
        assertTrue(store.records.getValue("chat_teach").messages.none(::isLearnerSend))
    }

    @Test
    fun requestNextProblemNoOpsMidProblem() = runBlocking {
        val store = FakeChatStore().apply {
            seed("chat_practice", ChatKind.PRACTICE, poseMessage())
        }
        val transport = EmptyTransport()
        val controller = controller(store, transport = transport)
        controller.load()
        controller.listState.await { it.sessions?.any { row -> row.id == "chat_practice" } == true }
        controller.openChat("chat_practice")
        controller.activeChat.await { state -> state.rows.any { it is TranscriptRow.ToolResult } }

        controller.requestNextProblem()
        withContext(dispatcher) { }

        assertEquals(0, transport.opens)
    }

    @Test
    fun requestNextProblemNoOpsWhenNoProblemWasEverPosed() = runBlocking {
        val store = FakeChatStore().apply {
            seed("chat_practice", ChatKind.PRACTICE, emptyList())
        }
        val transport = EmptyTransport()
        val controller = controller(store, transport = transport)
        controller.load()
        controller.listState.await { it.sessions?.any { row -> row.id == "chat_practice" } == true }
        controller.openChat("chat_practice")

        controller.requestNextProblem()
        withContext(dispatcher) { }

        assertEquals(0, transport.opens)
    }

    @Test
    fun requestNextProblemNoOpsWhileATurnRuns() = runBlocking {
        val store = FakeChatStore().apply {
            seed("chat_practice", ChatKind.PRACTICE, practiceMessages())
        }
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val controller = controller(store, auth, BlockingTransport(started, release))
        controller.load()
        controller.listState.await { it.sessions?.any { row -> row.id == "chat_practice" } == true }
        controller.openChat("chat_practice")
        controller.activeChat.await { state -> state.rows.isNotEmpty() }

        controller.send("first")
        assertTrue(started.await(5, TimeUnit.SECONDS))
        controller.requestNextProblem()
        release.countDown()

        controller.activeChat.await { state -> !state.composer.busy }
        val learnerTexts = store.records.getValue("chat_practice").messages.map(::decode)
            .filterIsInstance<LhUserMessage>()
            .map { SessionTranscript.userText(it.content) }
        assertEquals(listOf("first"), learnerTexts)
    }

    @Test
    fun requestNextProblemSendsTheMoveOnMessageInThePause() = runBlocking {
        val store = FakeChatStore().apply {
            seed("chat_practice", ChatKind.PRACTICE, practiceMessages())
        }
        val auth = FakeAuthStore(mutableMapOf("OPENAI_API_KEY" to "sk-test"))
        val transport = EmptyTransport()
        val controller = controller(store, auth, transport)
        controller.load()
        controller.listState.await { it.sessions?.any { row -> row.id == "chat_practice" } == true }
        controller.openChat("chat_practice")
        controller.activeChat.await { state -> state.rows.isNotEmpty() }

        controller.requestNextProblem()

        controller.activeChat.await { state ->
            !state.composer.busy && state.rows.any { it is TranscriptRow.User }
        }
        val learner = store.records.getValue("chat_practice").messages.map(::decode)
            .filterIsInstance<LhUserMessage>()
            .single()
        assertEquals(NEXT_PROBLEM_TEXT, SessionTranscript.userText(learner.content))
        assertEquals(1, transport.opens)
    }

    // ─── hand-built rows ──────────────────────────────────────────────

    private fun poseArgs(
        statement: String = "Show that the sum of two evens is even.",
        modelSolution: String = "2a + 2b = 2(a + b).",
        mode: String = "recall",
        targets: List<String> = listOf("prop_1"),
    ): JsonObject = buildJsonObject {
        put("statement", statement)
        put("mode", mode)
        put("modelSolution", modelSolution)
        put("target", buildJsonArray { targets.forEach { add(JsonPrimitive(it)) } })
    }

    private fun poseRow(
        id: String = "pose_1",
        statement: String = "Show that the sum of two evens is even.",
        input: String? = poseArgs(statement = statement).toString(),
        headline: String = "",
        output: String? = "Problem posed",
        error: String? = null,
        running: Boolean = false,
    ): TranscriptRow.ToolResult = TranscriptRow.ToolResult(
        id = id,
        toolName = PRACTICE_PROBLEM_TOOL,
        headline = headline,
        input = input,
        output = output,
        error = error,
        running = running,
    )

    private fun concludeRow(
        id: String = "conclude_1",
        outcome: String = "solved",
        verdict: String = "All three ingredients correct.",
        output: String? = "Problem concluded",
        error: String? = null,
    ): TranscriptRow.ToolResult = TranscriptRow.ToolResult(
        id = id,
        toolName = PRACTICE_CONCLUDE_TOOL,
        input = buildJsonObject {
            put("outcome", outcome)
            put("verdict", verdict)
        }.toString(),
        output = output,
        error = error,
    )

    // ─── hand-built record messages ──────────────────────────────────

    private fun poseMessage(
        callId: String = "call_pose",
        statement: String = "Show that the sum of two evens is even.",
        modelSolution: String = "2a + 2b = 2(a + b).",
    ): List<LhMessage> = listOf(
        assistantMessage(
            toolCall(
                id = callId,
                name = PRACTICE_PROBLEM_TOOL,
                arguments = poseArgs(statement = statement, modelSolution = modelSolution),
            ),
            id = "assistant_pose",
        ),
        toolResult(id = "result_pose", callId = callId, name = PRACTICE_PROBLEM_TOOL, text = "Problem posed"),
    )

    private fun concludeMessage(
        callId: String = "call_conclude",
        outcome: String = "solved",
    ): List<LhMessage> = listOf(
        assistantMessage(
            toolCall(
                id = callId,
                name = PRACTICE_CONCLUDE_TOOL,
                arguments = buildJsonObject {
                    put("outcome", outcome)
                    put("verdict", "Clean work.")
                },
            ),
            id = "assistant_conclude",
        ),
        toolResult(id = "result_conclude", callId = callId, name = PRACTICE_CONCLUDE_TOOL, text = "Problem concluded"),
    )

    /** A practice transcript that ended in the pause: pose, then conclude. */
    private fun practiceMessages(): List<LhMessage> = poseMessage() + concludeMessage()

    private fun assistantMessage(
        vararg blocks: LhContentBlock,
        id: String = "assistant_1",
        stopReason: String = "tool_calls",
    ): LhAssistantMessage = LhAssistantMessage(
        id = id,
        content = blocks.toList(),
        api = "openai-completions",
        provider = "openai",
        model = "test-model",
        usage = LhUsage(0L, 0L, 0L, 0L, 0L, LhCost(0.0, 0.0, 0.0, 0.0, 0.0)),
        stopReason = stopReason,
        timestamp = 0L,
    )

    private fun toolCall(id: String, name: String, arguments: Any?): LhToolCallBlock =
        LhToolCallBlock(id = id, name = name, arguments = arguments)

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
        timestamp = 0L,
    )

    // ─── controller doubles ──────────────────────────────────────────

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

    private fun isLearnerSend(raw: RawJson): Boolean =
        decode(raw) is LhUserMessage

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

        private var clock = 0L

        fun seed(id: String, kind: ChatKind, messages: List<LhMessage>) {
            val at = Instant.ofEpochMilli(BASE_MILLIS + clock++).toString()
            records[id] = ChatRecord(
                id = id,
                title = id,
                createdAt = at,
                updatedAt = at,
                messages = messages.map(SessionMessageCodec::encode),
                kind = kind,
                version = 2,
            )
        }

        override suspend fun createChat(title: String, kind: ChatKind): ChatRecord {
            val id = "chat_${records.size + 1}"
            val at = Instant.ofEpochMilli(BASE_MILLIS + clock++).toString()
            val record = ChatRecord(id = id, title = title, createdAt = at, updatedAt = at, kind = kind, version = 2)
            records[id] = record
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
            throw UnsupportedOperationException("not needed by the practice tests")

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
