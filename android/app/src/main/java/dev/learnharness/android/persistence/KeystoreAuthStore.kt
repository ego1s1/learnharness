package dev.learnharness.android.persistence

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.os.Build
import androidx.room.withTransaction
import dev.learnharness.core.ports.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The AuthStore adapter (DESIGN.md § 5): AES-256-GCM ciphertext rows in Room,
 * the wrapping key in the Android Keystore. Replaces the plaintext, 0600,
 * hand-editable auth.json (src/store/auth.ts).
 *
 * Port behavior kept from src/store/auth.ts:
 *  - ordinary reads never throw; absent/corrupt = {} ("no keys yet"),
 *  - every write path does a STRICT read first and refuses to overwrite an
 *    unreadable/corrupt record as {},
 *  - reserved structured entries never appear in the ordinary projection.
 */

const val KIND_STRING = "string"
const val KIND_JSON = "json"

/** Same user-visible contract as src/store/auth.ts:36-38: no paths, no values. */
class AuthStorageError(val reason: Failure) : Exception("Authorization storage unavailable") {
	enum class Failure { UNAVAILABLE, CORRUPT, KEY_LOST }
}

/**
 * Keystore key management. One key alias per format generation; the alias is
 * stored beside every ciphertext row so a rotation can re-wrap lazily.
 */
class KeystoreKeyProvider(private val alias: String = "lh_auth_v1") {
	private val keyStore: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

	fun key(): SecretKey {
		(keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
		return generate(strongBox = false)
	}

	private fun generate(strongBox: Boolean): SecretKey {
		val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
			.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
			.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
			.setKeySize(256)
			// Background jobs and boot reads need the key without a per-use prompt;
			// the device lock is the boundary (DESIGN.md § 5.2).
			.setUserAuthenticationRequired(false)
		// Both setters are API 28; minSdk is 26 and the defaults are what we want below it.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			builder.setUnlockedDeviceRequired(false)
			if (strongBox) builder.setIsStrongBoxBacked(true)
		}
		val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
		generator.init(builder.build())
		return generator.generateKey()
	}

	fun encrypt(name: String, kind: String, plaintext: ByteArray): AuthEntryEntity {
		val cipher = Cipher.getInstance("AES/GCM/NoPadding")
		cipher.init(Cipher.ENCRYPT_MODE, key())
		cipher.updateAAD(aad(name, kind))
		val ciphertext = cipher.doFinal(plaintext)
		return AuthEntryEntity(name, kind, cipher.iv, ciphertext, alias, Instant.now().toString())
	}

	fun decrypt(row: AuthEntryEntity): ByteArray {
		try {
			val cipher = Cipher.getInstance("AES/GCM/NoPadding")
			cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, row.iv))
			cipher.updateAAD(aad(row.name, row.kind))
			return cipher.doFinal(row.ciphertext)
		} catch (e: KeyPermanentlyInvalidatedException) {
			// Factory reset / restore to a new device: the ciphertext is dead, but
			// it is NOT "no keys" - a write must refuse, a read may report none.
			throw AuthStorageError(AuthStorageError.Failure.KEY_LOST)
		}
	}

	private fun aad(name: String, kind: String): ByteArray =
		"$name\u0000$kind\u0000$alias".encodeToByteArray()
}

