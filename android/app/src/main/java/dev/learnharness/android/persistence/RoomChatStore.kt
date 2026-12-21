package dev.learnharness.android.persistence

import androidx.room.withTransaction
import dev.learnharness.core.ports.ChatRecord
import dev.learnharness.core.ports.ChatStore
import dev.learnharness.core.ports.CURRENT_CHAT_VERSION
import dev.learnharness.core.ports.ExtractionRunUsage
import dev.learnharness.core.ports.ImageSnapshot
import dev.learnharness.core.ports.RawJson
import dev.learnharness.core.ports.TurnUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSettings
import learnharness.contracts.ChatSummary
import learnharness.contracts.Phase3
import learnharness.contracts.ServerEvent
import learnharness.contracts.ServerEventBus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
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
 * Minimal `ChatStore` over Room (from the PR-3 sketch).
 *
 * Implemented: create, read, message replacement, image snapshots, plan tree,
 * chat settings, the two append-only usage logs, rename, delete, and the
 * session-list summary. Deferred to the PR that owns them: side threads and
 * the Antigravity resume barrier (`updateSideChats`,
 * `saveSideAntigravityResume`, ...), and the transcript-derived summary fields
 * (`phase`, `pendingQuestion`, `pendingProblem`), which need the PR-5
 * projections and read as their empty values here.
 *
 * Exactness rules kept from the design:
 *  - message/tree/usage JSON text is stored verbatim, never re-serialized;
 *  - every read-modify-write runs in one `withTransaction`;
 *  - events are emitted after the transaction commits.
 */
