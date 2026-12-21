package dev.learnharness.android.persistence

import androidx.room.withTransaction
import dev.learnharness.core.ports.AntigravityResumeReference
import dev.learnharness.core.ports.ChatKind
import dev.learnharness.core.ports.ChatRecord
import dev.learnharness.core.ports.ChatSettings
import dev.learnharness.core.ports.ChatStore
import dev.learnharness.core.ports.ChatSummary
import dev.learnharness.core.ports.ChatWriteOptions
import dev.learnharness.core.ports.CoverageEntry
import dev.learnharness.core.ports.CreateJobInit
import dev.learnharness.core.ports.ExtractionRunUsage
import dev.learnharness.core.ports.GraphChain
import dev.learnharness.core.ports.GraphNode
import dev.learnharness.core.ports.GraphStore
import dev.learnharness.core.ports.ImageSnapshot
import dev.learnharness.core.ports.JobRecord
import dev.learnharness.core.ports.JobStore
import dev.learnharness.core.ports.LedgerRewrite
import dev.learnharness.core.ports.LhMessage
import dev.learnharness.core.ports.ModelRef
import dev.learnharness.core.ports.NotesSource
import dev.learnharness.core.ports.PlanTree
import dev.learnharness.core.ports.PluginAgentRecordStore
import dev.learnharness.core.ports.PluginTaskRecord
import dev.learnharness.core.ports.PluginTaskRecordStore
import dev.learnharness.core.ports.Position
import dev.learnharness.core.ports.PromptOverrideStore
import dev.learnharness.core.ports.ProvenancePoint
import dev.learnharness.core.ports.RawJson
import dev.learnharness.core.ports.SessionCheckpoint
import dev.learnharness.core.ports.SettingsStore
import dev.learnharness.core.ports.SideChatAnchor
import dev.learnharness.core.ports.SideChatMessage
import dev.learnharness.core.ports.SideChatThread
import dev.learnharness.core.ports.SourceOrganization
import dev.learnharness.core.ports.SourceOrganizationStore
import dev.learnharness.core.ports.StoredChatRecord
import dev.learnharness.core.ports.StoredPluginAgentRecord
import dev.learnharness.core.ports.StoredSideChatThread
import dev.learnharness.core.ports.Theme
import dev.learnharness.core.ports.ThemeFile
import dev.learnharness.core.ports.ThemeStore
import dev.learnharness.core.ports.TurnUsage
import dev.learnharness.core.ports.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.UUID

/**
 * One named adapter per port (the PR-3 deliverable). Each sketch follows the
 * fs adapter it replaces and keeps its observable semantics; DESIGN.md § 6
 * lists every place where Room cannot reproduce the fs behavior exactly.
 *
 * Bodies marked `TODO(PR-3 impl)` are shapes to fill during implementation;
 * the transaction boundaries are the design, not the detail.
 */

// ─── shared helpers ────────────────────────────────────────────────────────

private const val PART_BYTES = 256 * 1024

/** Fixed millisecond ISO-8601 UTC, matching `new Date().toISOString()`. */
private val ISO: DateTimeFormatter =
	DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

private fun nowIso(): String = ISO.format(Instant.now())

/** Same id grammar as src/store/chats.ts:41 (UUID's first 8 chars are hex). */
private fun newChatId(): String =
	"chat_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(8)}"

/** Same id grammar as src/store/jobs.ts:52. */
private fun newJobId(): String =
	"job_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(8)}"

private fun requireId(id: String) {
	if (!Regex("^[A-Za-z0-9_-]{1,128}$").matches(id)) throw IllegalArgumentException("Invalid id: $id")
}

/**
 * JS-comparable canonical form: parse then serialize, mirroring the
 * JSON.stringify comparisons in src/store/chats.ts:245-256, 384, 400.
 * Residual risk: JS number formatting differs from kotlinx for exotic values.
 */
private fun canonicalJson(text: String): String = Json.parseToJsonElement(text).toString()

/** Split one message's JSON text into CursorWindow-safe UTF-8 parts. */
private fun fragment(chatId: String, seq: Int, messageId: String, text: String): List<ChatMessagePartEntity> {
	val bytes = text.toByteArray(Charsets.UTF_8)
	if (bytes.size <= PART_BYTES) return listOf(ChatMessagePartEntity(chatId, seq, 0, messageId, text))
	val out = mutableListOf<ChatMessagePartEntity>()
	var start = 0
	var part = 0
	while (start < bytes.size) {
		var end = minOf(start + PART_BYTES, bytes.size)
		while (end < bytes.size && (bytes[end].toInt() and 0xC0) == 0x80) end-- // never split a code point
		out += ChatMessagePartEntity(chatId, seq, part++, messageId, String(bytes, start, end - start, Charsets.UTF_8))
		start = end
	}
	return out
}

private fun joinParts(parts: List<ChatMessagePartEntity>): List<String> =
	parts.groupBy { it.seq }.toSortedMap().values.map { group ->
		group.sortedBy { it.partNo }.joinToString("") { it.text }
	}

private fun messageIdOf(text: String): String = runCatching {
	Json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.contentOrNull
}.getOrNull() ?: ""

private fun isCompaction(text: String): Boolean = runCatching {
	val o = Json.parseToJsonElement(text).jsonObject
	o["role"]?.jsonPrimitive?.contentOrNull == "custom" &&
		o["customType"]?.jsonPrimitive?.contentOrNull == "compaction"
}.getOrDefault(false)

/** Element-wise JSON.stringify(prefix) comparison over JSON text. */
private fun sameJsonPrefix(stored: List<String>, next: List<String>, count: Int): Boolean {
	if (next.size < count || stored.size < count) return false
	for (i in 0 until count) if (canonicalJson(stored[i]) != canonicalJson(next[i])) return false
	return true
}

