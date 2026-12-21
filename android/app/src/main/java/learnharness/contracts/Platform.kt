package learnharness.contracts

import java.security.MessageDigest

/**
 * Kotlin substitutes for the two known impurities in the TypeScript core
 * (`docs/android-port-plan.md`): browser storage in `keyboard.ts` and
 * `node:crypto` in `coverage.ts`.
 *
 * This is the only file in the slice that touches a JVM platform class
 * (`java.security.MessageDigest`). No Android framework type appears here or
 * anywhere else in the slice; on Android the storage seam is implemented with
 * DataStore in PR-6.
 */

// ─── src/core/keyboard.ts: localStorage ──────────────────────────────────────

/**
 * The storage seam `keyboard.ts` gets from `window.localStorage`
 * (key `lh:keymap`, the persisted key binding overrides).
 *
 * The domain never touches a Context or SharedPreferences: PR-6 provides a
 * DataStore-backed implementation of this interface. Tests use
 * [InMemoryKeyValueStore].
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

/** An in-memory [KeyValueStore] for tests and previews. */
class InMemoryKeyValueStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
    private val values = LinkedHashMap(initial)

    override fun getString(key: String): String? = values[key]

    override fun putString(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }

    fun snapshot(): Map<String, String> = values.toMap()
}

/** The storage keys the keymap module owns. */
object KeymapStorageKeys {
    /** localStorage overrides ({actionId: binding}). */
    const val KEYMAP = "lh:keymap"

    /** The change broadcast the TS module fires on `window`. */
    const val KEYMAP_CHANGED_EVENT = "lh:keymap-changed"
}

// ─── src/core/coverage.ts: node:crypto ───────────────────────────────────────

/**
 * SHA-256 hex digest, the exact operation `coverage.ts` gets from
 * `createHash("sha256")` (message fingerprints and batch tags).
 *
 * `java.security.MessageDigest` is a JDK/Android platform API, not an
 * Android framework type, and this helper keeps it out of the domain files.
 * Input is hashed as UTF-8, matching `h.update(string)` in Node.
 */
fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
    return bytes.joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