class RoomChatStore(
	private val db: LearnharnessDatabase,
	private val events: ServerEventBus? = null,
) : ChatStore {
	private val dao = db.chatDao()

	override suspend fun createChat(title: String, kind: ChatKind): ChatRecord = withContext(Dispatchers.IO) {
		val now = nowIso()
		val record = ChatRecord(
			id = newChatId(),
			title = title.trim().ifEmpty { "Untitled session" },
			createdAt = now,
			updatedAt = now,
			kind = kind,
			version = CURRENT_CHAT_VERSION,
		)
		db.withTransaction {
			dao.insertRecord(
				ChatRecordEntity(
					id = record.id,
					title = record.title,
					createdAt = record.createdAt,
					updatedAt = record.updatedAt,
					kind = kind.wire,
					version = record.version,
					settingsJson = null,
					treeJson = null,
					resumeJson = null,
				),
			)
		}
		events?.emit(ServerEvent.ChatsChanged)
		record
	}

	override suspend fun getChat(id: String): ChatRecord? = withContext(Dispatchers.IO) {
		val row = dao.record(id) ?: return@withContext null
		// A downgraded app refuses a record stamped newer than this build.
		if (row.version > CURRENT_CHAT_VERSION) return@withContext null
		val images = dao.images(id).associate { image ->
			val bytes = ByteArrayOutputStream()
			for (part in dao.imageParts(id, image.snapshotId)) bytes.write(part.data)
			image.snapshotId to ImageSnapshot(
				mimeType = image.mimeType,
				data = Base64.getEncoder().encodeToString(bytes.toByteArray()),
				width = image.width,
				height = image.height,
			)
		}
		ChatRecord(
			id = row.id,
			title = row.title,
			createdAt = row.createdAt,
			updatedAt = row.updatedAt,
			messages = joinParts(dao.messageParts(id)).map(::RawJson),
			imageSnapshots = images,
			kind = ChatKind.fromWire(row.kind) ?: ChatKind.TEACH,
			tree = row.treeJson?.let(::RawJson),
			turns = dao.turns(id).map { TurnUsage(it.turnId, RawJson(it.json)) },
			extractions = dao.extractions(id).map { ExtractionRunUsage(it.startedAt, RawJson(it.json)) },
			settings = row.settingsJson?.let(::parseChatSettings),
			version = row.version,
		)
	}

	/**
	 * All sessions, newest activity first (the sidebar's list view:
	 * src/store/chats.ts:183-234).
	 *
	 * This is the storage half of the summary: identity, kind, message count,
	 * settings and timestamps. The transcript-derived fields (`phase`,
	 * `pendingQuestion`, `pendingProblem`) need the PR-5 projections and stay at
	 * their empty values, so a row never claims a state it did not derive.
	 * Records stamped newer than this build are skipped, exactly as in [getChat].
	 */
	suspend fun listChats(): List<ChatSummary> = withContext(Dispatchers.IO) {
		val counts = dao.messageCounts().associate { it.chatId to it.messageCount }
		dao.recordsNewestFirst()
			.filter { it.version <= CURRENT_CHAT_VERSION }
			.map { row ->
				ChatSummary(
					id = row.id,
					title = row.title,
					createdAt = row.createdAt,
					updatedAt = row.updatedAt,
					kind = ChatKind.fromWire(row.kind) ?: ChatKind.TEACH,
					messageCount = counts[row.id] ?: 0,
					phase = Phase3.PROBE,
					pendingQuestion = false,
					pendingProblem = false,
					settings = row.settingsJson?.let(::parseChatSettings),
				)
			}
	}

	override suspend fun saveMessages(id: String, messages: List<RawJson>) = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			// The resume cache is not wired yet: keep whatever is stored rather
			// than clearing a reference this adapter does not manage.
			val resume = dao.resume(id)
			val parts = messages.flatMapIndexed { seq, message ->
				fragment(id, seq, messageIdOf(message.text), message.text)
			}
			dao.replaceMessages(id, parts, nowIso(), resume)
		}
	}

	override suspend fun saveImageSnapshot(id: String, snapshotId: String, image: ImageSnapshot) = withContext(Dispatchers.IO) {
		val bytes = Base64.getDecoder().decode(image.data)
		val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
			.joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
		if (!Regex("^[a-f0-9]{64}$").matches(snapshotId) || digest != snapshotId) {
			throw IllegalArgumentException("Invalid image snapshot identity")
		}
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			if (dao.images(id).any { it.snapshotId == snapshotId }) return@withTransaction
			dao.insertImage(ChatImageEntity(id, snapshotId, image.mimeType, image.width, image.height))
			val parts = bytes.toList().chunked(PART_BYTES).mapIndexed { index, chunk ->
				ChatImagePartEntity(id, snapshotId, index, chunk.toByteArray())
			}
			dao.insertImageParts(parts)
		}
	}

	override suspend fun saveTree(id: String, tree: RawJson) = withContext(Dispatchers.IO) {
		db.withTransaction {
			// Deliberately no updatedAt bump (src/store/chats.ts:361-369).
			if (dao.writeTree(id, tree.text) == 0) throw NoSuchElementException("Chat not found: $id")
		}
	}

	override suspend fun appendTurnUsage(id: String, entry: TurnUsage) = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			dao.appendTurnIfNew(ChatTurnEntity(chatId = id, turnId = entry.id, json = entry.json.text))
			Unit
		}
	}

	override suspend fun appendExtractionUsage(id: String, entry: ExtractionRunUsage) = withContext(Dispatchers.IO) {
		db.withTransaction {
			dao.record(id) ?: throw NoSuchElementException("Chat not found: $id")
			dao.appendExtractionIfNew(ChatExtractionEntity(chatId = id, startedAt = entry.startedAt, json = entry.json.text))
			Unit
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
		events?.emit(ServerEvent.ChatsChanged)
		checkNotNull(getChat(id))
	}

	override suspend fun deleteChat(id: String): Boolean = withContext(Dispatchers.IO) {
		val removed = db.withTransaction { dao.deleteRecord(id) } > 0
		if (removed) events?.emit(ServerEvent.ChatsChanged)
		removed
	}
}

// ─── shared helpers (from the PR-3 sketch) ───────────────────────────────

private const val PART_BYTES = 256 * 1024

/** Fixed millisecond ISO-8601 UTC, matching `new Date().toISOString()`. */
private val ISO: DateTimeFormatter =
	DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

private fun nowIso(): String = ISO.format(Instant.now())

/** Same id grammar as src/store/chats.ts:41. */
private fun newChatId(): String =
	"chat_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(8)}"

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
	Json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.content
}.getOrNull() ?: ""

private fun parseChatSettings(text: String): ChatSettings? = runCatching {
	ContractJson.chatSettings(Json.parseToJsonElement(text).jsonObject)
}.getOrNull()

private fun encodeChatSettings(settings: ChatSettings): String = buildJsonObject {
	settings.model?.let { model ->
		put("model", buildJsonObject { put("provider", model.provider); put("id", model.id) })
	}
	settings.thinkingLevel?.let { put("thinkingLevel", it.wire) }
}.toString()