/** Deep copy for the updateSideChats callback (the fs adapter uses structuredClone, src/store/chats.ts:380). */
private fun SideChatThread.deepCopy(): SideChatThread =
	copy(
		anchor = SideChatAnchor(RawJson(canonicalJson(anchor.json.text))),
		messages = messages.map { SideChatMessage(RawJson(canonicalJson(it.json.text))) },
		contextSnapshot = contextSnapshot?.map { SideChatMessage(RawJson(canonicalJson(it.json.text))) },
	)

private fun resumeOf(json: String?): AntigravityResumeReference? = json?.let {
	runCatching {
		val o = Json.parseToJsonElement(it).jsonObject
		AntigravityResumeReference(
			o.getValue("sessionId").jsonPrimitive.content,
			o.getValue("messageCount").jsonPrimitive.content.toInt(),
			o.getValue("fingerprint").jsonPrimitive.content,
		)
	}.getOrNull()
}

private fun resumeJson(ref: AntigravityResumeReference?): String? = ref?.let {
	buildJsonObject {
		put("sessionId", it.sessionId)
		put("messageCount", it.messageCount)
		put("fingerprint", it.fingerprint)
	}.toString()
}

private fun sameResume(a: AntigravityResumeReference?, b: AntigravityResumeReference?): Boolean =
	a == null && b == null || a != null && b != null && a.sessionId == b.sessionId && a.fingerprint == b.fingerprint && a.messageCount == b.messageCount

private fun parseChatSettings(json: String): ChatSettings? = runCatching {
	val o = Json.parseToJsonElement(json).jsonObject
	ChatSettings(
		o["model"]?.jsonObject?.let {
			ModelRef(it.getValue("provider").jsonPrimitive.content, it.getValue("id").jsonPrimitive.content)
		},
		o["thinkingLevel"]?.jsonPrimitive?.contentOrNull,
	)
}.getOrNull()

private fun encodeChatSettings(settings: ChatSettings): String = buildJsonObject {
	settings.model?.let { put("model", buildJsonObject { put("provider", it.provider); put("id", it.id) }) }
	settings.thinkingLevel?.let { put("thinkingLevel", it) }
}.toString()

private fun rawArrayText(items: List<String>): String = "[${items.joinToString(",")}]"

private fun parseRawArray(json: String): List<RawJson> =
	(Json.parseToJsonElement(json) as? JsonArray)?.map { RawJson(it.toString()) } ?: emptyList()

private fun extractionStartedAt(json: String): Long? = runCatching {
	Json.parseToJsonElement(json).jsonObject.getValue("startedAt").jsonPrimitive.content.toLong()
}.getOrNull()

// ─── 1. RoomChatStore (ChatStore, src/core/ports.ts:62-111) ───────────────

class RoomChatStore(private val db: LearnharnessDatabase) : ChatStore {
	private val dao = db.chatDao()

	override suspend fun createChat(title: String, kind: ChatKind): ChatRecord = withContext(Dispatchers.IO) {
		val now = nowIso()
		val record = ChatRecord(
			id = newChatId(),
			title = title.trim().ifEmpty { "Untitled session" },
			createdAt = now,
			updatedAt = now,
			messages = emptyList(),
			kind = kind,
		)
		db.withTransaction {
			dao.insertRecord(ChatRecordEntity(record.id, record.title, record.createdAt, record.updatedAt, kind.name.lowercase(), record.version, null, null, null))
		}
		Events.emit("chats-changed") // after commit, never inside (src/store/chats.ts:52)
		record
	}

	override suspend fun getChat(id: String): StoredChatRecord? = withContext(Dispatchers.IO) {
		val row = dao.record(id) ?: return@withContext null
		// The future-version guard stays in Kotlin so it can log like the fs adapter (src/store/chats.ts:86-93).
		if (row.version > CURRENT_CHAT_VERSION) {
			android.util.Log.e("chat", "[chat $id] record stamped with schema version ${row.version} > $CURRENT_CHAT_VERSION - refusing to read it")
			return@withContext null
		}
		// The port's public projection strips the private resume cache (src/store/chats.ts:109-112).
		assemble(row).copy(antigravityResume = null)
	}

	/** Full stored record, including the private resume cache (the fs getStoredChat). */
	private suspend fun assemble(row: ChatRecordEntity): StoredChatRecord {
		val messages = joinParts(dao.messageParts(row.id)).map(::RawJson)
		val images = dao.images(row.id).associate { image ->
			val out = ByteArrayOutputStream()
			for (part in dao.imageParts(row.id, image.snapshotId)) out.write(part.data)
			image.snapshotId to ImageSnapshot(image.mimeType, Base64.getEncoder().encodeToString(out.toByteArray()), image.width, image.height)
		}
		val threads = dao.threads(row.id).map { thread ->
			StoredSideChatThread(
				SideChatThread(
					id = thread.threadId,
					anchor = SideChatAnchor(RawJson(thread.anchorJson)),
					open = thread.open,
					createdAt = thread.createdAt,
					messages = dao.threadMessages(row.id, thread.threadId).map { SideChatMessage(RawJson(it.messageJson)) },
					contextSnapshot = thread.contextSnapshotJson?.let { json -> parseRawArray(json).map { SideChatMessage(it) } },
				),
				resumeOf(thread.resumeJson),
			)
		}
		return StoredChatRecord(
			record = ChatRecord(
				id = row.id,
				title = row.title,
				createdAt = row.createdAt,
				updatedAt = row.updatedAt,
				messages = messages,
				imageSnapshots = images,
				kind = if (row.kind == "practice") ChatKind.Practice else ChatKind.Teach,
				tree = row.treeJson?.let(::RawJson),
				turns = dao.turns(row.id).map { TurnUsage(it.turnId, RawJson(it.json)) },
				extractions = dao.extractions(row.id).map { ExtractionRunUsage(it.startedAt, RawJson(it.json)) },
				settings = row.settingsJson?.let(::parseChatSettings),
				sideChats = threads.map { it.thread },
				version = row.version,
			),
			antigravityResume = resumeOf(row.resumeJson),
		)
	}

