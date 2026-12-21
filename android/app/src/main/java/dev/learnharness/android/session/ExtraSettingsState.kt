package dev.learnharness.android.session

import dev.learnharness.core.ports.SettingsStore
import dev.learnharness.core.ports.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.Locale

/**
 * Settings state for the remaining Android parity slice (audit rows 20-26):
 * the keyboard shortcut sheet and the installed-plugin list.
 *
 * It follows [SettingsState] exactly - same [SettingsStore], same document
 * discipline, same mutex - and only adds the two sections that slice is
 * missing:
 *
 * - **Keyboard.** The rows are a fixed subset of the desktop registry
 *   (`src/core/keyboard.ts`, [ANDROID_SHORTCUTS]): the actions that make sense
 *   on a phone with a hardware keyboard - new session, open settings, session
 *   search, the sessions sidebar, dictation. Labels and default bindings copy
 *   the registry verbatim. Each row has an enable toggle persisted as
 *   `keyboard.disabled.<action> = true` in the settings document; absence
 *   means enabled, so re-enabling removes the entry and an untouched document
 *   stays untouched (the desktop keymap's overrides-only discipline, moved
 *   from localStorage to the settings document because Android has none).
 *
 *   Rebinding is deliberately NOT modeled: there is no key dispatcher on
 *   Android yet to consume an override, and a binding editor without one
 *   would be a dead control. The binding is therefore read-only, which also
 *   means duplicate-assignment validation has no path to guard - no code can
 *   assign a binding.
 *
 * - **Plugins.** The installed roster (id, display name) comes through
 *   [PluginRecordSource] and the enable flags persist as
 *   `plugins.enabled.<id> = <boolean>` in the settings document, mirroring
 *   the desktop `plugins-state.json` semantics (absence = disabled, an
 *   explicit false is kept). The list itself is read-only - this slice can
 *   install nothing. The Room plugin tables (`PluginAgentDao`,
 *   `PluginTaskDao`, the Android side of `PluginAgentRecordStore` /
 *   `PluginTaskRecordStore`) hold per-plugin agent and task payloads keyed by
 *   an opaque namespace, not the installed roster; the roster adapter lands
 *   with the plugin host (PR-9), so this holder takes the roster through the
 *   seam instead of pretending a record table is a plugin registry.
 *
 * Every write merges ONE field into the last document read or written
 * ([mergeShortcutEnabled], [mergePluginEnabled]) and stores the whole document
 * again, so unknown top-level keys, unknown section keys and every other
 * settings section survive verbatim. A malformed document loads the defaults,
 * exactly like [SettingsState] (the text is kept unreadable, never guessed
 * at). Writes are serialized with a mutex and the holder is confined to the
 * dispatcher of the scope it is given.
 */

/** The plugin roster could not be read; the plugin list stays empty. */
const val PLUGIN_LIST_ERROR: String = "Could not list installed plugins."

/** A toggle named an action outside [ANDROID_SHORTCUTS]. */
const val SHORTCUT_UNKNOWN_ERROR: String = "Unknown shortcut."

/** A toggle named a plugin that is not in the loaded roster. */
const val PLUGIN_UNKNOWN_ERROR: String = "Unknown plugin."

// ─── shortcut catalog (src/core/keyboard.ts, Android-relevant subset) ─────

/**
 * One registry action as the Android sheet shows it: [action] is the desktop
 * [KeyAction] wire id, [label] its cheat-sheet name, [binding] its normalized
 * default chord and [scope] its registry scope.
 */
data class AndroidShortcut(
    val action: String,
    val label: String,
    val binding: String,
    val scope: String,
)

/**
 * The subset of `KEYBOARD_ACTIONS` this build exposes, in registry order.
 * "Search sessions" ([action] `sessions-search`) is the desktop's focus-search
 * action; the sidebar row is its Android equivalent.
 */
val ANDROID_SHORTCUTS: List<AndroidShortcut> = listOf(
    AndroidShortcut("toggle-dictation", "Toggle dictation", "mod+d", "global"),
    AndroidShortcut("open-settings", "Open settings", "mod+,", "global"),
    AndroidShortcut("toggle-sidebar", "Toggle sessions sidebar", "mod+b", "global"),
    AndroidShortcut("sessions-search", "Search sessions", "mod+shift+f", "global"),
    AndroidShortcut("new-session", "New session", "mod+n", "global"),
)

