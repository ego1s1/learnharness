package dev.learnharness.core.ports

/**
 * Kotlin mirror of src/core/ports.ts at base 0f4252e283bce5b37b1f91fe8e6f505287e307d5.
 *
 * This file exists only so the persistence adapters have a seam to implement;
 * PR-2 owns the final Kotlin contract shapes. Two differences from the TS ports
 * are deliberate:
 *
 *  - every disk-touching method is `suspend` (the TS ports are synchronous
 *    because Node's sync fs blocks one event loop; Android must never block the
 *    main thread), and
 *  - opaque payloads (native messages, plan trees, job patches, settings) are
 *    carried as [RawJson] so the exact JSON text survives storage. Several fs
 *    barriers compare JSON *text* (src/store/chats.ts:245-256, 384, 400) and
 *    re-serializing would change key order and number formatting.
 */

/** Exact JSON text. Never re-serialized for storage or comparison. */
@JvmInline
value class RawJson(val text: String)

// ─── shared value types ───────────────────────────────────────────────────────

data class ModelRef(val provider: String, val id: String)

/** src/core/contracts/chat.ts:64-70 */
data class ChatSettings(val model: ModelRef? = null, val thinkingLevel: String? = null)

/** src/core/antigravity-resume.ts:6-10 */
data class AntigravityResumeReference(val sessionId: String, val messageCount: Int, val fingerprint: String)

/** src/core/ports.ts:57-60 */
data class ChatWriteOptions(val nativeSettlement: Boolean = false)

enum class ChatKind { Teach, Practice }

/** Native pi history element (src/core/native-messages.ts:107-119), opaque here. */
typealias LhMessage = RawJson
typealias PlanTree = RawJson

// ─── chat records ────────────────────────────────────────────────────────────

/** src/core/contracts/chat.ts:328-333 */
data class ImageSnapshot(val mimeType: String, val data: String, val width: Int, val height: Int)

/** One billed turn; [id] is the idempotency key and [json] the exact entry. */
data class TurnUsage(val id: String, val json: RawJson)

/** One extraction run; [startedAt] is the idempotency key. */
data class ExtractionRunUsage(val startedAt: Long, val json: RawJson)

/** src/core/contracts/chat.ts:111-121 */
data class SideChatAnchor(val json: RawJson)

/** src/core/contracts/chat.ts:125-148 */
data class SideChatMessage(val json: RawJson)

/** src/core/contracts/chat.ts:152-162 */
data class SideChatThread(
	val id: String,
	val anchor: SideChatAnchor,
	val open: Boolean,
	val createdAt: String,
	val messages: List<SideChatMessage>,
	val contextSnapshot: List<SideChatMessage>? = null,
)

/** src/core/antigravity-resume.ts:20-22 */
data class StoredSideChatThread(
	val thread: SideChatThread,
	val antigravityResume: AntigravityResumeReference? = null,
)

/**
 * The public chat record (src/core/contracts/chat.ts:24-54). The private native
 * resume cache is not part of it: src/store/chats.ts:109-112 strips it.
 */
data class ChatRecord(
	val id: String,
	val title: String,
	val createdAt: String,
	val updatedAt: String,
	val messages: List<LhMessage>,
	val imageSnapshots: Map<String, ImageSnapshot> = emptyMap(),
	val kind: ChatKind = ChatKind.Teach,
	val tree: PlanTree? = null,
	val turns: List<TurnUsage> = emptyList(),
	val extractions: List<ExtractionRunUsage> = emptyList(),
	val settings: ChatSettings? = null,
	val sideChats: List<SideChatThread> = emptyList(),
	val version: Int = CURRENT_CHAT_VERSION,
)

/** [record] plus the private resume cache (src/core/antigravity-resume.ts:12-14). */
data class StoredChatRecord(
	val record: ChatRecord,
	val antigravityResume: AntigravityResumeReference? = null,
)

const val CURRENT_CHAT_VERSION: Int = 2

