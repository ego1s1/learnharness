package dev.learnharness.android.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * DAO sketches. The port implementations in PortAdapters.kt combine these
 * calls inside `LearnharnessDatabase.withTransaction { }`; the few @Transaction
 * default methods here are the multi-statement operations that are complete on
 * their own. All methods are suspend: nothing may run on the main thread.
 */

// ─── ChatDao (ChatStore, src/core/ports.ts:62-111) ─────────────────────────

/** Projection row for [ChatDao.messageCounts]: one chat and its message count. */
data class ChatMessageCount(val chatId: String, val messageCount: Int)

@Dao
interface ChatDao {
	// records
	@Query("SELECT * FROM chat_records WHERE id = :id")
	suspend fun record(id: String): ChatRecordEntity?

	/** Newest activity first; the id tiebreak keeps equal stamps stable. */
	@Query("SELECT * FROM chat_records ORDER BY updated_at DESC, id DESC")
	suspend fun recordsNewestFirst(): List<ChatRecordEntity>

	@Insert(onConflict = OnConflictStrategy.ABORT)
	suspend fun insertRecord(record: ChatRecordEntity)

	@Query("UPDATE chat_records SET title = :title WHERE id = :id")
	suspend fun updateTitle(id: String, title: String): Int

	@Query("UPDATE chat_records SET updated_at = :updatedAt WHERE id = :id")
	suspend fun touch(id: String, updatedAt: String): Int

	@Query("UPDATE chat_records SET settings_json = :json WHERE id = :id")
	suspend fun writeSettings(id: String, json: String): Int

	@Query("UPDATE chat_records SET tree_json = :json WHERE id = :id")
	suspend fun writeTree(id: String, json: String): Int

	@Query("SELECT resume_json FROM chat_records WHERE id = :id")
	suspend fun resume(id: String): String?

	@Query("UPDATE chat_records SET resume_json = :json WHERE id = :id")
	suspend fun writeResume(id: String, json: String?): Int

	@Query("DELETE FROM chat_records WHERE id = :id")
	suspend fun deleteRecord(id: String): Int

	// messages
	@Query("SELECT * FROM chat_message_parts WHERE chat_id = :chatId ORDER BY seq, part_no")
	suspend fun messageParts(chatId: String): List<ChatMessagePartEntity>

	/** The prefix used by saveMessages' resume-cache invalidation. */
	@Query("SELECT * FROM chat_message_parts WHERE chat_id = :chatId AND seq < :count ORDER BY seq, part_no")
	suspend fun messagePartsBefore(chatId: String, count: Int): List<ChatMessagePartEntity>

	@Query("SELECT seq FROM chat_message_parts WHERE chat_id = :chatId GROUP BY seq ORDER BY seq")
	suspend fun messageSeqs(chatId: String): List<Int>

	/** One row per chat: a message spans parts, so count sequences, not rows. */
	@Query("SELECT chat_id AS chatId, COUNT(DISTINCT seq) AS messageCount FROM chat_message_parts GROUP BY chat_id")
	suspend fun messageCounts(): List<ChatMessageCount>

	@Query("DELETE FROM chat_message_parts WHERE chat_id = :chatId")
	suspend fun deleteMessageParts(chatId: String)

	@Insert(onConflict = OnConflictStrategy.ABORT)
	suspend fun insertMessageParts(parts: List<ChatMessagePartEntity>)

	// turn / extraction usage
	/** Returns -1 on the unique (chat_id, turn_id) conflict = already appended. */
	@Insert(onConflict = OnConflictStrategy.IGNORE)
	suspend fun insertTurn(turn: ChatTurnEntity): Long

	@Query("SELECT * FROM chat_turns WHERE chat_id = :chatId ORDER BY rowId")
	suspend fun turns(chatId: String): List<ChatTurnEntity>

	@Insert(onConflict = OnConflictStrategy.IGNORE)
	suspend fun insertExtraction(entry: ChatExtractionEntity): Long

	@Query("SELECT * FROM chat_extractions WHERE chat_id = :chatId ORDER BY rowId")
	suspend fun extractions(chatId: String): List<ChatExtractionEntity>

	// image snapshots
	@Query("SELECT * FROM chat_images WHERE chat_id = :chatId")
	suspend fun images(chatId: String): List<ChatImageEntity>

	@Insert(onConflict = OnConflictStrategy.IGNORE)
	suspend fun insertImage(image: ChatImageEntity)

	@Insert(onConflict = OnConflictStrategy.ABORT)
	suspend fun insertImageParts(parts: List<ChatImagePartEntity>)