	override suspend fun saveAntigravityResume(id: String, reference: AntigravityResumeReference?) = withContext(Dispatchers.IO) {
		db.withTransaction {
			val row = dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			if (reference != null) {
				// Full validation (sessionId, fingerprint) is the core port's validAntigravityResume (src/core/antigravity-resume.ts:29-38).
				if (reference.messageCount > joinParts(dao.messageParts(id)).size) throw IllegalArgumentException("Invalid Antigravity resume reference")
				dao.writeResume(id, resumeJson(reference))
			} else if (row.resumeJson != null) dao.writeResume(id, null)
		}
	}

	override suspend fun listChats(projectMessages: ((StoredChatRecord) -> List<LhMessage>)?): List<ChatSummary> = withContext(Dispatchers.IO) {
		// One query per chat in this sketch; the implementation batches message parts
		// for the page of records (WHERE chat_id IN (...)) to keep the PR-3 perf box.
		dao.recordsNewestFirst().mapNotNull { row ->
			runCatching {
				val record = assemble(row).record
				val projected = projectMessages?.invoke(StoredChatRecord(record)) ?: record.messages
				ChatSummary(
					id = record.id, title = record.title,
					createdAt = record.createdAt, updatedAt = record.updatedAt,
					kind = record.kind, messageCount = record.messages.size,
					phase = Core.phaseAt3Lh(record.messages),
					pendingQuestion = Core.danglingQuestionOf(projected) != null,
					pendingProblem = Core.activeProblemOf(projected) != null,
					settings = record.settings,
				)
			}.getOrNull() // one bad record never blanks the list (src/store/chats.ts:192-227)
		}.sortedWith { a, b -> b.updatedAt.compareTo(a.updatedAt) } // see DESIGN.md § 6 item 11
	}

	override suspend fun saveMessages(id: String, messages: List<LhMessage>, options: ChatWriteOptions) = withContext(Dispatchers.IO) {
		db.withTransaction {
			val row = dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			var resumeJson = row.resumeJson
			val resume = resumeOf(resumeJson)
			if (resume != null) {
				val storedPrefix = joinParts(dao.messagePartsBefore(id, resume.messageCount))
				if (!sameJsonPrefix(storedPrefix, messages.map { it.text }, resume.messageCount) ||
					messages.drop(resume.messageCount).any { isCompaction(it.text) }) {
					resumeJson = null // invalidate the synchronized prefix (src/store/chats.ts:245-250)
				}
			}
			if (dao.threads(id).any { it.resumeJson != null }) {
				val storedMessages = joinParts(dao.messageParts(id))
				if (messages.size < storedMessages.size ||
					!sameJsonPrefix(storedMessages, messages.map { it.text }, storedMessages.size) ||
					messages.drop(storedMessages.size).any { isCompaction(it.text) }) {
					for (thread in dao.threads(id)) dao.writeThreadResume(id, thread.threadId, null)
				}
			}
			val parts = messages.flatMapIndexed { seq, message -> fragment(id, seq, messageIdOf(message.text), message.text) }
			dao.replaceMessages(id, parts, nowIso(), resumeJson)
		}
	}

