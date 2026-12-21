package dev.learnharness.android.persistence

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity sketches. Column names are snake_case; JSON payload columns hold
 * exact JSON text (see room/Ports.kt RawJson). Shape sources are named on each
 * entity. This file is a design sketch, not compiled (no Java on this machine).
 */

// ─── chat records (src/core/contracts/chat.ts:24-54) ─────────────────────────

@Entity(
	tableName = "chat_records",
	indices = [Index(value = ["updated_at"]), Index(value = ["kind"])],
)
data class ChatRecordEntity(
	@PrimaryKey val id: String,
	val title: String,
	@ColumnInfo(name = "created_at") val createdAt: String,
	@ColumnInfo(name = "updated_at") val updatedAt: String,
	/** "teach" | "practice"; absent on disk reads as teach. */
	val kind: String,
	/** The record's schema version (CURRENT_CHAT_VERSION = 2). */
	val version: Int,
	@ColumnInfo(name = "settings_json") val settingsJson: String?,
	@ColumnInfo(name = "tree_json") val treeJson: String?,
	/** Private native resume cache; never in a public record. */
	@ColumnInfo(name = "resume_json") val resumeJson: String?,
)

/**
 * One message fragment. A message under 256 KiB is a single part; larger ones
 * are split on UTF-8 boundaries so no row exceeds the ~2 MiB CursorWindow.
 * `seq` is the array index, `message_id` the record id field.
 */
@Entity(
	tableName = "chat_message_parts",
	primaryKeys = ["chat_id", "seq", "part_no"],
	foreignKeys = [ForeignKey(
		entity = ChatRecordEntity::class,
		parentColumns = ["id"],
		childColumns = ["chat_id"],
		onDelete = ForeignKey.CASCADE,
	)],
	indices = [Index(value = ["chat_id", "message_id"])],
)
data class ChatMessagePartEntity(
	@ColumnInfo(name = "chat_id") val chatId: String,
	val seq: Int,
	@ColumnInfo(name = "part_no") val partNo: Int,
	@ColumnInfo(name = "message_id") val messageId: String,
	/** Exact JSON text of this fragment of the message element. */
	val text: String,
)