	@Query("SELECT * FROM chat_image_parts WHERE chat_id = :chatId AND snapshot_id = :snapshotId ORDER BY part_no")
	suspend fun imageParts(chatId: String, snapshotId: String): List<ChatImagePartEntity>

	// side threads
	@Query("SELECT * FROM chat_side_threads WHERE chat_id = :chatId ORDER BY position")
	suspend fun threads(chatId: String): List<ChatSideThreadEntity>

	@Query("SELECT * FROM chat_side_threads WHERE chat_id = :chatId AND thread_id = :threadId")
	suspend fun thread(chatId: String, threadId: String): ChatSideThreadEntity?

	@Query("SELECT * FROM chat_side_messages WHERE chat_id = :chatId AND thread_id = :threadId ORDER BY seq")
	suspend fun threadMessages(chatId: String, threadId: String): List<ChatSideMessageEntity>

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsertThreads(threads: List<ChatSideThreadEntity>)

	@Insert(onConflict = OnConflictStrategy.ABORT)
	suspend fun insertThreadMessages(messages: List<ChatSideMessageEntity>)

	@Query("DELETE FROM chat_side_messages WHERE chat_id = :chatId AND thread_id = :threadId")
	suspend fun deleteThreadMessages(chatId: String, threadId: String)

	/** The settlement-replacement path of saveSideAntigravityResume. */
	@Transaction
	suspend fun replaceThreadMessages(chatId: String, threadId: String, messages: List<ChatSideMessageEntity>) {
		deleteThreadMessages(chatId, threadId)
		insertThreadMessages(messages)
	}

	@Query("DELETE FROM chat_side_threads WHERE chat_id = :chatId")
	suspend fun deleteThreads(chatId: String)

	@Query("UPDATE chat_side_threads SET resume_json = :resume WHERE chat_id = :chatId AND thread_id = :threadId")
	suspend fun writeThreadResume(chatId: String, threadId: String, resume: String?)

	// composite operations

	/** The fs writeChat choke point (src/store/chats.ts:56-69) as one transaction. */
	@Transaction
	suspend fun replaceMessages(chatId: String, parts: List<ChatMessagePartEntity>, updatedAt: String, resumeJson: String?) {
		deleteMessageParts(chatId)
		insertMessageParts(parts)
		touch(chatId, updatedAt)
		writeResume(chatId, resumeJson)
	}

	@Transaction
	suspend fun appendTurnIfNew(turn: ChatTurnEntity): Boolean = insertTurn(turn) != -1L

	@Transaction
	suspend fun appendExtractionIfNew(entry: ChatExtractionEntity): Boolean = insertExtraction(entry) != -1L

	/** Replace-whole side threads: the port hands the full transformed array. */
	@Transaction
	suspend fun replaceThreads(chatId: String, threads: List<ChatSideThreadEntity>, messages: List<ChatSideMessageEntity>) {
		deleteThreads(chatId)
		upsertThreads(threads)
		insertThreadMessages(messages)
	}
}

// ─── GraphDao (GraphStore, src/core/ports.ts:121-176) ─────────────────────

@Dao
interface GraphDao {
	// nodes (duplicate ids allowed: link-appends)
	@Query("SELECT * FROM graph_nodes ORDER BY seq")
	suspend fun nodes(): List<GraphNodeEntity>

	@Query("SELECT * FROM graph_node_aliases ORDER BY node_seq, idx")
	suspend fun nodeAliases(): List<GraphNodeAliasEntity>

	@Query("SELECT * FROM graph_node_provenance ORDER BY node_seq, idx")
	suspend fun nodeProvenance(): List<GraphNodeProvenanceEntity>

	@Insert
	suspend fun insertNode(node: GraphNodeEntity): Long

	@Insert
	suspend fun insertNodeAliases(rows: List<GraphNodeAliasEntity>)

	@Insert
	suspend fun insertNodeProvenance(rows: List<GraphNodeProvenanceEntity>)

	@Query("DELETE FROM graph_nodes")
	suspend fun deleteNodes()

	// chains
	@Query("SELECT * FROM graph_chains ORDER BY seq")
	suspend fun chains(): List<GraphChainEntity>

	@Query("SELECT * FROM graph_chain_premises ORDER BY chain_seq, idx")
	suspend fun chainPremises(): List<GraphChainPremiseEntity>

	@Query("SELECT * FROM graph_chain_provenance ORDER BY chain_seq, idx")
	suspend fun chainProvenance(): List<GraphChainProvenanceEntity>