/** src/core/contracts/chat.ts:296-313 */
data class ChatSummary(
	val id: String,
	val title: String,
	val createdAt: String,
	val updatedAt: String,
	val kind: ChatKind,
	val messageCount: Int,
	val phase: String,
	val pendingQuestion: Boolean,
	val pendingProblem: Boolean,
	val settings: ChatSettings? = null,
)

// ─── graph records ──────────────────────────────────────────────────────────

/** src/core/contracts/graph.ts:68-74 */
data class ProvenancePoint(val chatId: String, val messageId: String)

/** src/core/contracts/graph.ts:113-134 */
data class GraphNode(
	val id: String,
	val name: String,
	val statement: String,
	val aliases: List<String>,
	val createdAt: String,
	val provenance: List<ProvenancePoint>,
)

/** src/core/contracts/graph.ts:37-49 */
data class GraphChain(
	val id: String,
	val premises: List<String>,
	val conclusion: String,
	val provenance: List<ProvenancePoint>,
	val createdAt: String,
)

/** src/core/contracts/graph.ts:138-142 */
data class SessionCheckpoint(val chatId: String, val foldedAt: String)

/** src/core/contracts/graph.ts:148-156 */
data class CoverageEntry(val chatId: String, val fp: String, val tokens: Int, val foldedAt: String)

/** src/core/contracts/graph.ts:80-92 */
data class NotesSource(
	val id: String,
	val filePath: String,
	val importedAt: String,
	val contentFp: String? = null,
	val extractions: List<RawJson> = emptyList(),
)

/** src/core/contracts/graph.ts:329-332 */
data class Position(val x: Double, val y: Double)

/** The subset-replacement argument of GraphStore.rewriteLedgers. */
data class LedgerRewrite(
	val nodes: List<GraphNode>? = null,
	val chains: List<GraphChain>? = null,
	val coverage: List<CoverageEntry>? = null,
	val checkpoints: List<SessionCheckpoint>? = null,
)

/** src/core/source-organization.ts SourceOrganization; opaque to storage. */
typealias SourceOrganization = RawJson

// ─── jobs ──────────────────────────────────────────────────────────────────

/** src/core/ports.ts:186-196 */
data class CreateJobInit(
	val kind: String,
	val chatId: String,
	val toolCallId: String,
	val activity: String? = null,
	val plugin: RawJson? = null,
	val input: RawJson? = null,
)

/** The exact record plus the fields the store indexes (src/core/contracts/jobs.ts:34-61). */
data class JobRecord(
	val id: String,
	val kind: String,
	val chatId: String,
	val toolCallId: String,
	val status: String,
	val activity: String,
	val createdAt: String,
	val updatedAt: String,
	val json: RawJson,
)

// ─── settings, themes, prompts ──────────────────────────────────────────────

/** src/core/settings.ts:559-576; sanitized by core, opaque here. */
typealias UserSettings = RawJson

/** src/core/themes.ts:64-75 */
data class ThemeFile(val name: String, val mode: String, val colors: Map<String, String>)
data class Theme(val file: ThemeFile, val id: String, val builtin: Boolean)

// ─── plugin records ────────────────────────────────────────────────────────

/** src/core/antigravity-resume.ts:16-18; the exact record rides in [json]. */
data class StoredPluginAgentRecord(
	val id: String,
	val definitionId: String,
	val status: String,
	val createdAt: String,
	val updatedAt: String,
	val json: RawJson,
	val antigravityResume: AntigravityResumeReference? = null,
)

/** src/core/plugin-workers.ts PluginTaskRecord, indexed fields only. */
data class PluginTaskRecord(
	val id: String,
	val definitionId: String,
	val requestId: String,
	val status: String,
	val createdAt: String,
	val updatedAt: String,
	val json: RawJson,
)

// ─── the ten ports (src/core/ports.ts) ─────────────────────────────────────

interface PluginAgentRecordStore {
	/** Stable host-owned plugin storage namespace; never exposed to plugins. */
	val resumeNamespace: String
	suspend fun list(): List<StoredPluginAgentRecord>
	suspend fun get(id: String): StoredPluginAgentRecord?
	suspend fun save(record: StoredPluginAgentRecord)
}