	override suspend fun saveImageSnapshot(id: String, snapshotId: String, image: ImageSnapshot) = withContext(Dispatchers.IO) {
		val bytes = Base64.getDecoder().decode(image.data)
		val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
		if (!Regex("^[a-f0-9]{64}$").matches(snapshotId) || digest != snapshotId) throw IllegalArgumentException("Invalid image snapshot identity")
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			if (dao.images(id).any { it.snapshotId == snapshotId }) return@withTransaction
			dao.insertImage(ChatImageEntity(id, snapshotId, image.mimeType, image.width, image.height))
			val parts = bytes.toList().chunked(PART_BYTES).mapIndexed { i, chunk ->
				ChatImagePartEntity(id, snapshotId, i, chunk.toByteArray())
			}
			dao.insertImageParts(parts)
		}
	}

	override suspend fun saveTree(id: String, tree: PlanTree) = withContext(Dispatchers.IO) {
		db.withTransaction {
			// Deliberately no updatedAt bump (src/store/chats.ts:361-369).
			if (dao.writeTree(id, tree.text) == 0) throw NoSuchElementException("Chat not found: $id")
		}
	}

	override suspend fun appendTurnUsage(id: String, entry: TurnUsage, options: ChatWriteOptions) = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			dao.appendTurnIfNew(ChatTurnEntity(chatId = id, turnId = entry.id, json = entry.json.text))
		}
	}

	override suspend fun appendExtractionUsage(id: String, entry: ExtractionRunUsage) = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			dao.appendExtractionIfNew(ChatExtractionEntity(chatId = id, startedAt = entry.startedAt, json = entry.json.text))
		}
	}

	override suspend fun saveSettings(id: String, settings: ChatSettings) = withContext(Dispatchers.IO) {
		db.withTransaction {
			// Deliberately no updatedAt bump (src/store/chats.ts:319-330).
			if (dao.writeSettings(id, encodeChatSettings(settings)) == 0) throw NoSuchElementException("Chat not found: $id")
		}
	}

	override suspend fun renameChat(id: String, title: String): ChatRecord = withContext(Dispatchers.IO) {
		val next = title.trim().ifEmpty { "Untitled session" }
		db.withTransaction {
			// Deliberately no updatedAt bump (src/store/chats.ts:332-344).
			if (dao.updateTitle(id, next) == 0) throw NoSuchElementException("Chat not found: $id")
		}
		Events.emit("chats-changed")
		checkNotNull(getChat(id)).record
	}

	override suspend fun deleteChat(id: String): Boolean = withContext(Dispatchers.IO) {
		val removed = db.withTransaction { dao.deleteRecord(id) } > 0
		if (removed) Events.emit("chats-changed") // present-entry law (src/store/chats.ts:350-359)
		removed
	}

	override suspend fun updateSideChats(
		id: String,
		update: (List<SideChatThread>) -> List<SideChatThread>,
		options: ChatWriteOptions,
	): List<SideChatThread>? = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.record(id) ?: return@withTransaction null
			val previous = dao.threads(id).map { row ->
				StoredSideChatThread(
					SideChatThread(
						id = row.threadId,
						anchor = SideChatAnchor(RawJson(row.anchorJson)),
						open = row.open,
						createdAt = row.createdAt,
						messages = dao.threadMessages(id, row.threadId).map { SideChatMessage(RawJson(it.messageJson)) },
						contextSnapshot = row.contextSnapshotJson?.let { json -> parseRawArray(json).map { SideChatMessage(it) } },
					),
					resumeOf(row.resumeJson),
				)
			}
			// The callback runs inside the transaction, like the fs synchronous section;
			// it must not suspend or do IO (DESIGN.md § 6 item 14).
			val next = update(previous.map { it.thread.deepCopy() })
			val stored = next.map { thread ->
				val old = previous.find { it.thread.id == thread.id }
				val ref = old?.antigravityResume
				if (ref != null && old != null &&
					canonicalJson(thread.anchor.json.text) == canonicalJson(old.thread.anchor.json.text) &&
					thread.createdAt == old.thread.createdAt &&
					sameJsonPrefix(old.thread.messages.map { it.json.text }, thread.messages.map { it.json.text }, ref.messageCount)
				) StoredSideChatThread(thread, ref) else StoredSideChatThread(thread, null)
			}
			val threadRows = stored.mapIndexed { position, s ->
				ChatSideThreadEntity(
					chatId = id, threadId = s.thread.id, position = position, open = s.thread.open,
					createdAt = s.thread.createdAt, anchorJson = s.thread.anchor.json.text,
					contextSnapshotJson = s.thread.contextSnapshot?.let { arr -> rawArrayText(arr.map { it.json.text }) },
					resumeJson = resumeJson(s.antigravityResume),
				)
			}
			val messageRows = stored.flatMap { s ->
				s.thread.messages.mapIndexed { seq, m -> ChatSideMessageEntity(id, s.thread.id, seq, m.json.text) }
			}
			dao.replaceThreads(id, threadRows, messageRows)
			next
		}
	}

	override suspend fun getSideAntigravityResume(id: String, threadId: String): AntigravityResumeReference? =
		withContext(Dispatchers.IO) { resumeOf(dao.thread(id, threadId)?.resumeJson) }

	override suspend fun saveSideAntigravityResume(
		id: String,
		thread: SideChatThread,
		expected: AntigravityResumeReference?,
		reference: AntigravityResumeReference?,
		messages: List<SideChatMessage>?,
	) = withContext(Dispatchers.IO) {
		db.withTransaction {
			val stored = dao.thread(id, thread.id) ?: throw IllegalStateException("Native side thread or reference changed or was removed")
			val storedMessages = dao.threadMessages(id, thread.id).map { it.messageJson }
			if (stored.createdAt != thread.createdAt ||
				canonicalJson(stored.anchorJson) != canonicalJson(thread.anchor.json.text) ||
				storedMessages.size != thread.messages.size ||
				storedMessages.indices.any { canonicalJson(storedMessages[it]) != canonicalJson(thread.messages[it].json.text) } ||
				!sameResume(resumeOf(stored.resumeJson), expected)
			) throw IllegalStateException("Native side thread or reference changed or was removed")
			val nextMessages = messages ?: thread.messages
			if (reference != null && reference.messageCount > nextMessages.size) throw IllegalArgumentException("Invalid Antigravity resume reference")
			// Settlement replacement shares this barrier (src/store/chats.ts:397-409).
			if (messages != null) {
				dao.replaceThreadMessages(id, thread.id, messages.mapIndexed { seq, m -> ChatSideMessageEntity(id, thread.id, seq, m.json.text) })
			}
			dao.writeThreadResume(id, thread.id, resumeJson(reference))
		}
	}
}

// ─── 2. RoomGraphStore (GraphStore, src/core/ports.ts:121-176) ────────────

class RoomGraphStore(private val db: LearnharnessDatabase) : GraphStore {
	private val dao = db.graphDao()

	override suspend fun appendNode(node: GraphNode) = withContext(Dispatchers.IO) {
		db.withTransaction {
			GraphFormat.ensure(db)
			val seq = dao.insertNode(GraphNodeEntity(id = node.id, name = node.name, statement = node.statement, createdAt = node.createdAt))
			dao.insertNodeAliases(node.aliases.mapIndexed { i, a -> GraphNodeAliasEntity(seq, i, a) })
			dao.insertNodeProvenance(node.provenance.mapIndexed { i, p -> GraphNodeProvenanceEntity(seq, i, p.chatId, p.messageId) })
		}
	}

