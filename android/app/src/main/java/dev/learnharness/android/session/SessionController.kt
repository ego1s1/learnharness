package dev.learnharness.android.session

import com.learnharness.android.ui.model.AssistantBlock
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSummary
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhUserMessage
import learnharness.contracts.Phase3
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
 * message, drives the turn through [ToolLoop] over [OpenAiChatClient], and
 * settles the loop's new messages into the record with `saveMessages`. Stored
 * messages are carried as their exact [RawJson] text; only new messages are
 * encoded.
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
    /** Env vars tried in order when resolving the turn key. */
    private val apiKeyNames: List<String> = listOf(apiKeyName),
    /** Per-turn transport selected by the env var the key came from. */
    private val transportForEnvVar: (String) -> ChatTransport = { transport },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val now: () -> Long = System::currentTimeMillis,
    private val newMessageId: () -> String = { "msg_${UUID.randomUUID().toString().take(12)}" },
) {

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

    /** Renames a session in the store and patches the list row. */
    fun renameSession(id: String, title: String) {
        scope.launch {
            when (val result = renameSession(chatStore.asSessionActionStore(), id, title)) {
                is SessionActionResult.Renamed -> {
                    _listState.update { state ->
                        state.copy(
                            sessions = state.sessions?.map { item ->
                                if (item.id == id) item.copy(title = result.record.title) else item
                            },
                        )
                    }
                    updateChat(id) { it.copy(title = result.record.title) }
                }
                is SessionActionResult.Rejected ->
                    _listState.update { it.copy(error = result.message) }
                else -> Unit
            }
        }
    }

    /** Deletes a session, its in-memory state, and its list row. */
    fun deleteSession(id: String) {
        scope.launch {
            when (val result = deleteSession(chatStore.asSessionActionStore(), id)) {
                is SessionActionResult.Deleted -> {
                    sessions.remove(id)
                    chatStates.remove(id)
                    if (_activeChatId.value == id) {
                        _activeChatId.value = null
                        _activeChat.value = ChatScreenState()
                    }
                    _listState.update { state ->
                        state.copy(sessions = state.sessions?.filter { it.id != id })
                    }
                }
                is SessionActionResult.Rejected ->
                    _listState.update { it.copy(error = result.message) }
                else -> Unit
            }
        }
    }

    /** Creates a titled session and sends its opening prompt when present. */
    fun createChatWithOpening(title: String, kind: ChatKind, opening: String) {
        scope.launch {
            try {
                val record = chatStore.createChat(title, kind)
                val session = ChatSession(record, record.messages.toMutableList())
                sessions[record.id] = session
                renderSaved(record.id, session)
                activate(record.id)
                refreshList()
                if (opening.isNotBlank()) send(opening)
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
    /** Sends [text] with attached images as one learner message. */
    fun sendWithImages(text: String, images: List<learnharness.contracts.ImageSnapshot>) {
        val chatId = _activeChatId.value ?: return
        if (images.isEmpty()) {
            send(text)
            return
        }
        if (jobs[chatId]?.isActive == true) return
        lastUserTexts[chatId] = text.trim()
        updateChat(chatId) { it.copy(composer = it.composer.copy(value = "")) }
        launchTurn(chatId, text.trim(), appendUser = true, images = images)
    }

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

    private fun launchTurn(chatId: String, text: String, appendUser: Boolean, images: List<learnharness.contracts.ImageSnapshot> = emptyList()) {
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
                runTurn(chatId, text, appendUser, images)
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

    private suspend fun runTurn(chatId: String, text: String, appendUser: Boolean, images: List<learnharness.contracts.ImageSnapshot> = emptyList()) {
        val session = sessions[chatId] ?: loadSession(chatId) ?: return
        val resolvedKey = readApiKey()
        val apiKey = resolvedKey?.first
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
            val message = if (images.isEmpty()) {
                SessionMessageCodec.user(newMessageId(), text, now())
            } else {
                images.forEach { snapshot ->
                    chatStore.saveImageSnapshot(chatId, snapshot.snapshotId(), snapshot.toStorageSnapshot())
                }
                LhUserMessage(
                    id = newMessageId(),
                    content = learnerContentBlocks(text, images),
                    timestamp = now(),
                )
            }
            session.raw += SessionMessageCodec.encode(message)
            chatStore.saveMessages(chatId, session.raw.toList())
            renderSaved(chatId, session)
        }

        val requestModel = session.record.settings?.model?.id?.takeIf { it.isNotBlank() } ?: defaultModel
        val liveId = newMessageId()
        var liveText = ""
        // Calls of the round in flight, keyed by provider index; cleared when
        // the next round's stream starts, like liveText.
        val liveCalls = sortedMapOf<Int, LhToolCallBlock>()
        val client = OpenAiChatClient(transportForEnvVar(resolvedKey!!.second))
        val loop = ToolLoop(
            stream = { request ->
                liveText = ""
                liveCalls.clear()
                client.stream(request, apiKey)
            },
            tools = listOf(listSessionsTool(summaries)),
            onTextDelta = { accumulated ->
                liveText = accumulated
                publishLive(chatId, session, liveId, accumulated, liveCalls.values.toList(), requestModel)
            },
            sessionId = chatId,
            onToolCall = { index, id, name, argumentsSoFar ->
                liveCalls[index] = LhToolCallBlock(
                    id = id ?: "call_$index",
                    name = name ?: UNKNOWN_TOOL_NAME,
                    arguments = argumentsSoFar.takeIf { it.isNotEmpty() },
                )
                publishLive(chatId, session, liveId, liveText, liveCalls.values.toList(), requestModel)
            },
        )

        try {
            val result = loop.run(
                history = SessionMessageCodec.requestMessages(session.raw),
                model = requestModel,
            )
            settleTurn(chatId, session, result)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                settlePartial(chatId, session, liveId, liveText, requestModel)
            }
            throw e
        } catch (e: Exception) {
            settleTurn(
                chatId,
                session,
                ToolLoopResult(emptyList(), "error", e.message ?: TURN_FAILED_MESSAGE),
            )
        }
    }

    /** Appends the loop's new messages to the record once and clears the live cue. */
    private suspend fun settleTurn(chatId: String, session: ChatSession, result: ToolLoopResult) {
        if (result.messages.isNotEmpty()) {
            for (message in result.messages) session.raw += SessionMessageCodec.encode(message)
            chatStore.saveMessages(chatId, session.raw.toList())
        }
        renderSaved(chatId, session)
        updateChat(chatId) {
            it.copy(
                streaming = null,
                error = result.error?.let { message -> ChatError(message, retryable = true) },
            )
        }
        refreshList()
    }

    /** Settles the in-flight round after a stop: its partial text, aborted. */
    private suspend fun settlePartial(
        chatId: String,
        session: ChatSession,
        liveId: String,
        text: String,
        model: String,
    ) {
        if (text.isNotEmpty()) {
            session.raw += SessionMessageCodec.encode(
                SessionMessageCodec.assistant(
                    id = liveId,
                    text = text,
                    toolCalls = emptyList(),
                    model = model,
                    stopReason = "aborted",
                    timestamp = now(),
                ),
            )
            chatStore.saveMessages(chatId, session.raw.toList())
        }
        renderSaved(chatId, session)
        updateChat(chatId) { it.copy(streaming = null, error = null) }
        refreshList()
    }

    /**
     * Publishes the tail of the in-flight round: the assistant text so far
     * plus one line per tool call (name and arguments received so far). The
     * phone's assistant row draws prose and reasoning only, so a live call
     * with no card of its own rides the row as text; the settled record
     * replaces the whole row with the real tool result.
     */
    private fun publishLive(
        chatId: String,
        session: ChatSession,
        liveId: String,
        text: String,
        calls: List<LhToolCallBlock>,
        model: String,
    ) {
        val live = SessionMessageCodec.assistant(
            id = liveId,
            text = text,
            toolCalls = calls,
            model = model,
            stopReason = "pending",
            timestamp = now(),
        )
        val row = SessionTranscript.liveAssistantRow(live)
        val callLines = calls.map { AssistantBlock.Text(liveCallLine(it)) }
        updateChat(chatId) {
            it.copy(
                rows = session.rows + row.copy(blocks = row.blocks + callLines),
                streaming = StreamingState(),
            )
        }
    }

    /** One line for a call still streaming: its name and raw argument text. */
    private fun liveCallLine(call: LhToolCallBlock): String {
        val arguments = call.arguments?.toString().orEmpty()
        return if (arguments.isEmpty()) "→ ${call.name}" else "→ ${call.name} $arguments"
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
    private suspend fun readApiKey(): Pair<String, String>? = try {
        val vars = authStore.authVars()
        apiKeyNames.firstNotNullOfOrNull { name ->
            vars[name]?.takeIf { it.isNotBlank() }?.let { it to name }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        /** Same fallback the loop stamps on a call whose provider sent no name. */
        const val UNKNOWN_TOOL_NAME = "unknown"
        const val NEW_CHAT_TITLE = "Untitled session"
        const val SESSION_NOT_FOUND_MESSAGE = "Session not found."
        const val LIST_FAILED_MESSAGE = "Could not read sessions."
        const val CREATE_FAILED_MESSAGE = "Could not create the session."
        const val READ_FAILED_MESSAGE = "Could not read the session."
        const val TURN_FAILED_MESSAGE = "The turn failed."
    }
}