	@Insert
	suspend fun insertChain(chain: GraphChainEntity): Long

	@Insert
	suspend fun insertChainPremises(rows: List<GraphChainPremiseEntity>)

	@Insert
	suspend fun insertChainProvenance(rows: List<GraphChainProvenanceEntity>)

	@Query("DELETE FROM graph_chains")
	suspend fun deleteChains()

	// checkpoints / coverage
	@Insert
	suspend fun insertCheckpoint(row: GraphCheckpointEntity)

	@Query("SELECT * FROM graph_checkpoints ORDER BY seq")
	suspend fun checkpoints(): List<GraphCheckpointEntity>

	@Query("DELETE FROM graph_checkpoints")
	suspend fun deleteCheckpoints()

	@Insert
	suspend fun insertCoverage(row: GraphCoverageEntity)

	@Query("SELECT * FROM graph_coverage ORDER BY seq")
	suspend fun coverage(): List<GraphCoverageEntity>

	@Query("DELETE FROM graph_coverage")
	suspend fun deleteCoverage()

	// sources.json
	@Query("SELECT * FROM graph_sources")
	suspend fun sources(): List<GraphSourceEntity>

	@Query("SELECT * FROM graph_sources WHERE id = :id")
	suspend fun source(id: String): GraphSourceEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsertSource(row: GraphSourceEntity)

	/** Upsert that keeps an existing usage log (src/store/graph.ts:168-173). */
	@Query("UPDATE graph_sources SET file_path = :filePath, imported_at = :importedAt, content_fp = :contentFp WHERE id = :id")
	suspend fun updateSourceKeepingUsage(id: String, filePath: String, importedAt: String, contentFp: String?)

	@Query("UPDATE graph_sources SET extractions_json = :json WHERE id = :id")
	suspend fun writeSourceExtractions(id: String, json: String)

	@Query("DELETE FROM graph_sources WHERE id IN (:ids)")
	suspend fun deleteSources(ids: List<String>): Int

	// positions.json
	@Query("SELECT * FROM graph_positions")
	suspend fun positions(): List<GraphPositionEntity>

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsertPositions(rows: List<GraphPositionEntity>)

	@Query("DELETE FROM graph_positions")
	suspend fun deletePositions()

	// the destructive seam (src/core/ports.ts:162-175)

	@Transaction
	suspend fun replaceNodes(nodes: List<GraphNodeEntity>, aliases: List<GraphNodeAliasEntity>, provenance: List<GraphNodeProvenanceEntity>) {
		deleteNodes()
		for (node in nodes) {
			val seq = insertNode(node.copy(seq = 0))
			insertNodeAliases(aliases.filter { it.nodeSeq == node.seq }.map { it.copy(nodeSeq = seq) })
			insertNodeProvenance(provenance.filter { it.nodeSeq == node.seq }.map { it.copy(nodeSeq = seq) })
		}
	}

	@Transaction
	suspend fun replaceChains(chains: List<GraphChainEntity>, premises: List<GraphChainPremiseEntity>, provenance: List<GraphChainProvenanceEntity>) {
		deleteChains()
		for (chain in chains) {
			val seq = insertChain(chain.copy(seq = 0))
			insertChainPremises(premises.filter { it.chainSeq == chain.seq }.map { it.copy(chainSeq = seq) })
			insertChainProvenance(provenance.filter { it.chainSeq == chain.seq }.map { it.copy(chainSeq = seq) })
		}
	}

	@Transaction
	suspend fun replaceCheckpoints(rows: List<GraphCheckpointEntity>) {
		deleteCheckpoints()
		rows.forEach { insertCheckpoint(it.copy(seq = 0)) }
	}

	@Transaction
	suspend fun replaceCoverage(rows: List<GraphCoverageEntity>) {
		deleteCoverage()
		rows.forEach { insertCoverage(it.copy(seq = 0)) }
	}
}

// ─── JobDao (JobStore, src/core/ports.ts:201-216) ─────────────────────────

@Dao
interface JobDao {
	@Query("SELECT * FROM jobs WHERE id = :id")
	suspend fun job(id: String): JobEntity?

	/** Matches the fs list order (src/store/jobs.ts:92-105). */
	@Query("SELECT * FROM jobs WHERE chat_id = :chatId ORDER BY updated_at DESC")
	suspend fun jobsForChat(chatId: String): List<JobEntity>