	override suspend fun readNodes(): List<GraphNode> = withContext(Dispatchers.IO) {
		GraphFormat.assert(db)
		val aliases = dao.nodeAliases().groupBy { it.nodeSeq }
		val provenance = dao.nodeProvenance().groupBy { it.nodeSeq }
		dao.nodes().map { n ->
			GraphNode(n.id, n.name, n.statement,
				aliases[n.seq].orEmpty().sortedBy { it.idx }.map { it.alias },
				n.createdAt,
				provenance[n.seq].orEmpty().sortedBy { it.idx }.map { ProvenancePoint(it.chatId, it.messageId) })
		}
	}

	override suspend fun appendChain(assertion: GraphChain) = withContext(Dispatchers.IO) {
		db.withTransaction {
			GraphFormat.ensure(db)
			val seq = dao.insertChain(GraphChainEntity(id = assertion.id, conclusion = assertion.conclusion, createdAt = assertion.createdAt))
			dao.insertChainPremises(assertion.premises.mapIndexed { i, p -> GraphChainPremiseEntity(seq, i, p) })
			dao.insertChainProvenance(assertion.provenance.mapIndexed { i, p -> GraphChainProvenanceEntity(seq, i, p.chatId, p.messageId) })
		}
	}

	override suspend fun readChains(): List<GraphChain> = withContext(Dispatchers.IO) {
		GraphFormat.assert(db)
		val premises = dao.chainPremises().groupBy { it.chainSeq }
		val provenance = dao.chainProvenance().groupBy { it.chainSeq }
		dao.chains().map { c ->
			GraphChain(c.id, premises[c.seq].orEmpty().sortedBy { it.idx }.map { it.nodeId }, c.conclusion,
				provenance[c.seq].orEmpty().sortedBy { it.idx }.map { ProvenancePoint(it.chatId, it.messageId) }, c.createdAt)
		}
	}

	override suspend fun appendCheckpoint(checkpoint: SessionCheckpoint) = withContext(Dispatchers.IO) {
		db.withTransaction { GraphFormat.ensure(db); dao.insertCheckpoint(GraphCheckpointEntity(chatId = checkpoint.chatId, foldedAt = checkpoint.foldedAt)) }
	}

	override suspend fun readCheckpoints(): List<SessionCheckpoint> = withContext(Dispatchers.IO) {
		GraphFormat.assert(db)
		dao.checkpoints().map { SessionCheckpoint(it.chatId, it.foldedAt) }
	}

	override suspend fun appendCoverage(entry: CoverageEntry) = withContext(Dispatchers.IO) {
		db.withTransaction { GraphFormat.ensure(db); dao.insertCoverage(GraphCoverageEntity(chatId = entry.chatId, fp = entry.fp, tokens = entry.tokens, foldedAt = entry.foldedAt)) }
	}

	override suspend fun readCoverage(): List<CoverageEntry> = withContext(Dispatchers.IO) {
		GraphFormat.assert(db)
		dao.coverage().map { CoverageEntry(it.chatId, it.fp, it.tokens, it.foldedAt) }
	}

	override suspend fun upsertSource(source: NotesSource) = withContext(Dispatchers.IO) {
		db.withTransaction {
			GraphFormat.ensure(db)
			if (dao.source(source.id) == null) {
				dao.upsertSource(GraphSourceEntity(source.id, source.filePath, source.importedAt, source.contentFp,
					rawArrayText(source.extractions.map { it.text })))
			} else {
				// Keeps the existing usage log, like src/store/graph.ts:168-173.
				dao.updateSourceKeepingUsage(source.id, source.filePath, source.importedAt, source.contentFp)
			}
		}
	}

	override suspend fun readSources(): List<NotesSource> = withContext(Dispatchers.IO) {
		GraphFormat.assert(db)
		dao.sources().map { NotesSource(it.id, it.filePath, it.importedAt, it.contentFp, parseRawArray(it.extractionsJson)) }
	}

	override suspend fun deleteSources(ids: Set<String>): Int = withContext(Dispatchers.IO) {
		if (ids.isEmpty()) return@withContext 0
		db.withTransaction { dao.deleteSources(ids.toList()) }
	}

	override suspend fun appendSourceUsage(id: String, entry: ExtractionRunUsage) = withContext(Dispatchers.IO) {
		db.withTransaction {
			val source = dao.source(id) ?: return@withTransaction // nothing to bill against
			val entries = parseRawArray(source.extractionsJson).map { it.text }
			// Idempotent per startedAt, the same discipline as chats (src/store/graph.ts:188-197).
			if (entries.none { extractionStartedAt(it) == entry.startedAt }) {
				dao.writeSourceExtractions(id, rawArrayText(entries + entry.json.text))
			}
		}
	}

	override suspend fun readPositions(): Map<String, Position> = withContext(Dispatchers.IO) {
		// positions.json is rebuildable: no format assert (config.ts:95-100).
		dao.positions().associate { it.nodeId to Position(it.x, it.y) }
	}