/** Append-only turn log; unique (chat_id, turn_id) replaces the fs array scan. */
@Entity(
	tableName = "chat_turns",
	indices = [Index(value = ["chat_id", "turn_id"], unique = true)],
	foreignKeys = [ForeignKey(
		entity = ChatRecordEntity::class,
		parentColumns = ["id"],
		childColumns = ["chat_id"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class ChatTurnEntity(
	@PrimaryKey(autoGenerate = true) val rowId: Long = 0,
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "turn_id") val turnId: String,
	/** Exact TurnUsage JSON. */
	val json: String,
)

/** Append-only extraction log; unique (chat_id, started_at). */
@Entity(
	tableName = "chat_extractions",
	indices = [Index(value = ["chat_id", "started_at"], unique = true)],
	foreignKeys = [ForeignKey(
		entity = ChatRecordEntity::class,
		parentColumns = ["id"],
		childColumns = ["chat_id"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class ChatExtractionEntity(
	@PrimaryKey(autoGenerate = true) val rowId: Long = 0,
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "started_at") val startedAt: Long,
	val json: String,
)

/** src/core/contracts/chat.ts:328-333, metadata only; bytes are chunked below. */
@Entity(
	tableName = "chat_images",
	primaryKeys = ["chat_id", "snapshot_id"],
	foreignKeys = [ForeignKey(
		entity = ChatRecordEntity::class,
		parentColumns = ["id"],
		childColumns = ["chat_id"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class ChatImageEntity(
	@ColumnInfo(name = "chat_id") val chatId: String,
	/** sha256 hex of the decoded image. */
	@ColumnInfo(name = "snapshot_id") val snapshotId: String,
	@ColumnInfo(name = "mime_type") val mimeType: String,
	val width: Int,
	val height: Int,
)

/** Decoded image bytes, chunked for the CursorWindow limit. */
@Entity(
	tableName = "chat_image_parts",
	primaryKeys = ["chat_id", "snapshot_id", "part_no"],
	foreignKeys = [ForeignKey(
		entity = ChatImageEntity::class,
		parentColumns = ["chat_id", "snapshot_id"],
		childColumns = ["chat_id", "snapshot_id"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class ChatImagePartEntity(
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "snapshot_id") val snapshotId: String,
	@ColumnInfo(name = "part_no") val partNo: Int,
	val data: ByteArray,
)

/** src/core/contracts/chat.ts:152-162 plus the private resume cache. */
@Entity(
	tableName = "chat_side_threads",
	primaryKeys = ["chat_id", "thread_id"],
	foreignKeys = [ForeignKey(
		entity = ChatRecordEntity::class,
		parentColumns = ["id"],
		childColumns = ["chat_id"],
		onDelete = ForeignKey.CASCADE,
	)],
	indices = [Index(value = ["chat_id", "position"])],
)
data class ChatSideThreadEntity(
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "thread_id") val threadId: String,
	/** Array order in the stored record. */
	val position: Int,
	val open: Boolean,
	@ColumnInfo(name = "created_at") val createdAt: String,
	@ColumnInfo(name = "anchor_json") val anchorJson: String,
	@ColumnInfo(name = "context_snapshot_json") val contextSnapshotJson: String?,
	/** The compare-and-save barrier's expected value. */
	@ColumnInfo(name = "resume_json") val resumeJson: String?,
)

@Entity(
	tableName = "chat_side_messages",
	primaryKeys = ["chat_id", "thread_id", "seq"],
	foreignKeys = [ForeignKey(
		entity = ChatSideThreadEntity::class,
		parentColumns = ["chat_id", "thread_id"],
		childColumns = ["chat_id", "thread_id"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class ChatSideMessageEntity(
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "thread_id") val threadId: String,
	val seq: Int,
	@ColumnInfo(name = "message_json") val messageJson: String,
)

// ─── jobs (src/core/contracts/jobs.ts:34-61) ────────────────────────────────

/**
 * Indexed columns are derived from `record_json` in the same transaction.
 * No unique index on (chat_id, tool_call_id): the fs store never enforced one,
 * and findJobByToolCallId returns the newest match (src/store/jobs.ts:107-110).
 */
@Entity(
	tableName = "jobs",
	indices = [
		Index(value = ["chat_id", "updated_at"]),
		Index(value = ["chat_id", "tool_call_id"]),
		Index(value = ["status"]),
	],
)
data class JobEntity(
	@PrimaryKey val id: String,
	val kind: String,
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "tool_call_id") val toolCallId: String,
	val status: String,
	val activity: String,
	@ColumnInfo(name = "created_at") val createdAt: String,
	@ColumnInfo(name = "updated_at") val updatedAt: String,
	/** Exact JobRecord JSON. */
	@ColumnInfo(name = "record_json") val recordJson: String,
)

// ─── graph ledgers (src/core/contracts/graph.ts:113-156) ────────────────────
// seq preserves append order. NO unique constraint on id: a later node line for
// the same id is a link-append, and chains merge by (premises, conclusion).

@Entity(tableName = "graph_nodes", indices = [Index(value = ["id"])])
data class GraphNodeEntity(
	@PrimaryKey(autoGenerate = true) val seq: Long = 0,
	val id: String,
	val name: String,
	val statement: String,
	@ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(
	tableName = "graph_node_aliases",
	primaryKeys = ["node_seq", "idx"],
	foreignKeys = [ForeignKey(
		entity = GraphNodeEntity::class,
		parentColumns = ["seq"],
		childColumns = ["node_seq"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class GraphNodeAliasEntity(
	@ColumnInfo(name = "node_seq") val nodeSeq: Long,
	val idx: Int,
	val alias: String,
)

@Entity(
	tableName = "graph_node_provenance",
	primaryKeys = ["node_seq", "idx"],
	foreignKeys = [ForeignKey(
		entity = GraphNodeEntity::class,
		parentColumns = ["seq"],
		childColumns = ["node_seq"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class GraphNodeProvenanceEntity(
	@ColumnInfo(name = "node_seq") val nodeSeq: Long,
	val idx: Int,
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "message_id") val messageId: String,
)

@Entity(tableName = "graph_chains", indices = [Index(value = ["id"])])
data class GraphChainEntity(
	@PrimaryKey(autoGenerate = true) val seq: Long = 0,
	val id: String,
	val conclusion: String,
	@ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(
	tableName = "graph_chain_premises",
	primaryKeys = ["chain_seq", "idx"],
	foreignKeys = [ForeignKey(
		entity = GraphChainEntity::class,
		parentColumns = ["seq"],
		childColumns = ["chain_seq"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class GraphChainPremiseEntity(
	@ColumnInfo(name = "chain_seq") val chainSeq: Long,
	val idx: Int,
	@ColumnInfo(name = "node_id") val nodeId: String,
)

@Entity(
	tableName = "graph_chain_provenance",
	primaryKeys = ["chain_seq", "idx"],
	foreignKeys = [ForeignKey(
		entity = GraphChainEntity::class,
		parentColumns = ["seq"],
		childColumns = ["chain_seq"],
		onDelete = ForeignKey.CASCADE,
	)],
)
data class GraphChainProvenanceEntity(
	@ColumnInfo(name = "chain_seq") val chainSeq: Long,
	val idx: Int,
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "message_id") val messageId: String,
)

@Entity(tableName = "graph_checkpoints")
data class GraphCheckpointEntity(
	@PrimaryKey(autoGenerate = true) val seq: Long = 0,
	@ColumnInfo(name = "chat_id") val chatId: String,
	@ColumnInfo(name = "folded_at") val foldedAt: String,
)

@Entity(tableName = "graph_coverage")
data class GraphCoverageEntity(
	@PrimaryKey(autoGenerate = true) val seq: Long = 0,
	@ColumnInfo(name = "chat_id") val chatId: String,
	val fp: String,
	val tokens: Int,
	@ColumnInfo(name = "folded_at") val foldedAt: String,
)

/** sources.json entry (src/core/contracts/graph.ts:80-92). */
@Entity(tableName = "graph_sources")
data class GraphSourceEntity(
	@PrimaryKey val id: String,
	@ColumnInfo(name = "file_path") val filePath: String,
	@ColumnInfo(name = "imported_at") val importedAt: String,
	@ColumnInfo(name = "content_fp") val contentFp: String?,
	/** Exact ExtractionRunUsage array JSON; preserved by upsert. */
	@ColumnInfo(name = "extractions_json") val extractionsJson: String,
)

/** positions.json map (src/core/contracts/graph.ts:329-332); updatedAt in meta. */
@Entity(tableName = "graph_positions")
data class GraphPositionEntity(
	@PrimaryKey @ColumnInfo(name = "node_id") val nodeId: String,
	val x: Double,
	val y: Double,
)

// ─── graph sidecars ────────────────────────────────────────────────────────

/** Render settings (src/store/render-settings.ts), one row. */
@Entity(tableName = "graph_render_settings")
data class GraphRenderSettingsEntity(
	@PrimaryKey val id: Int = 1,
	val json: String,
)

// ─── settings, themes, prompts, source organization ─────────────────────────

/** THE settings record as one JSON document (src/core/settings.ts:559-576). */
@Entity(tableName = "settings_record")
data class SettingsRecordEntity(
	@PrimaryKey val id: Int = 1,
	val json: String,
)

/** src/core/themes.ts:64-75. */
@Entity(tableName = "themes")
data class ThemeEntity(
	@PrimaryKey val id: String,
	val name: String,
	val mode: String,
	@ColumnInfo(name = "colors_json") val colorsJson: String,
)

/** src/core/prompt-segments.ts paths, POSIX-relative. */
@Entity(tableName = "prompt_overrides")
data class PromptOverrideEntity(
	@PrimaryKey @ColumnInfo(name = "segment_path") val segmentPath: String,
	val text: String,
)

/** source-organization.json, one document (src/core/source-organization.ts). */
@Entity(tableName = "source_organization")
data class SourceOrganizationEntity(
	@PrimaryKey val id: Int = 1,
	val json: String,
)

// ─── plugin records (src/store/plugin-*-records.ts) ────────────────────────

@Entity(
	tableName = "plugin_agent_records",
	primaryKeys = ["namespace", "id"],
	indices = [Index(value = ["namespace", "definition_id"])],
)
data class PluginAgentRecordEntity(
	val namespace: String,
	val id: String,
	@ColumnInfo(name = "definition_id") val definitionId: String,
	val status: String,
	@ColumnInfo(name = "created_at") val createdAt: String,
	@ColumnInfo(name = "updated_at") val updatedAt: String,
	@ColumnInfo(name = "record_json") val recordJson: String,
	@ColumnInfo(name = "resume_json") val resumeJson: String?,
)

@Entity(
	tableName = "plugin_task_records",
	primaryKeys = ["namespace", "id"],
	indices = [Index(value = ["namespace", "request_id"])],
)
data class PluginTaskRecordEntity(
	val namespace: String,
	val id: String,
	@ColumnInfo(name = "definition_id") val definitionId: String,
	@ColumnInfo(name = "request_id") val requestId: String,
	val status: String,
	@ColumnInfo(name = "created_at") val createdAt: String,
	@ColumnInfo(name = "updated_at") val updatedAt: String,
	@ColumnInfo(name = "record_json") val recordJson: String,
)

// ─── auth ciphertext (DESIGN.md § 5) ───────────────────────────────────────

/**
 * AES-GCM ciphertext per entry. The wrapping key lives in the Android Keystore
 * (alias `lh_auth_v1`) and never in this table. AAD binds name+kind+alias.
 */
@Entity(tableName = "auth_entries")
data class AuthEntryEntity(
	@PrimaryKey val name: String,
	/** "string" (ordinary env-style key) or "json" (reserved structured entry). */
	val kind: String,
	val iv: ByteArray,
	val ciphertext: ByteArray,
	@ColumnInfo(name = "key_alias") val keyAlias: String,
	@ColumnInfo(name = "updated_at") val updatedAt: String,
)

// ─── infrastructure ───────────────────────────────────────────────────────

/** Small singletons: graph format version, positions updatedAt, import state. */
@Entity(tableName = "meta")
data class MetaEntity(
	@PrimaryKey val key: String,
	val value: String,
)

/** MIGRATION.md § 4 idempotency markers. */
@Entity(tableName = "imports", primaryKeys = ["kind", "source_path"])
data class ImportMarkerEntity(
	val kind: String,
	@ColumnInfo(name = "source_path") val sourcePath: String,
	val sha256: String,
	@ColumnInfo(name = "imported_at") val importedAt: String,
	val status: String,
	@ColumnInfo(name = "counts_json") val countsJson: String?,
)

/** MIGRATION.md § 5; never stores raw source content. */
@Entity(tableName = "import_failures")
data class ImportFailureEntity(
	@PrimaryKey(autoGenerate = true) val id: Long = 0,
	val kind: String,
	@ColumnInfo(name = "source_path") val sourcePath: String,
	@ColumnInfo(name = "reason_code") val reasonCode: String,
	@ColumnInfo(name = "reason_text") val reasonText: String,
	val at: String,
)
