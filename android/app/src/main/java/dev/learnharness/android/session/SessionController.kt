package dev.learnharness.android.session

import com.learnharness.android.ui.model.ChatError
import com.learnharness.android.ui.model.ChatScreenState
import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.SessionListItem
import com.learnharness.android.ui.model.SessionListState
import com.learnharness.android.ui.model.SessionPhase
import com.learnharness.android.ui.model.StreamingState
import com.learnharness.android.ui.model.TranscriptRow
import dev.learnharness.core.ports.AuthStore
import dev.learnharness.core.ports.ChatRecord
import dev.learnharness.core.ports.ChatStore
import dev.learnharness.core.ports.RawJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSummary
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhUserMessage
import learnharness.contracts.Phase3
import learnharness.providers.events.ProviderStreamEvent
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatTransport
import learnharness.providers.openai.OpenAiChatClient
import java.util.UUID

/**
 * The session-list read the controller needs. `ChatStore` does not declare
 * `listChats` yet (the port file belongs to another change), so the controller
 * takes the read as its own seam; `RoomChatStore::listChats` satisfies it in
 * production and an in-memory fake satisfies it in tests.
 */
typealias ChatSummarySource = suspend () -> List<ChatSummary>

/** Whether the provider key the controller needs is available right now. */
enum class ProviderKeyState { UNKNOWN, CONFIGURED, NOT_CONFIGURED }

/** The auth var the OpenAI-compatible client reads (src/core/auth-keys.ts:132). */
const val DEFAULT_API_KEY_NAME: String = "OPENAI_API_KEY"

const val NOT_CONFIGURED_MESSAGE: String = "Not configured: add an API key in Settings."

/**
 * The session layer between the Room store and the Compose screens.
 *
 * It owns the session-list state and one [ChatScreenState] per chat, and it is
 * the only writer of chat messages in this round: a send appends the learner
 * message, streams the provider reply through [OpenAiChatClient], and settles
 * the turn into the record with `saveMessages`. Stored messages are carried as
 * their exact [RawJson] text; only new messages are encoded.
 *
 * All work runs on [scope]; the public mutators return immediately. The
 * controller's maps are confined to that scope's dispatcher, so callers pass a
 * single-threaded scope: the UI main thread in production (the default), one
 * dispatcher thread in tests. Store and provider work hops to IO inside its own
 * layer.
 */