	override suspend fun writePositions(positions: Map<String, Position>) = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.deletePositions()
			dao.upsertPositions(positions.map { (id, p) -> GraphPositionEntity(id, p.x, p.y) })
			db.metaDao().put(MetaEntity(KEY_POSITIONS_UPDATED_AT, nowIso()))
		}
	}

	/** THE DESTRUCTIVE SEAM: all provided ledgers in one transaction (the fs version is per file, src/store/graph.ts:207-233). */
	override suspend fun rewriteLedgers(next: LedgerRewrite) = withContext(Dispatchers.IO) {
		db.withTransaction {
			// Temporary seq keys (index + 1) let children reference their parent before Room assigns real ids;
			// GraphDao.replaceNodes remaps them.
			next.nodes?.let { nodes ->
				dao.replaceNodes(
					nodes.mapIndexed { i, n -> GraphNodeEntity(seq = (i + 1).toLong(), id = n.id, name = n.name, statement = n.statement, createdAt = n.createdAt) },
					nodes.flatMapIndexed { i, n -> n.aliases.mapIndexed { j, a -> GraphNodeAliasEntity((i + 1).toLong(), j, a) } },
					nodes.flatMapIndexed { i, n -> n.provenance.mapIndexed { j, p -> GraphNodeProvenanceEntity((i + 1).toLong(), j, p.chatId, p.messageId) } },
				)
			}
			next.chains?.let { chains ->
				dao.replaceChains(
					chains.mapIndexed { i, c -> GraphChainEntity(seq = (i + 1).toLong(), id = c.id, conclusion = c.conclusion, createdAt = c.createdAt) },
					chains.flatMapIndexed { i, c -> c.premises.mapIndexed { j, p -> GraphChainPremiseEntity((i + 1).toLong(), j, p) } },
					chains.flatMapIndexed { i, c -> c.provenance.mapIndexed { j, p -> GraphChainProvenanceEntity((i + 1).toLong(), j, p.chatId, p.messageId) } },
				)
			}
			next.checkpoints?.let { rows -> dao.replaceCheckpoints(rows.map { GraphCheckpointEntity(chatId = it.chatId, foldedAt = it.foldedAt) }) }
			next.coverage?.let { rows -> dao.replaceCoverage(rows.map { GraphCoverageEntity(chatId = it.chatId, fp = it.fp, tokens = it.tokens, foldedAt = it.foldedAt) }) }
		}
	}
}

// ─── 3. RoomJobStore (JobStore, src/core/ports.ts:201-216) ───────────────

class RoomJobStore(private val db: LearnharnessDatabase) : JobStore {
	private val dao = db.jobDao()

	override suspend fun createJob(init: CreateJobInit): JobRecord = withContext(Dispatchers.IO) {
		val now = nowIso()
		val record = buildJsonObject {
			put("id", newJobId())
			put("kind", init.kind)
			put("chatId", init.chatId)
			put("toolCallId", init.toolCallId)
			init.input?.let { put("input", Json.parseToJsonElement(it.text)) }
			put("status", "running")
			put("activity", init.activity ?: "starting")
			put("createdAt", now)
			put("updatedAt", now)
			init.plugin?.let { put("plugin", Json.parseToJsonElement(it.text)) }
		}
		val row = record.toJobEntity()
		db.withTransaction { dao.upsert(row) }
		Events.emit("jobs-changed", init.chatId)
		row.toJobRecord()
	}

	override suspend fun getJob(id: String): JobRecord? = withContext(Dispatchers.IO) { dao.job(id)?.toJobRecord() }

	override suspend fun updateJob(id: String, patch: RawJson): JobRecord? = withContext(Dispatchers.IO) {
		val updated = db.withTransaction {
			val existing = dao.job(id) ?: return@withTransaction null
			val patchObj = Json.parseToJsonElement(patch.text).jsonObject
			val merged = buildJsonObject {
				Json.parseToJsonElement(existing.recordJson).jsonObject.forEach { (k, v) -> put(k, v) }
				patchObj.forEach { (k, v) -> put(k, v) }
				put("updatedAt", patchObj["updatedAt"] ?: JsonPrimitive(nowIso()))
			}
			val row = merged.toJobEntity()
			dao.upsert(row)
			row
		}
		if (updated != null) Events.emit("jobs-changed", updated.chatId) // every write, src/store/jobs.ts:84-89
		updated?.toJobRecord()
	}

	override suspend fun listJobs(chatId: String): List<JobRecord> =
		withContext(Dispatchers.IO) { dao.jobsForChat(chatId).map { it.toJobRecord() } }

	override suspend fun findJobByToolCallId(chatId: String, toolCallId: String): JobRecord? =
		withContext(Dispatchers.IO) { dao.jobForToolCall(chatId, toolCallId)?.toJobRecord() }

	override suspend fun deleteJobsForChat(chatId: String): Int = withContext(Dispatchers.IO) {
		val removed = db.withTransaction { dao.deleteForChat(chatId) }
		if (removed > 0) Events.emit("jobs-changed", chatId)
		removed
	}
}

// ─── 4. RoomSettingsStore (SettingsStore, src/core/ports.ts:229-234) ─────

class RoomSettingsStore(private val db: LearnharnessDatabase) : SettingsStore {
	private val dao = db.settingsDao()

	override suspend fun readSettings(): UserSettings? = withContext(Dispatchers.IO) {
		val row = dao.read() ?: return@withContext null // absent = first boot; no dangling-symlink case on Android
		Core.sanitizeUserSettings(row.json)?.let(::RawJson)
	}

	/** The strict file-access view (src/store/settings.ts:37-83), not part of the port. */
	suspend fun readFileAccessSettings(): Core.FileAccessResult = withContext(Dispatchers.IO) {
		val row = dao.read() ?: return@withContext Core.FileAccessResult.okDefault()
		Core.fileAccessFromRecord(row.json)
	}

	override suspend fun writeSettings(settings: UserSettings) = withContext(Dispatchers.IO) {
		val sanitized = Core.sanitizeUserSettings(settings.text)
			?: throw IllegalArgumentException("settings record must be a JSON object")
		db.withTransaction {
			// TODO(PR-3 impl): if the existing record has a corrupt file-access policy and the new
			// record carries none, save the restricted placeholder (src/store/settings.ts:131-139).
			dao.write(SettingsRecordEntity(json = sanitized))
		}
	}
}

