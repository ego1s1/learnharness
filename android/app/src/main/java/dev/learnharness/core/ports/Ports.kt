package dev.learnharness.core.ports

import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSettings

/**
 * Minimal storage ports for the round-2 integration (from the PR-3 sketches).
 *
 * The PR-2 contracts (`learnharness.contracts`) are the domain shapes. This
 * layer stores exact JSON text so a projection into a contract is lossless on
 * the read path and never re-serializes a stored document. Only the stores
 * wired so far are declared: ChatStore, SettingsStore and AuthStore. Graph,
 * theme, prompt, plugin and job ports stay in the PR-3 sketch until their
 * owning PRs land.
 *
 * Every disk-touching method is `suspend`: Android must never block the main
 * thread (the desktop ports are synchronous only because Node's fs blocks one
 * event loop).
 */

/** Exact JSON text. Never re-serialized for storage or comparison. */
@JvmInline
value class RawJson(val text: String)

/** The chat record this build writes and understands (PR-2 constant). */
const val CURRENT_CHAT_VERSION: Int = 2

// ─── chat records ────────────────────────────────────────────────────────────

data class ImageSnapshot(
	val mimeType: String,
	val data: String,
	val width: Int,
	val height: Int,
)

/** One billed turn; [id] is the idempotency key and [json] the exact entry. */
data class TurnUsage(val id: String, val json: RawJson)

/** One extraction run; [startedAt] is the idempotency key. */
data class ExtractionRunUsage(val startedAt: Long, val json: RawJson)

/**
 * Storage view of one chat. Messages stay exact JSON text; typed logs keep
 * their idempotency key beside the verbatim payload.
 */
data class ChatRecord(
	val id: String,
	val title: String,
	val createdAt: String,
	val updatedAt: String,
	val messages: List<RawJson> = emptyList(),
	val imageSnapshots: Map<String, ImageSnapshot> = emptyMap(),
	val kind: ChatKind = ChatKind.TEACH,
	val tree: RawJson? = null,
	val turns: List<TurnUsage> = emptyList(),
	val extractions: List<ExtractionRunUsage> = emptyList(),
	val settings: ChatSettings? = null,
	/** Absence on disk reads as the legacy version 1. */
	val version: Int = 1,
)

// ─── settings ─────────────────────────────────────────────────────────────

/** The whole delta-shaped settings document, sanitized by core (PR-6). */
typealias UserSettings = RawJson

// ─── the three ports wired in this round ─────────────────────────────────

interface ChatStore {
	suspend fun createChat(title: String, kind: ChatKind = ChatKind.TEACH): ChatRecord
	suspend fun getChat(id: String): ChatRecord?
	suspend fun saveMessages(id: String, messages: List<RawJson>)
	suspend fun saveImageSnapshot(id: String, snapshotId: String, image: ImageSnapshot)
	suspend fun saveTree(id: String, tree: RawJson)
	suspend fun appendTurnUsage(id: String, entry: TurnUsage)
	suspend fun appendExtractionUsage(id: String, entry: ExtractionRunUsage)
	suspend fun saveSettings(id: String, settings: ChatSettings)
	suspend fun renameChat(id: String, title: String): ChatRecord
	suspend fun deleteChat(id: String): Boolean
}

interface SettingsStore {
	suspend fun readSettings(): UserSettings?
	suspend fun writeSettings(settings: UserSettings)
}

interface AuthStore {
	suspend fun authVars(): Map<String, String>
	suspend fun setAuthVar(name: String, value: String)
	suspend fun deleteAuthVar(name: String)
}