	/** The fs store returns the newest match, not a unique one (src/store/jobs.ts:107-110). */
	@Query("SELECT * FROM jobs WHERE chat_id = :chatId AND tool_call_id = :toolCallId ORDER BY updated_at DESC LIMIT 1")
	suspend fun jobForToolCall(chatId: String, toolCallId: String): JobEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsert(job: JobEntity)

	@Query("DELETE FROM jobs WHERE chat_id = :chatId")
	suspend fun deleteForChat(chatId: String): Int
}

// ─── SettingsDao (SettingsStore, src/core/ports.ts:229-234) ───────────────

@Dao
interface SettingsDao {
	@Query("SELECT * FROM settings_record WHERE id = 1")
	suspend fun read(): SettingsRecordEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun write(row: SettingsRecordEntity)
}

// ─── ThemeDao (ThemeStore, src/core/ports.ts:244-253) ─────────────────────

@Dao
interface ThemeDao {
	@Query("SELECT * FROM themes ORDER BY id")
	suspend fun all(): List<ThemeEntity>

	@Query("SELECT * FROM themes WHERE id = :id")
	suspend fun theme(id: String): ThemeEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsert(theme: ThemeEntity)

	@Query("DELETE FROM themes WHERE id = :id")
	suspend fun delete(id: String): Int
}

// ─── PromptOverrideDao (PromptOverrideStore, src/core/ports.ts:266-277) ──

@Dao
interface PromptOverrideDao {
	@Query("SELECT segment_path FROM prompt_overrides ORDER BY segment_path")
	suspend fun paths(): List<String>

	@Query("SELECT text FROM prompt_overrides WHERE segment_path = :path")
	suspend fun text(path: String): String?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsert(row: PromptOverrideEntity)

	@Query("DELETE FROM prompt_overrides WHERE segment_path = :path")
	suspend fun delete(path: String): Int
}

// ─── SourceOrganizationDao (src/core/ports.ts:179-182) ───────────────────

@Dao
interface SourceOrganizationDao {
	@Query("SELECT * FROM source_organization WHERE id = 1")
	suspend fun read(): SourceOrganizationEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun write(row: SourceOrganizationEntity)
}

// ─── PluginAgentDao (PluginAgentRecordStore, src/core/ports.ts:40-46) ────

@Dao
interface PluginAgentDao {
	@Query("SELECT * FROM plugin_agent_records WHERE namespace = :namespace ORDER BY id")
	suspend fun list(namespace: String): List<PluginAgentRecordEntity>

	@Query("SELECT * FROM plugin_agent_records WHERE namespace = :namespace AND id = :id")
	suspend fun get(namespace: String, id: String): PluginAgentRecordEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsert(row: PluginAgentRecordEntity)
}

// ─── PluginTaskDao (PluginTaskRecordStore, src/core/ports.ts:49-53) ──────

@Dao
interface PluginTaskDao {
	@Query("SELECT * FROM plugin_task_records WHERE namespace = :namespace ORDER BY id")
	suspend fun list(namespace: String): List<PluginTaskRecordEntity>

	@Query("SELECT * FROM plugin_task_records WHERE namespace = :namespace AND id = :id")
	suspend fun get(namespace: String, id: String): PluginTaskRecordEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsert(row: PluginTaskRecordEntity)
}

// ─── AuthDao (AuthStore ciphertext rows, DESIGN.md § 5) ───────────────────

@Dao
interface AuthDao {
	@Query("SELECT * FROM auth_entries ORDER BY name")
	suspend fun all(): List<AuthEntryEntity>

	@Query("SELECT * FROM auth_entries WHERE name = :name")
	suspend fun entry(name: String): AuthEntryEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun upsert(entry: AuthEntryEntity)

	@Query("DELETE FROM auth_entries WHERE name = :name")
	suspend fun delete(name: String): Int
}

// ─── MetaDao (format stamp, positions updatedAt, render settings) ────────

@Dao
interface MetaDao {
	@Query("SELECT value FROM meta WHERE key = :key")
	suspend fun get(key: String): String?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun put(row: MetaEntity)

	@Query("SELECT * FROM graph_render_settings WHERE id = 1")
	suspend fun renderSettings(): GraphRenderSettingsEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun writeRenderSettings(row: GraphRenderSettingsEntity)
}

// ─── ImportDao (MIGRATION.md) ─────────────────────────────────────────────

@Dao
interface ImportDao {
	@Query("SELECT * FROM imports WHERE kind = :kind AND source_path = :path")
	suspend fun marker(kind: String, path: String): ImportMarkerEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun putMarker(marker: ImportMarkerEntity)

	@Insert
	suspend fun addFailure(failure: ImportFailureEntity)
}