// ─── 5. RoomThemeStore (ThemeStore, src/core/ports.ts:244-253) ───────────

class RoomThemeStore(private val db: LearnharnessDatabase) : ThemeStore {
	private val dao = db.themeDao()

	override suspend fun listThemes(): List<Theme> = withContext(Dispatchers.IO) {
		dao.all().mapNotNull { it.toTheme() }.sortedBy { it.id }
	}

	override suspend fun readTheme(id: String): Theme? = withContext(Dispatchers.IO) {
		if (!Core.isThemeId(id) || Core.isBuiltinThemeId(id)) return@withContext null
		dao.theme(id)?.toTheme()
	}

	override suspend fun writeTheme(id: String, theme: ThemeFile) = withContext(Dispatchers.IO) {
		if (!Core.isThemeId(id) || Core.isBuiltinThemeId(id)) throw IllegalArgumentException("Invalid custom theme id \"$id\"")
		val colors = buildJsonObject { theme.colors.forEach { (k, v) -> put(k, v) } }.toString()
		db.withTransaction { dao.upsert(ThemeEntity(id, theme.name, theme.mode, colors)) }
	}

	override suspend fun deleteTheme(id: String) = withContext(Dispatchers.IO) {
		if (Core.isThemeId(id) && !Core.isBuiltinThemeId(id)) db.withTransaction { dao.delete(id) }
	}
}

// ─── 6. RoomPromptOverrideStore (PromptOverrideStore, src/core/ports.ts:266-277) ──

class RoomPromptOverrideStore(private val db: LearnharnessDatabase) : PromptOverrideStore {
	private val dao = db.promptOverrideDao()

	override suspend fun listOverrides(): List<String> =
		withContext(Dispatchers.IO) { dao.paths().filter { Core.isValidSegmentPath(it) } }

	override suspend fun readOverride(segmentPath: String): String? = withContext(Dispatchers.IO) {
		if (!Core.isValidSegmentPath(segmentPath)) null else dao.text(segmentPath)
	}

	override suspend fun writeOverride(segmentPath: String, text: String) = withContext(Dispatchers.IO) {
		if (Core.isValidSegmentPath(segmentPath)) db.withTransaction { dao.upsert(PromptOverrideEntity(segmentPath, text)) }
	}

	override suspend fun deleteOverride(segmentPath: String) = withContext(Dispatchers.IO) {
		if (Core.isValidSegmentPath(segmentPath)) db.withTransaction { dao.delete(segmentPath) }
	}
}

// ─── 7. RoomSourceOrganizationStore (SourceOrganizationStore, src/core/ports.ts:179-182) ──

class RoomSourceOrganizationStore(private val db: LearnharnessDatabase) : SourceOrganizationStore {
	private val dao = db.sourceOrganizationDao()

	override suspend fun read(): SourceOrganization = withContext(Dispatchers.IO) {
		GraphFormat.assert(db)
		val row = dao.read() ?: return@withContext RawJson("""{"version":1,"folders":[],"placements":{}}""")
		RawJson(Core.parseSourceOrganization(row.json))
	}

	override suspend fun write(state: SourceOrganization) = withContext(Dispatchers.IO) {
		val valid = Core.parseSourceOrganization(state.text) // refuses corrupt/newer instead of overwriting
		db.withTransaction {
			GraphFormat.assert(db)
			GraphFormat.ensure(db)
			dao.write(SourceOrganizationEntity(json = valid))
		}
		Events.emit("sources-changed")
	}
}

// ─── 8. RoomPluginAgentRecordStore (PluginAgentRecordStore, ports.ts:40-46) ──

class RoomPluginAgentRecordStore(
	private val db: LearnharnessDatabase,
	override val resumeNamespace: String,
) : PluginAgentRecordStore {
	private val dao = db.pluginAgentDao()

	init { require(Regex("^[A-Za-z0-9_.-]{1,128}$").matches(resumeNamespace)) { "Invalid plugin namespace" } }

	override suspend fun list(): List<StoredPluginAgentRecord> =
		withContext(Dispatchers.IO) { dao.list(resumeNamespace).map { it.toRecord() } }

	override suspend fun get(id: String): StoredPluginAgentRecord? = withContext(Dispatchers.IO) {
		requireId(id)
		dao.get(resumeNamespace, id)?.toRecord()
	}

	override suspend fun save(record: StoredPluginAgentRecord) = withContext(Dispatchers.IO) {
		requireId(record.id)
		Core.validatePluginAgentRecord(record.json.text, record.id) // strict before write (src/store/plugin-agent-records.ts:10-24)
		db.withTransaction { dao.upsert(record.toEntity(resumeNamespace)) }
	}
}

// ─── 9. RoomPluginTaskRecordStore (PluginTaskRecordStore, ports.ts:49-53) ──

class RoomPluginTaskRecordStore(
	private val db: LearnharnessDatabase,
	private val namespace: String,
) : PluginTaskRecordStore {
	private val dao = db.pluginTaskDao()

	init { require(Regex("^[A-Za-z0-9_.-]{1,128}$").matches(namespace)) { "Invalid plugin namespace" } }

	override suspend fun list(): List<PluginTaskRecord> =
		withContext(Dispatchers.IO) { dao.list(namespace).map { it.toRecord() } }

	override suspend fun get(id: String): PluginTaskRecord? = withContext(Dispatchers.IO) {
		requireId(id)
		dao.get(namespace, id)?.toRecord()
	}

	override suspend fun save(record: PluginTaskRecord) = withContext(Dispatchers.IO) {
		requireId(record.id)
		Core.validatePluginTaskRecord(record.json.text, record.id)
		db.withTransaction { dao.upsert(record.toEntity(namespace)) }
	}
}