class KeystoreAuthStore(
	private val db: LearnharnessDatabase,
	private val keys: KeystoreKeyProvider = KeystoreKeyProvider(),
) : AuthStore {
	private val dao = db.authDao()

	/** Ordinary projection: string-kind rows only, tolerant of failures. */
	override suspend fun authVars(): Map<String, String> = withContext(Dispatchers.IO) {
		val out = LinkedHashMap<String, String>()
		for (row in dao.all()) {
			if (row.kind != KIND_STRING) continue
			runCatching { out[row.name] = keys.decrypt(row).decodeToString() }
			// A corrupt entry reads as absent, like a corrupt auth.json (src/store/auth.ts:87-94).
		}
		out
	}

	override suspend fun setAuthVar(name: String, value: String) = withContext(Dispatchers.IO) {
		requireOrdinary(name)
		db.withTransaction {
			assertExistingReadable() // never rewrite a damaged record as a one-key file (issue #523)
			val row = keys.encrypt(name, KIND_STRING, value.encodeToByteArray())
			dao.upsert(row)
		}
	}

	override suspend fun deleteAuthVar(name: String) = withContext(Dispatchers.IO) {
		requireOrdinary(name)
		db.withTransaction {
			assertExistingReadable()
			dao.delete(name) // absent = silent success, idempotent (src/store/auth.ts:119-125)
			Unit
		}
	}

	// ── reserved entries (src/store/auth.ts:128-174), not part of the port ──

	suspend fun readCustomSttAuth(): CustomSttAuth? = withContext(Dispatchers.IO) {
		val row = dao.entry(CUSTOM_STT_AUTH) ?: return@withContext null
		runCatching {
			val o = Json.parseToJsonElement(keys.decrypt(row).decodeToString()).jsonObject
			val baseUrl = o.getValue("baseUrl").jsonPrimitive.content
			val key = o.getValue("key").jsonPrimitive.content
			if (!Regex("^[!-~]{1,8192}$").matches(key)) null else CustomSttAuth(baseUrl, key)
		}.getOrNull()
	}

	suspend fun writeCustomSttAuth(credential: CustomSttAuth?) = withContext(Dispatchers.IO) {
		db.withTransaction {
			assertExistingReadable()
			if (credential == null) {
				dao.delete(CUSTOM_STT_AUTH)
			} else {
				val payload = """{"baseUrl":${JsonPrimitive(credential.baseUrl)},"key":${JsonPrimitive(credential.key)}}"""
				dao.upsert(keys.encrypt(CUSTOM_STT_AUTH, KIND_JSON, payload.encodeToByteArray()))
			}
		}
	}

	/** Strict read: any undecryptable row refuses the whole map. */
	private suspend fun assertExistingReadable() {
		for (row in dao.all()) {
			try {
				keys.decrypt(row)
			} catch (e: AuthStorageError) {
				throw e
			} catch (e: Exception) {
				throw AuthStorageError(AuthStorageError.Failure.CORRUPT)
			}
		}
	}

	/** Importer hook: the same encrypt + transaction path as setAuthVar. */
	internal suspend fun importEntry(name: String, kind: String, plaintext: ByteArray) = withContext(Dispatchers.IO) {
		db.withTransaction {
			assertExistingReadable()
			dao.upsert(keys.encrypt(name, kind, plaintext))
		}
	}

	private fun requireOrdinary(name: String) {
		// src/store/auth.ts:135-137: reserved names go through their own writers.
		if (name == CUSTOM_STT_AUTH || name == CUSTOM_BINDING || name == CUSTOM_PROVIDER_KEY) {
			throw IllegalArgumentException("Use the custom endpoint editor")
		}
	}

	companion object {
		const val CUSTOM_STT_AUTH = "LH_CUSTOM_STT_AUTH"
		const val CUSTOM_BINDING = "__learnharness_custom_provider_binding"
		/** CUSTOM_PROVIDER.envVar at this SHA; keep in sync with src/core/auth-keys.ts. */
		const val CUSTOM_PROVIDER_KEY = "LH_CUSTOM_PROVIDER_KEY"
	}
}

data class CustomSttAuth(val baseUrl: String, val key: String)

/**
 * One-time auth.json import (MIGRATION.md § 3.8). Explicit user action only:
 * never called from boot, never logs names together with values.
 */
class AuthJsonImporter(private val store: KeystoreAuthStore) {
	sealed interface Result {
		data class Imported(val entries: Int) : Result
		data object Corrupt : Result
	}

	suspend fun import(mapText: String): Result {
		val raw = runCatching { Json.parseToJsonElement(mapText).jsonObject }.getOrNull() ?: return Result.Corrupt
		var count = 0
		for ((name, value) in raw) {
			// Ordinary strings project; anything else is preserved as a JSON entry
			// exactly like the fs store preserves unknown values.
			val kind = if (value is JsonPrimitive && value.isString) KIND_STRING else KIND_JSON
			val payload = if (kind == KIND_STRING) (value as JsonPrimitive).content else value.toString()
			val bytes = payload.encodeToByteArray()
			try {
				store.importEntry(name, kind, bytes)
				count++
			} finally {
				bytes.fill(0) // best-effort; the immutable String copy cannot be wiped
			}
		}
		return Result.Imported(count)
	}
}

/** Internal hook used by the importer; see KeystoreAuthStore.importEntry. */

private fun JsonObject.getValue(key: String): JsonPrimitive = (this[key] as? JsonPrimitive)
	?: throw IllegalStateException("missing $key")
