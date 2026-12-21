package dev.learnharness.android.persistence

import androidx.room.withTransaction
import dev.learnharness.core.ports.SettingsStore
import dev.learnharness.core.ports.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Minimal `SettingsStore` over Room (PR-3 sketch, DESIGN.md § 4.4).
 *
 * One row, one JSON column: the whole delta-shaped document is kept verbatim so
 * unknown keys from a newer app survive a round trip. The sanitizer is core
 * logic and lands with the settings screens (PR-6); this adapter only refuses
 * text that is not a JSON object, which the record type guarantees.
 */
class RoomSettingsStore(private val db: LearnharnessDatabase) : SettingsStore {
	private val dao = db.settingsDao()

	override suspend fun readSettings(): UserSettings? = withContext(Dispatchers.IO) {
		dao.read()?.let { UserSettings(it.json) }
	}

	override suspend fun writeSettings(settings: UserSettings) = withContext(Dispatchers.IO) {
		require(Json.parseToJsonElement(settings.text) is JsonObject) { "settings record must be a JSON object" }
		db.withTransaction { dao.write(SettingsRecordEntity(json = settings.text)) }
	}
}