// ─── 10. KeystoreAuthStore lives in KeystoreAuthStore.kt ──────────────────

// ─── mapping helpers (abbreviated) ─────────────────────────────────────────

private fun JobEntity.toJobRecord(): JobRecord =
	JobRecord(id, kind, chatId, toolCallId, status, activity, createdAt, updatedAt, RawJson(recordJson))

private fun JsonObject.toJobEntity(): JobEntity = JobEntity(
	id = getValue("id").jsonPrimitive.content,
	kind = getValue("kind").jsonPrimitive.content,
	chatId = getValue("chatId").jsonPrimitive.content,
	toolCallId = getValue("toolCallId").jsonPrimitive.content,
	status = getValue("status").jsonPrimitive.content,
	activity = getValue("activity").jsonPrimitive.content,
	createdAt = getValue("createdAt").jsonPrimitive.content,
	updatedAt = getValue("updatedAt").jsonPrimitive.content,
	recordJson = toString(),
)

private fun ThemeEntity.toTheme(): Theme? = runCatching {
	require(mode == "dark" || mode == "light")
	val colors = Json.parseToJsonElement(colorsJson).jsonObject.mapValues { it.value.jsonPrimitive.content }
	Theme(ThemeFile(name, mode, colors), id, builtin = false)
}.getOrNull()

private fun StoredPluginAgentRecord.toEntity(namespace: String): PluginAgentRecordEntity =
	PluginAgentRecordEntity(namespace, id, definitionId, status, createdAt, updatedAt, json.text, resumeJson(antigravityResume))

private fun PluginAgentRecordEntity.toRecord(): StoredPluginAgentRecord =
	StoredPluginAgentRecord(id, definitionId, status, createdAt, updatedAt, RawJson(recordJson), resumeOf(resumeJson))

private fun PluginTaskRecord.toEntity(namespace: String): PluginTaskRecordEntity =
	PluginTaskRecordEntity(namespace, id, definitionId, requestId, status, createdAt, updatedAt, json.text)

private fun PluginTaskRecordEntity.toRecord(): PluginTaskRecord =
	PluginTaskRecord(id, definitionId, requestId, status, createdAt, updatedAt, RawJson(recordJson))

private const val KEY_GRAPH_FORMAT = "graph.format.version"
private const val KEY_POSITIONS_UPDATED_AT = "graph.positions.updatedAt"
private const val CURRENT_GRAPH_FORMAT_VERSION = 1

/** graph/format.json's read guard and lazy stamp (src/store/graph-format.ts). */
internal object GraphFormat {
	suspend fun assert(db: LearnharnessDatabase) {
		val v = db.metaDao().get(KEY_GRAPH_FORMAT)?.toIntOrNull() ?: return // absent = lazy v1
		if (v > CURRENT_GRAPH_FORMAT_VERSION) {
			throw IllegalStateException(
				"Graph data is stamped with format version $v, but this build understands only $CURRENT_GRAPH_FORMAT_VERSION. " +
					"The app is older than its data - upgrade the app before touching the knowledge map.",
			)
		}
	}

	suspend fun ensure(db: LearnharnessDatabase) {
		if (db.metaDao().get(KEY_GRAPH_FORMAT) == null) {
			db.metaDao().put(MetaEntity(KEY_GRAPH_FORMAT, CURRENT_GRAPH_FORMAT_VERSION.toString()))
		}
	}
}

/**
 * Placeholders for the PR-2 core port. Each mirrors the named TS function; the
 * persistence layer never re-implements domain rules.
 */
internal object Core {
	fun phaseAt3Lh(messages: List<LhMessage>): String = TODO("PR-2: src/core/phases.ts phaseAt3Lh")
	fun danglingQuestionOf(messages: List<LhMessage>): String? = TODO("PR-2: src/core/native-messages.ts danglingQuestionOf")
	fun activeProblemOf(messages: List<LhMessage>): String? = TODO("PR-2: src/core/native-messages.ts activeProblemOf")
	fun sanitizeUserSettings(json: String): String? = TODO("PR-2: src/core/settings.ts sanitizeUserSettings")
	fun fileAccessFromRecord(json: String): FileAccessResult = TODO("PR-2: src/store/settings.ts fileAccessFromRecord")
	fun parseSourceOrganization(json: String): String = TODO("PR-2: src/core/source-organization.ts parseSourceOrganization")
	fun isValidSegmentPath(path: String): Boolean = TODO("PR-2: src/core/prompt-segments.ts isValidSegmentPath")
	fun isThemeId(id: String): Boolean = TODO("PR-2: src/core/themes.ts isThemeId")
	fun isBuiltinThemeId(id: String): Boolean = TODO("PR-2: src/core/themes.ts isBuiltinThemeId")
	fun validatePluginAgentRecord(json: String, id: String): Unit = TODO("PR-2: src/store/plugin-agent-records.ts validate")
	fun validatePluginTaskRecord(json: String, id: String): Unit = TODO("PR-2: src/store/plugin-task-records.ts validate")

	sealed interface FileAccessResult {
		data class Ok(val settings: FileAccessSettings) : FileAccessResult
		data class Error(val message: String) : FileAccessResult
		companion object { fun okDefault(): FileAccessResult = Ok(FileAccessSettings(restricted = false, folders = emptyList())) }
	}
}

internal data class FileAccessSettings(val restricted: Boolean, val folders: List<String>)

/** The server event bus's Android counterpart (src/core/events.ts); PR-2 owns it. */
internal object Events {
	fun emit(type: String, payload: Any? = null) { TODO("PR-2 event bus: $type") }
}