/** Named keys rendered like the desktop cheat sheet; everything else uppercases. */
private val SHORTCUT_KEY_NAMES: Map<String, String> = mapOf(
    "arrowup" to "↑",
    "arrowdown" to "↓",
    "arrowleft" to "←",
    "arrowright" to "→",
    "enter" to "Enter",
    "tab" to "Tab",
    "escape" to "Esc",
    "space" to "Space",
)

/**
 * A normalized binding for display: "mod+shift+f" -> "Ctrl+Shift+F",
 * "mod+," -> "Ctrl+,", "" -> "Unbound". Android's mod is Ctrl (the desktop
 * formatter shows ⌘ on macOS); the chord itself is the registry's.
 */
fun formatShortcut(binding: String): String {
    val trimmed = binding.trim()
    if (trimmed.isEmpty()) return "Unbound"
    return trimmed.split("+").joinToString("+") { part ->
        when (part) {
            "mod" -> "Ctrl"
            "alt" -> "Alt"
            "shift" -> "Shift"
            else -> SHORTCUT_KEY_NAMES[part] ?: part.uppercase(Locale.ROOT)
        }
    }
}

// ─── section views ────────────────────────────────────────────────────────

/** One shortcut row: the registry definition plus its stored enable flag. */
data class ShortcutView(
    val action: String,
    val label: String,
    val binding: String,
    val scope: String,
    val enabled: Boolean = true,
) {
    /** The chord formatted for the row, or "Unbound". */
    val display: String get() = formatShortcut(binding)
}

/** One installed plugin as the roster seam reports it. */
data class PluginRecord(
    val id: String,
    val name: String,
)

/**
 * The installed-plugin roster seam. The desktop's roster is the plugin host's
 * directory scan; on Android the host does not exist yet, so this slice reads
 * the roster through here and a Room-backed adapter can implement it later
 * without touching this holder.
 */
interface PluginRecordSource {
    suspend fun installedPlugins(): List<PluginRecord>
}

/** One plugin row: identity from the roster, enable flag from the document. */
data class PluginRowView(
    val id: String,
    val name: String,
    val enabled: Boolean = false,
)

/** Everything the two extra settings sections draw. */
data class ExtraSettingsUiState(
    /** True once the first load finished (successfully or not). */
    val loaded: Boolean = false,
    val shortcuts: List<ShortcutView> = ANDROID_SHORTCUTS.map {
        ShortcutView(action = it.action, label = it.label, binding = it.binding, scope = it.scope)
    },
    val plugins: List<PluginRowView> = emptyList(),
    /** The last rejected input or failed store operation; null when clean. */
    val error: String? = null,
)

// ─── the holder ──────────────────────────────────────────────────────────

class ExtraSettingsState(
    private val settingsStore: SettingsStore,
    private val pluginRecords: PluginRecordSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(ExtraSettingsUiState())
    val state: StateFlow<ExtraSettingsUiState> = _state.asStateFlow()

    /** The last settings document read or written; every save merges into it. */
    private var document: JsonObject? = null

    private var loadJob: Job? = null
    private val saveMutex = Mutex()

    /**
     * Reads the settings document and the plugin roster into [state]. A
     * missing or malformed document loads the defaults; a failed settings
     * read or roster read keeps the defaults and reports the failure
     * ([SETTINGS_LOAD_ERROR], [PLUGIN_LIST_ERROR]). A newer load cancels a
     * pending one.
     */
    fun load() {
        loadJob?.cancel()
        loadJob = scope.launch {
            var error: String? = null
            val raw = try {
                settingsStore.readSettings()?.text
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = SETTINGS_LOAD_ERROR
                null
            }
            val parsed = raw?.let(::parseDocument)
            document = parsed
            val plugins = try {
                pluginRecords.installedPlugins()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = error ?: PLUGIN_LIST_ERROR
                emptyList()
            }
            _state.value = project(parsed, plugins).copy(loaded = true, error = error)
        }
    }

    /** Drops the last error line (the screen's dismiss). */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /**
     * Enables or disables one catalog shortcut. Enabling removes the stored
     * override (the default is enabled); an action outside [ANDROID_SHORTCUTS]
     * is refused without a write.
     */
    fun setShortcutEnabled(action: String, enabled: Boolean): Boolean {
        if (ANDROID_SHORTCUTS.none { it.action == action }) return fail(SHORTCUT_UNKNOWN_ERROR)
        _state.update { current ->
            current.copy(
                shortcuts = current.shortcuts.map { row ->
                    if (row.action == action) row.copy(enabled = enabled) else row
                },
                error = null,
            )
        }
        persist { mergeShortcutEnabled(it, action, enabled) }
        return true
    }

    /**
     * Enables or disables one loaded plugin. The flag is written explicitly in
     * both directions (the desktop plugins-state map keeps false too); an id
     * outside the loaded roster is refused without a write.
     */
    fun setPluginEnabled(id: String, enabled: Boolean): Boolean {
        if (_state.value.plugins.none { it.id == id }) return fail(PLUGIN_UNKNOWN_ERROR)
        _state.update { current ->
            current.copy(
                plugins = current.plugins.map { row ->
                    if (row.id == id) row.copy(enabled = enabled) else row
                },
                error = null,
            )
        }
        persist { mergePluginEnabled(it, id, enabled) }
        return true
    }

    // ─── internals ───────────────────────────────────────────────────

    private fun fail(message: String): Boolean {
        _state.update { it.copy(error = message) }
        return false
    }

    /**
     * Merges [change] into the latest document and saves it whole. The change
     * runs inside the lock, so it always sees the newest document; a failed
     * save keeps the old document and the visible value (the next save
     * retries it).
     */
    private fun persist(change: (JsonObject) -> JsonObject) {
        scope.launch {
            saveMutex.withLock {
                val next = change(document ?: JsonObject(emptyMap()))
                try {
                    settingsStore.writeSettings(UserSettings(next.toString()))
                    document = next
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(error = SETTINGS_SAVE_ERROR) }
                }
            }
        }
    }
}