interface PluginTaskRecordStore {
	suspend fun list(): List<PluginTaskRecord>
	suspend fun get(id: String): PluginTaskRecord?
	suspend fun save(record: PluginTaskRecord)
}

interface ChatStore {
	suspend fun createChat(title: String, kind: ChatKind = ChatKind.Teach): ChatRecord
	suspend fun getChat(id: String): StoredChatRecord?
	suspend fun saveAntigravityResume(id: String, reference: AntigravityResumeReference? = null)
	suspend fun listChats(projectMessages: ((StoredChatRecord) -> List<LhMessage>)? = null): List<ChatSummary>
	suspend fun saveMessages(id: String, messages: List<LhMessage>, options: ChatWriteOptions = ChatWriteOptions())
	suspend fun saveImageSnapshot(id: String, snapshotId: String, image: ImageSnapshot)
	suspend fun saveTree(id: String, tree: PlanTree)
	suspend fun appendTurnUsage(id: String, entry: TurnUsage, options: ChatWriteOptions = ChatWriteOptions())
	suspend fun appendExtractionUsage(id: String, entry: ExtractionRunUsage)
	suspend fun saveSettings(id: String, settings: ChatSettings)
	suspend fun renameChat(id: String, title: String): ChatRecord
	suspend fun deleteChat(id: String): Boolean
	suspend fun updateSideChats(
		id: String,
		update: (List<SideChatThread>) -> List<SideChatThread>,
		options: ChatWriteOptions = ChatWriteOptions(),
	): List<SideChatThread>?
	suspend fun getSideAntigravityResume(id: String, threadId: String): AntigravityResumeReference?
	suspend fun saveSideAntigravityResume(
		id: String,
		thread: SideChatThread,
		expected: AntigravityResumeReference?,
		reference: AntigravityResumeReference? = null,
		messages: List<SideChatMessage>? = null,
	)
}

interface GraphStore {
	suspend fun appendNode(node: GraphNode)
	suspend fun readNodes(): List<GraphNode>
	suspend fun appendChain(assertion: GraphChain)
	suspend fun readChains(): List<GraphChain>
	suspend fun appendCheckpoint(checkpoint: SessionCheckpoint)
	suspend fun readCheckpoints(): List<SessionCheckpoint>
	suspend fun appendCoverage(entry: CoverageEntry)
	suspend fun readCoverage(): List<CoverageEntry>
	suspend fun upsertSource(source: NotesSource)
	suspend fun readSources(): List<NotesSource>
	suspend fun deleteSources(ids: Set<String>): Int
	suspend fun appendSourceUsage(id: String, entry: ExtractionRunUsage)
	suspend fun readPositions(): Map<String, Position>
	suspend fun writePositions(positions: Map<String, Position>)
	suspend fun rewriteLedgers(next: LedgerRewrite)
}

interface SourceOrganizationStore {
	suspend fun read(): SourceOrganization
	suspend fun write(state: SourceOrganization)
}

interface JobStore {
	suspend fun createJob(init: CreateJobInit): JobRecord
	suspend fun getJob(id: String): JobRecord?
	suspend fun updateJob(id: String, patch: RawJson): JobRecord?
	suspend fun listJobs(chatId: String): List<JobRecord>
	suspend fun findJobByToolCallId(chatId: String, toolCallId: String): JobRecord?
	suspend fun deleteJobsForChat(chatId: String): Int
}

interface SettingsStore {
	suspend fun readSettings(): UserSettings?
	suspend fun writeSettings(settings: UserSettings)
}

interface ThemeStore {
	suspend fun listThemes(): List<Theme>
	suspend fun readTheme(id: String): Theme?
	suspend fun writeTheme(id: String, theme: ThemeFile)
	suspend fun deleteTheme(id: String)
}

interface PromptOverrideStore {
	suspend fun listOverrides(): List<String>
	suspend fun readOverride(segmentPath: String): String?
	suspend fun writeOverride(segmentPath: String, text: String)
	suspend fun deleteOverride(segmentPath: String)
}

interface AuthStore {
	suspend fun authVars(): Map<String, String>
	suspend fun setAuthVar(name: String, value: String)
	suspend fun deleteAuthVar(name: String)
}