class SessionController(
    private val chatStore: ChatStore,
    private val summaries: ChatSummarySource,
    private val authStore: AuthStore,
    private val transport: ChatTransport,
    /** Model used when the chat record carries no per-chat model setting. */
    private val defaultModel: String,
    private val apiKeyName: String = DEFAULT_API_KEY_NAME,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val now: () -> Long = System::currentTimeMillis,
    private val newMessageId: () -> String = { "msg_${UUID.randomUUID().toString().take(12)}" },
) {
    private val client = OpenAiChatClient(transport)

    private val _listState = MutableStateFlow(SessionListState())
    val listState: StateFlow<SessionListState> = _listState.asStateFlow()

    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    private val _activeChat = MutableStateFlow(ChatScreenState())
    val activeChat: StateFlow<ChatScreenState> = _activeChat.asStateFlow()

    private val _keyState = MutableStateFlow(ProviderKeyState.UNKNOWN)
    val keyState: StateFlow<ProviderKeyState> = _keyState.asStateFlow()

    private val chatStates = mutableMapOf<String, MutableStateFlow<ChatScreenState>>()
    private val sessions = mutableMapOf<String, ChatSession>()
    private val jobs = mutableMapOf<String, Job>()
    private val lastUserTexts = mutableMapOf<String, String>()

    /** One open record: exact stored messages plus their display projection. */
    private class ChatSession(val record: ChatRecord, val raw: MutableList<RawJson>) {
        var rows: List<TranscriptRow> = emptyList()
        var phase: SessionPhase = SessionPhase.PROBE
    }

    /** The state of one chat, created on first use. */
    fun chatState(chatId: String): StateFlow<ChatScreenState> =
        chatStates.getOrPut(chatId) { MutableStateFlow(ChatScreenState()) }.asStateFlow()

    // ─── session list ───────────────────────────────────────────────────

    /** Reads the session list into [listState]. */
    fun load() {
        scope.launch { refreshList() }
    }

    /** The list read itself; also called after every settled turn. */
    suspend fun refreshList() {
        try {
            val items = summaries().map(::listItem)
            _listState.update { it.copy(sessions = items, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _listState.update {
                it.copy(sessions = it.sessions ?: emptyList(), error = e.message ?: LIST_FAILED_MESSAGE)
            }
        }
    }

    fun setQuery(query: String) {
        _listState.update { it.copy(query = query) }
    }

    fun setKindFilter(filter: SessionKindFilter) {
        _listState.update { it.copy(kindFilter = filter) }
    }

    // ─── chats ─────────────────────────────────────────────────────────

    /** Creates a session of [kind] and opens it. */
    fun createChat(kind: ChatKind) {
        scope.launch {
            try {
                val record = chatStore.createChat(NEW_CHAT_TITLE, kind)
                val session = ChatSession(record, record.messages.toMutableList())
                sessions[record.id] = session
                renderSaved(record.id, session)
                activate(record.id)
                refreshList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _listState.update { it.copy(error = e.message ?: CREATE_FAILED_MESSAGE) }
            }
        }
    }

    /** Makes [id] the open chat and loads it from the store when needed. */
    fun openChat(id: String) {
        activate(id)
        if (jobs[id]?.isActive == true) return
        scope.launch {
            try {
                loadSession(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateChat(id) {
                    it.copy(error = ChatError(e.message ?: READ_FAILED_MESSAGE, retryable = false))
                }
            }
        }
    }

    private fun activate(id: String) {
        _activeChatId.value = id
        _listState.update { it.copy(activeSessionId = id) }
        _activeChat.value = chatStates.getOrPut(id) { MutableStateFlow(ChatScreenState()) }.value
    }

    private suspend fun loadSession(chatId: String): ChatSession? {
        val record = chatStore.getChat(chatId)
        if (record == null) {
            updateChat(chatId) {
                it.copy(error = ChatError(SESSION_NOT_FOUND_MESSAGE, retryable = false))
            }
            return null
        }
        val session = ChatSession(record, record.messages.toMutableList())
        sessions[chatId] = session
        renderSaved(chatId, session)
        return session
    }

    // ─── turns ─────────────────────────────────────────────────────────

    /** Appends [text] as a learner message and streams the reply. */
    fun send(text: String) {
        val chatId = _activeChatId.value ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (jobs[chatId]?.isActive == true) return
        lastUserTexts[chatId] = trimmed
        updateChat(chatId) { it.copy(composer = it.composer.copy(value = "")) }
        launchTurn(chatId, trimmed, appendUser = true)
    }

    /** Re-runs the last learner text; the message is only re-appended when it
     *  never reached the record (a send refused for a missing key). */
    fun retry() {
        val chatId = _activeChatId.value ?: return
        val text = lastUserTexts[chatId] ?: return
        if (jobs[chatId]?.isActive == true) return
        val appended = sessions[chatId]?.let(::lastUserText) == text
        launchTurn(chatId, text, appendUser = !appended)
    }

    /** Cancels the running turn; its partial reply is still settled. */
    fun stop() {
        val chatId = _activeChatId.value ?: return
        jobs[chatId]?.cancel()
    }

    fun updateComposer(value: String) {
        val chatId = _activeChatId.value ?: return
        updateChat(chatId) { it.copy(composer = it.composer.copy(value = value)) }
    }

    private fun launchTurn(chatId: String, text: String, appendUser: Boolean) {
        val job = scope.launch {
            val self = currentCoroutineContext()[Job]
            updateChat(chatId) {
                it.copy(
                    error = null,
                    streaming = StreamingState(),
                    composer = it.composer.copy(busy = true),
                )
            }
            try {
                runTurn(chatId, text, appendUser)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateChat(chatId) {
                    it.copy(
                        error = ChatError(e.message ?: TURN_FAILED_MESSAGE, retryable = true),
                        streaming = null,
                    )
                }
            } finally {
                if (jobs[chatId] === self) jobs.remove(chatId)
                updateChat(chatId) { it.copy(composer = it.composer.copy(busy = false)) }
            }
        }
        jobs[chatId] = job
    }

    private suspend fun runTurn(chatId: String, text: String, appendUser: Boolean) {
        val session = sessions[chatId] ?: loadSession(chatId) ?: return
        val apiKey = readApiKey()
        if (apiKey == null) {
            _keyState.value = ProviderKeyState.NOT_CONFIGURED
            updateChat(chatId) {
                it.copy(
                    error = ChatError(NOT_CONFIGURED_MESSAGE, retryable = true),
                    streaming = null,
                    composer = it.composer.copy(busy = false),
                )
            }
            return
        }
        _keyState.value = ProviderKeyState.CONFIGURED

        if (appendUser) {
            session.raw += SessionMessageCodec.encode(SessionMessageCodec.user(newMessageId(), text, now()))
            chatStore.saveMessages(chatId, session.raw.toList())
            renderSaved(chatId, session)
        }

        val requestModel = session.record.settings?.model?.id?.takeIf { it.isNotBlank() } ?: defaultModel
        val request = ChatCompletionRequest(
            model = requestModel,
            messages = SessionMessageCodec.requestMessages(session.raw),
        )

        val reply = StringBuilder()
        val calls = sortedMapOf<Int, ToolCallAccumulator>()
        val liveId = newMessageId()
        var responseModel = requestModel
        var stopReason = "stop"
        var failure: String? = null

        try {
            client.stream(request, apiKey).collect { event ->
                when (event) {
                    is ProviderStreamEvent.Started ->
                        event.model?.takeIf { it.isNotBlank() }?.let { responseModel = it }
                    is ProviderStreamEvent.TextDelta -> {
                        reply.append(event.text)
                        publishLive(chatId, session, liveId, reply, calls, responseModel)
                    }
                    is ProviderStreamEvent.ToolCallStarted -> {
                        val call = calls.getOrPut(event.index) { ToolCallAccumulator() }
                        event.callId?.let { call.id = it }
                        event.name?.let { call.name = it }
                        publishLive(chatId, session, liveId, reply, calls, responseModel)
                    }
                    is ProviderStreamEvent.ToolCallArgumentsDelta ->
                        calls.getOrPut(event.index) { ToolCallAccumulator() }.arguments.append(event.fragment)
                    is ProviderStreamEvent.Finished -> stopReason = event.reason.wire
                    is ProviderStreamEvent.Failed -> {
                        failure = event.message
                        stopReason = "error"
                    }
                    ProviderStreamEvent.Done -> Unit
                }
            }
            settleTurn(chatId, session, liveId, reply, calls, responseModel, stopReason, failure)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                settleTurn(chatId, session, liveId, reply, calls, responseModel, "aborted", error = null)
            }
            throw e
        } catch (e: Exception) {
            settleTurn(
                chatId, session, liveId, reply, calls, responseModel,
                "error", e.message ?: TURN_FAILED_MESSAGE,
            )
        }
    }

    /** Writes the finished reply into the record and clears the live cue. */
    private suspend fun settleTurn(
        chatId: String,
        session: ChatSession,
        liveId: String,
        reply: StringBuilder,
        calls: Map<Int, ToolCallAccumulator>,
        model: String,
        stopReason: String,
        error: String?,
    ) {
        val assistant = SessionMessageCodec.assistant(
            id = liveId,
            text = reply.toString(),
            toolCalls = calls.map { (index, call) -> call.toBlock(index) },
            model = model,
            stopReason = stopReason,
            timestamp = now(),
            errorMessage = error,
        )
        if (assistant.content.isNotEmpty()) {
            session.raw += SessionMessageCodec.encode(assistant)
            chatStore.saveMessages(chatId, session.raw.toList())
        }
        renderSaved(chatId, session)
        updateChat(chatId) {
            it.copy(
                streaming = null,
                error = error?.let { message -> ChatError(message, retryable = true) },
            )
        }
        refreshList()
    }

    private fun publishLive(
        chatId: String,
        session: ChatSession,
        liveId: String,
        reply: StringBuilder,
        calls: Map<Int, ToolCallAccumulator>,
        model: String,
    ) {
        val live = SessionMessageCodec.assistant(
            id = liveId,
            text = reply.toString(),
            toolCalls = calls.map { (index, call) -> call.toBlock(index) },
            model = model,
            stopReason = "pending",
            timestamp = now(),
        )
        updateChat(chatId) {
            it.copy(
                rows = session.rows + SessionTranscript.liveAssistantRow(live),
                streaming = StreamingState(),
            )
        }
    }

    // ─── helpers ───────────────────────────────────────────────────────

    private fun renderSaved(chatId: String, session: ChatSession) {
        val messages = SessionMessageCodec.decodeAll(session.raw)
        session.rows = SessionTranscript.rows(messages)
        session.phase = SessionTranscript.phase(messages)
        updateChat(chatId) {
            it.copy(title = session.record.title, kind = SessionKind.fromWire(session.record.kind.wire), phase = session.phase, rows = session.rows)
        }
    }

    private fun lastUserText(session: ChatSession): String? =
        SessionMessageCodec.decodeAll(session.raw)
            .lastOrNull { it is LhUserMessage }
            ?.let { SessionTranscript.userText((it as LhUserMessage).content) }

    private fun updateChat(chatId: String, transform: (ChatScreenState) -> ChatScreenState) {
        val flow = chatStates.getOrPut(chatId) { MutableStateFlow(ChatScreenState()) }
        val next = transform(flow.value)
        flow.value = next
        if (_activeChatId.value == chatId) _activeChat.value = next
    }

    private fun listItem(summary: ChatSummary): SessionListItem = SessionListItem(
        id = summary.id,
        title = summary.title,
        updatedAt = summary.updatedAt,
        kind = SessionKind.fromWire(summary.kind.wire),
        phase = sessionPhase(summary.phase),
        messageCount = summary.messageCount,
        pendingQuestion = summary.pendingQuestion,
        pendingProblem = summary.pendingProblem,
        busy = jobs[summary.id]?.isActive == true,
        compacting = false,
    )

    private fun sessionPhase(phase: Phase3): SessionPhase = when (phase) {
        Phase3.PROBE -> SessionPhase.PROBE
        Phase3.PLAN -> SessionPhase.PLAN
        Phase3.TEACH -> SessionPhase.TEACH
    }

    /** The key, or null when absent or unreadable. Never throws. */
    private suspend fun readApiKey(): String? = try {
        authStore.authVars()[apiKeyName]?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Tool-call fragments arrive across chunks; one accumulator per index. */
    private class ToolCallAccumulator {
        var id: String? = null
        var name: String? = null
        val arguments = StringBuilder()

        fun toBlock(index: Int): LhToolCallBlock {
            val raw = arguments.toString()
            val parsed = raw.takeIf { it.isNotEmpty() }
                ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            return LhToolCallBlock(
                id = id ?: "call_$index",
                name = name ?: "unknown",
                arguments = parsed ?: raw.takeIf { it.isNotEmpty() },
                argumentsError = if (raw.isNotEmpty() && parsed == null) "invalid JSON arguments" else null,
            )
        }
    }

    private companion object {
        const val NEW_CHAT_TITLE = "Untitled session"
        const val SESSION_NOT_FOUND_MESSAGE = "Session not found."
        const val LIST_FAILED_MESSAGE = "Could not read sessions."
        const val CREATE_FAILED_MESSAGE = "Could not create the session."
        const val READ_FAILED_MESSAGE = "Could not read the session."
        const val TURN_FAILED_MESSAGE = "The turn failed."
    }
}