// ─── projection ──────────────────────────────────────────────────────────

/** The settings document as an object; null when the text is not a JSON object. */
private fun parseDocument(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

/** Projects one settings document and one plugin roster into the section views. */
internal fun project(document: JsonObject?, plugins: List<PluginRecord>): ExtraSettingsUiState {
    val shortcutOverrides = document?.objectOrNull("keyboard")?.objectOrNull("disabled")
    val pluginFlags = document?.objectOrNull("plugins")?.objectOrNull("enabled")
    return ExtraSettingsUiState(
        shortcuts = ANDROID_SHORTCUTS.map { def ->
            ShortcutView(
                action = def.action,
                label = def.label,
                binding = def.binding,
                scope = def.scope,
                // Absence = enabled; a stored true is the disable override.
                enabled = shortcutOverrides?.booleanOrNull(def.action) != true,
            )
        },
        plugins = plugins.map { record ->
            PluginRowView(
                id = record.id,
                name = record.name,
                enabled = pluginFlags?.booleanOrNull(record.id) == true,
            )
        },
    )
}

// ─── whole-document merge helpers (pure; exported for tests) ─────────────

/**
 * [document] with [action] disabled (`keyboard.disabled.<action> = true`) or
 * re-enabled (the entry, and empty parents, removed). Unknown keyboard keys
 * and every other section survive; enabling a shortcut on a document that
 * never mentioned it returns the document unchanged in content.
 */
fun mergeShortcutEnabled(document: JsonObject, action: String, enabled: Boolean): JsonObject {
    val keyboard = document.section("keyboard")
    val disabled = keyboard.section("disabled").withField(
        action,
        if (enabled) null else JsonPrimitive(true),
    )
    val nextKeyboard = keyboard.withField("disabled", disabled.takeIf { it.isNotEmpty() })
    return document.withSection("keyboard", nextKeyboard.takeIf { it.isNotEmpty() })
}

/**
 * [document] with one plugin's enable flag set (`plugins.enabled.<id>`). The
 * flag is written in both directions; unknown plugin ids, unknown keys of the
 * plugins section and every other section survive.
 */
fun mergePluginEnabled(document: JsonObject, id: String, enabled: Boolean): JsonObject {
    val plugins = document.section("plugins")
    val flags = plugins.section("enabled").withField(id, JsonPrimitive(enabled))
    return document.withSection("plugins", plugins.withField("enabled", flags))
}

// ─── JSON plumbing ───────────────────────────────────────────────────────

private fun JsonObject.section(key: String): JsonObject = objectOrNull(key) ?: JsonObject(emptyMap())

/** Replaces [key] with [section]; a null removes the key instead. */
private fun JsonObject.withSection(key: String, section: JsonObject?): JsonObject =
    if (section == null) JsonObject(this - key) else JsonObject(this + (key to section))

/** Replaces [key] with [value]; a null value removes the key instead. */
private fun JsonObject.withField(key: String, value: JsonElement?): JsonObject =
    if (value == null) JsonObject(this - key) else JsonObject(this + (key to value))

private fun JsonObject.objectOrNull(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.booleanOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull
