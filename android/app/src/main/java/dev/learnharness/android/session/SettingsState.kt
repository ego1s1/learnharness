package dev.learnharness.android.session

import dev.learnharness.core.ports.AuthStore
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
import kotlinx.serialization.json.intOrNull
import learnharness.contracts.BackgroundModelRole
import learnharness.contracts.DictationEngineId
import learnharness.contracts.FACTORY_SETTINGS
import learnharness.contracts.ThinkingLevel

/**
 * Settings state for the Android port (parity rows 20/21/24: providers and
 * keys, agent, graph, dictation).
 *
 * The desktop keeps one delta-shaped [learnharness.contracts.UserSettings]
 * record on disk (`src/core/settings.ts`) and the settings dialog writes it
 * one section at a time through `PUT /api/settings/:section`. On Android the
 * record lives behind the [SettingsStore] port as exact JSON text and the
 * credentials live behind [AuthStore], so this holder is the whole seam:
 *
 * - [load] reads both stores once: the settings document projects into the
 *   section views ([AgentSectionView], [GraphSectionView],
 *   [DictationSectionView]) and the auth map projects into masked presence
 *   rows ([ProviderKeyView]) - the plaintext key is never kept in state.
 * - every settings write merges ONE field into the last document read or
 *   written and stores the whole document again (the desktop's replace-PUT
 *   discipline), so unknown top-level keys, unknown section keys and the
 *   other settings sections survive verbatim. The merge helpers
 *   ([mergeAgentConcurrency], [mergeAgentRoleModel],
 *   [mergeAgentRoleThinking], [mergeGraphFields], [mergeDictationFields])
 *   are pure and exported for tests.
 * - key writes go through [AuthStore] only and then re-read the masked
 *   presence; a secret is held for exactly one call and never stored on the
 *   holder.
 *
 * Validation mirrors the write-side parsers the desktop routes carry:
 * concurrency is a positive integer, a role model needs both coordinates,
 * engine ids must be in the desktop catalog, and a blank language/key is
 * rejected. Out-of-range values set [SettingsUiState.error] and write
 * nothing.
 *
 * Writes are serialized with a mutex, like [FolderListState]: a slow save can
 * never resurrect an older document after a newer edit. The holder is
 * confined to the dispatcher of the scope it is given - the UI main thread in
 * production, one dispatcher thread in tests.
 */

/** A load failed; the section views keep their defaults. */
const val SETTINGS_LOAD_ERROR: String = "Could not load settings."

/** A settings write failed; the visible value stays and the next write retries. */
const val SETTINGS_SAVE_ERROR: String = "Could not save settings."

/** A key write failed. */
const val KEY_SAVE_ERROR: String = "Could not save the key."

/** A key deletion failed. */
const val KEY_DELETE_ERROR: String = "Could not remove the key."

/** The key store could not be read; presence shows as absent. */
const val KEY_LOAD_ERROR: String = "Could not read stored keys."

/** The concurrency parser's line (the desktop `composeWorkerRequestConcurrency`). */
const val CONCURRENCY_ERROR: String = "Enter a positive whole number."

/** A role override needs both model coordinates (mirrors `ChatSettings.model`). */
const val ROLE_MODEL_ERROR: String = "Enter both a provider and a model."

/** An engine id outside the desktop catalog is refused. */
const val DICTATION_ENGINE_ERROR: String = "Unknown dictation engine."

/** The language field only accepts a non-blank code. */
const val DICTATION_LANGUAGE_ERROR: String = "Enter a language code."

// ─── provider key catalog ──────────────────────────────────────────────────

/**
 * One credential row: the env-var name the key rides in (the identity every
 * consumer reads) and the human label. Mirrors the subset of
 * `AUTH_PROVIDER_KEYS` + `AUTH_KEYS` (`src/core/auth-keys.ts`) this build can
 * reach; shared env vars appear once (OpenCode Zen/Go both read
 * OPENCODE_API_KEY).
 */
data class ProviderKeyInfo(val envVar: String, val label: String)

/**
 * The provider/tool keys the settings section lists, one row per env var.
 * The desktop table is generated from pi-ai; Android has no pi-ai at
 * runtime, so this list is curated from `src/core/auth-keys.ts` and kept in
 * lockstep by hand. Unknown stored vars are preserved by [AuthStore] but have
 * no row here (the desktop surfaces them read-only; this slice does not).
 */
val PROVIDER_KEY_CATALOG: List<ProviderKeyInfo> = listOf(
    ProviderKeyInfo("OPENAI_API_KEY", "OpenAI"),
    ProviderKeyInfo("ANTHROPIC_API_KEY", "Anthropic"),
    ProviderKeyInfo("OPENROUTER_API_KEY", "OpenRouter"),
    ProviderKeyInfo("GEMINI_API_KEY", "Google"),
    ProviderKeyInfo("GROQ_API_KEY", "Groq"),
    ProviderKeyInfo("DEEPSEEK_API_KEY", "DeepSeek"),
    ProviderKeyInfo("XAI_API_KEY", "xAI"),
    ProviderKeyInfo("MISTRAL_API_KEY", "Mistral"),
    ProviderKeyInfo("CEREBRAS_API_KEY", "Cerebras"),
    ProviderKeyInfo("FIREWORKS_API_KEY", "Fireworks"),
    ProviderKeyInfo("TOGETHER_API_KEY", "Together"),
    ProviderKeyInfo("ZAI_API_KEY", "Z.AI"),
    ProviderKeyInfo("OPENCODE_API_KEY", "OpenCode (Zen / Go)"),
    ProviderKeyInfo("MOONSHOT_API_KEY", "Moonshot AI"),
    ProviderKeyInfo("HF_TOKEN", "Hugging Face"),
    ProviderKeyInfo("NVIDIA_API_KEY", "NVIDIA"),
    ProviderKeyInfo("AI_GATEWAY_API_KEY", "Vercel AI Gateway"),
    ProviderKeyInfo("BASETEN_API_KEY", "Baseten"),
    ProviderKeyInfo("CUSTOM_OPENAI_API_KEY", "Custom endpoint"),
    ProviderKeyInfo("DEEPGRAM_API_KEY", "Deepgram"),
    ProviderKeyInfo("TAVILY_API_KEY", "Tavily"),
    ProviderKeyInfo("BRAVE_API_KEY", "Brave Search"),
    ProviderKeyInfo("EXA_API_KEY", "Exa"),
    ProviderKeyInfo("FIRECRAWL_API_KEY", "Firecrawl"),
    ProviderKeyInfo("OLLAMA_API_KEY", "Ollama"),
    ProviderKeyInfo("DEEPSEEK_SEARCH_API_KEY", "DeepSeek Search"),
)

/**
 * The desktop `maskKey` (`src/core/auth-keys.ts`): the last four characters
 * only, and a fully redacted mark for short values so a degenerate paste can
 * never be echoed whole. The count is appended by [keyStatusLine].
 */
fun maskKey(value: String): String {
    val v = value.trim()
    return if (v.length > 8) "…" + v.takeLast(4) else "••••"
}

/** The desktop `keyStatusLine`: mask plus length, or "not set". */
fun keyStatusLine(value: String?): String {
    if (value.isNullOrBlank()) return "not set"
    return "${maskKey(value)} · ${value.trim().length} chars"
}

// ─── section views (plain data; the screen renders them) ──────────────────

/** One role's stored override, blank when absent. */
data class RoleOverrideView(
    val provider: String = "",
    val modelId: String = "",
    val thinkingLevel: ThinkingLevel? = null,
) {
    val isEmpty: Boolean
        get() = provider.isBlank() && modelId.isBlank() && thinkingLevel == null

    /** The trigger text: "provider:model" only when both coordinates exist. */
    val modelLabel: String
        get() = if (provider.isBlank() || modelId.isBlank()) "" else "$provider:$modelId"
}

/** The Agent section: the concurrency budget plus every background-role override. */
data class AgentSectionView(
    val workerRequestConcurrency: Int = FACTORY_SETTINGS.agent.workerRequestConcurrency ?: 8,
    val roles: Map<BackgroundModelRole, RoleOverrideView> = emptyMap(),
) {
    /** The stored override for [role], or a blank one. */
    fun role(role: BackgroundModelRole): RoleOverrideView = roles[role] ?: RoleOverrideView()
}

/** The Graph section's two switches, resolved to their factory defaults. */
data class GraphSectionView(
    val enabled: Boolean = FACTORY_SETTINGS.graph.enabled ?: true,
    val rendering: Boolean = FACTORY_SETTINGS.graph.rendering ?: true,
)

/** The Dictation section's engine and language, resolved to the factory pins. */
data class DictationSectionView(
    val engine: DictationEngineId = FACTORY_SETTINGS.dictation.engine ?: DictationEngineId.DEEPGRAM,
    val language: String = FACTORY_SETTINGS.dictation.language ?: "en",
)

/** One provider key row: presence plus the masked status line, never the value. */
data class ProviderKeyView(
    val info: ProviderKeyInfo,
    val present: Boolean = false,
    val masked: String? = null,
) {
    /** What the row shows: the masked tail and count, or "not set". */
    val statusLine: String get() = masked ?: "not set"
}

/** Everything the settings sections draw. */
data class SettingsUiState(
    /** True once the first load finished (successfully or not). */
    val loaded: Boolean = false,
    val agent: AgentSectionView = AgentSectionView(),
    val graph: GraphSectionView = GraphSectionView(),
    val dictation: DictationSectionView = DictationSectionView(),
    val providerKeys: List<ProviderKeyView> = PROVIDER_KEY_CATALOG.map(::ProviderKeyView),
    /** The last rejected input or failed store operation; null when clean. */
    val error: String? = null,
)

// ─── the holder ────────────────────────────────────────────────────────────

class SettingsState(
    private val settingsStore: SettingsStore,
    private val authStore: AuthStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    /** The last settings document read or written; every save merges into it. */
    private var document: JsonObject? = null

    private var loadJob: Job? = null
    private val saveMutex = Mutex()
    private val keyMutex = Mutex()

    /**
     * Reads the settings document and the auth map into [state]. A missing
     * document, text that is not a JSON object, and a failed settings read all
     * load the factory defaults ([SETTINGS_LOAD_ERROR] marks the failure). A
     * newer load cancels a pending one.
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
            val auth = try {
                authStore.authVars()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = error ?: KEY_LOAD_ERROR
                emptyMap()
            }
            _state.value = project(parsed, auth).copy(loaded = true, error = error)
        }
    }

    /** Drops the last error line (the screen's dismiss). */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /**
     * Stores the background-worker concurrency, or removes the override when
     * [value] is null (the desktop's empty field = factory default). A
     * non-positive value is refused.
     */
    fun setWorkerRequestConcurrency(value: Int?): Boolean {
        if (value != null && value <= 0) return fail(CONCURRENCY_ERROR)
        _state.update { it.copy(agent = it.agent.copy(workerRequestConcurrency = value ?: 8), error = null) }
        persist { mergeAgentConcurrency(it, value) }
        return true
    }

    /**
     * Sets one role's model override. Both coordinates are required; both
     * blank clears the override. The role's thinking level survives either way.
     */
    fun setRoleModel(role: BackgroundModelRole, provider: String, modelId: String): Boolean {
        val p = provider.trim()
        val m = modelId.trim()
        if (p.isEmpty() != m.isEmpty()) return fail(ROLE_MODEL_ERROR)
        _state.update { current ->
            val next = if (p.isEmpty() && m.isEmpty()) {
                current.agent.role(role).copy(provider = "", modelId = "")
            } else {
                current.agent.role(role).copy(provider = p, modelId = m)
            }
            val roles = current.agent.roles.toMutableMap()
            if (next.isEmpty) roles.remove(role) else roles[role] = next
            current.copy(agent = current.agent.copy(roles = roles), error = null)
        }
        persist { mergeAgentRoleModel(it, role, p, m) }
        return true
    }

    /** Sets (or clears, with null) one role's thinking level; the model survives. */
    fun setRoleThinking(role: BackgroundModelRole, level: ThinkingLevel?): Boolean {
        _state.update { current ->
            val next = current.agent.role(role).copy(thinkingLevel = level)
            val roles = current.agent.roles.toMutableMap()
            if (next.isEmpty) roles.remove(role) else roles[role] = next
            current.copy(agent = current.agent.copy(roles = roles), error = null)
        }
        persist { mergeAgentRoleThinking(it, role, level) }
        return true
    }

    /** The extraction master switch (`graph.enabled`). */
    fun setGraphEnabled(enabled: Boolean) {
        _state.update { it.copy(graph = it.graph.copy(enabled = enabled), error = null) }
        persist { mergeGraphFields(it, enabled = enabled) }
    }

    /** The display-only rendering switch (`graph.rendering`). */
    fun setGraphRendering(rendering: Boolean) {
        _state.update { it.copy(graph = it.graph.copy(rendering = rendering), error = null) }
        persist { mergeGraphFields(it, rendering = rendering) }
    }

    /**
     * Picks the dictation engine by its wire id. Only the desktop catalog
     * ([DictationEngineId]) is accepted; anything else is refused without a
     * write. `parakeet` stays selectable/readable even though the on-device
     * engine does not port to Android (the contract keeps the value).
     */
    fun setDictationEngine(wire: String): Boolean {
        val engine = DictationEngineId.fromWire(wire.trim()) ?: return fail(DICTATION_ENGINE_ERROR)
        _state.update { it.copy(dictation = it.dictation.copy(engine = engine), error = null) }
        persist { mergeDictationFields(it, engine = engine.wire) }
        return true
    }

    /** Stores the dictation language hint; blank is refused. */
    fun setDictationLanguage(language: String): Boolean {
        val code = language.trim()
        if (code.isEmpty()) return fail(DICTATION_LANGUAGE_ERROR)
        _state.update { it.copy(dictation = it.dictation.copy(language = code), error = null) }
        persist { mergeDictationFields(it, language = code) }
        return true
    }

    /**
     * Stores one credential and refreshes the masked presence. The value is
     * passed straight to [AuthStore] and only its mask reaches [state].
     */
    fun setProviderKey(envVar: String, value: String): Boolean {
        val name = envVar.trim()
        val secret = value.trim()
        if (name.isEmpty() || secret.isEmpty()) return fail(KEY_SAVE_ERROR)
        _state.update { current ->
            current.copy(
                providerKeys = current.providerKeys.map { row ->
                    if (row.info.envVar == name) row.copy(present = true, masked = keyStatusLine(secret)) else row
                },
                error = null,
            )
        }
        scope.launch {
            keyMutex.withLock {
                try {
                    authStore.setAuthVar(name, secret)
                    refreshKeys()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(error = KEY_SAVE_ERROR) }
                }
            }
        }
        return true
    }

    /** Deletes one credential and refreshes the masked presence. */
    fun removeProviderKey(envVar: String): Boolean {
        val name = envVar.trim()
        if (name.isEmpty()) return false
        _state.update { current ->
            current.copy(
                providerKeys = current.providerKeys.map { row ->
                    if (row.info.envVar == name) row.copy(present = false, masked = null) else row
                },
                error = null,
            )
        }
        scope.launch {
            keyMutex.withLock {
                try {
                    authStore.deleteAuthVar(name)
                    refreshKeys()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(error = KEY_DELETE_ERROR) }
                }
            }
        }
        return true
    }

    // ─── internals ─────────────────────────────────────────────────────

    private fun fail(message: String): Boolean {
        _state.update { it.copy(error = message) }
        return false
    }

    /** Re-reads key presence; only masked lines are kept. */
    private suspend fun refreshKeys() {
        val auth = try {
            authStore.authVars()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(error = KEY_LOAD_ERROR) }
            return
        }
        _state.update { it.copy(providerKeys = keyViews(auth)) }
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

// ─── projection ────────────────────────────────────────────────────────────

/** The settings document as an object; null when the text is not a JSON object. */
private fun parseDocument(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

/** One masked row per catalog entry; the auth map itself is never stored. */
private fun keyViews(auth: Map<String, String>): List<ProviderKeyView> =
    PROVIDER_KEY_CATALOG.map { info ->
        val value = auth[info.envVar]?.takeIf { it.isNotBlank() }
        ProviderKeyView(
            info = info,
            present = value != null,
            masked = value?.let(::keyStatusLine),
        )
    }

/** Projects one settings document and one auth map into the section views. */
internal fun project(document: JsonObject?, auth: Map<String, String>): SettingsUiState {
    val agent = document?.objectOrNull("agent")
    val graph = document?.objectOrNull("graph")
    val dictation = document?.objectOrNull("dictation")

    val roles = agent?.objectOrNull("models").orEmpty().mapNotNull { (wire, element) ->
        val role = BackgroundModelRole.fromWire(wire) ?: return@mapNotNull null
        val override = element as? JsonObject ?: return@mapNotNull null
        val model = override.objectOrNull("model")
        val view = RoleOverrideView(
            provider = model?.textOrNull("provider").orEmpty(),
            modelId = model?.textOrNull("id").orEmpty(),
            thinkingLevel = ThinkingLevel.fromWire(override.textOrNull("thinkingLevel")),
        )
        if (view.isEmpty) null else role to view
    }.toMap()

    return SettingsUiState(
        agent = AgentSectionView(
            workerRequestConcurrency = agent?.intOrNull("workerRequestConcurrency")
                ?: FACTORY_SETTINGS.agent.workerRequestConcurrency
                ?: 8,
            roles = roles,
        ),
        graph = GraphSectionView(
            enabled = graph?.booleanOrNull("enabled") ?: FACTORY_SETTINGS.graph.enabled ?: true,
            rendering = graph?.booleanOrNull("rendering") ?: FACTORY_SETTINGS.graph.rendering ?: true,
        ),
        dictation = DictationSectionView(
            engine = DictationEngineId.fromWire(dictation?.textOrNull("engine"))
                ?: FACTORY_SETTINGS.dictation.engine
                ?: DictationEngineId.DEEPGRAM,
            language = dictation?.textOrNull("language")?.takeIf { it.isNotBlank() }
                ?: FACTORY_SETTINGS.dictation.language
                ?: "en",
        ),
        providerKeys = keyViews(auth),
    )
}

// ─── whole-document merge helpers (pure; exported for tests) ─────────────

/**
 * [document] with `agent.workerRequestConcurrency` set, or removed when
 * [concurrency] is null. Every other top-level key and every other agent key
 * (models, tools, prompts, unknown future fields) survives verbatim.
 */
fun mergeAgentConcurrency(document: JsonObject, concurrency: Int?): JsonObject {
    val agent = document.section("agent")
    val next = agent.withField("workerRequestConcurrency", concurrency?.let(::JsonPrimitive))
    return document.withSection("agent", next)
}

/**
 * [document] with one role's model override set (both coordinates) or
 * removed (both blank). The role's thinking level and every unknown field on
 * the role and its siblings survive.
 */
fun mergeAgentRoleModel(
    document: JsonObject,
    role: BackgroundModelRole,
    provider: String,
    modelId: String,
): JsonObject {
    val agent = document.section("agent")
    val models = agent.section("models")
    val existing = models.section(role.wire)
    val model = if (provider.isBlank() || modelId.isBlank()) {
        null
    } else {
        JsonObject(mapOf("provider" to JsonPrimitive(provider), "id" to JsonPrimitive(modelId)))
    }
    val nextRole = existing.withField("model", model)
    val nextModels = models.withField(role.wire, nextRole.takeIf { it.isNotEmpty() })
    return document.withSection("agent", agent.withField("models", nextModels.takeIf { it.isNotEmpty() }))
}

/**
 * [document] with one role's thinking level set, or removed when [level] is
 * null. The role's model and every unknown field survive.
 */
fun mergeAgentRoleThinking(
    document: JsonObject,
    role: BackgroundModelRole,
    level: ThinkingLevel?,
): JsonObject {
    val agent = document.section("agent")
    val models = agent.section("models")
    val existing = models.section(role.wire)
    val nextRole = existing.withField("thinkingLevel", level?.let { JsonPrimitive(it.wire) })
    val nextModels = models.withField(role.wire, nextRole.takeIf { it.isNotEmpty() })
    return document.withSection("agent", agent.withField("models", nextModels.takeIf { it.isNotEmpty() }))
}

/**
 * [document] with the graph fields that are given replaced. Unknown graph
 * keys (and every other section) survive.
 */
fun mergeGraphFields(
    document: JsonObject,
    enabled: Boolean? = null,
    rendering: Boolean? = null,
): JsonObject {
    var graph = document.section("graph")
    if (enabled != null) graph = graph.withField("enabled", JsonPrimitive(enabled))
    if (rendering != null) graph = graph.withField("rendering", JsonPrimitive(rendering))
    return document.withSection("graph", graph)
}

/**
 * [document] with the dictation fields that are given replaced. Unknown
 * dictation keys (custom endpoint settings, a newer engine's model pin)
 * survive.
 */
fun mergeDictationFields(
    document: JsonObject,
    engine: String? = null,
    language: String? = null,
): JsonObject {
    var dictation = document.section("dictation")
    if (engine != null) dictation = dictation.withField("engine", JsonPrimitive(engine))
    if (language != null) dictation = dictation.withField("language", JsonPrimitive(language))
    return document.withSection("dictation", dictation)
}

// ─── JSON plumbing ────────────────────────────────────────────────────────

private fun JsonObject.section(key: String): JsonObject = objectOrNull(key) ?: JsonObject(emptyMap())

private fun JsonObject.withSection(key: String, section: JsonObject): JsonObject =
    JsonObject(this + (key to section))

/** Replaces [key] with [value]; a null value removes the key instead. */
private fun JsonObject.withField(key: String, value: JsonElement?): JsonObject =
    if (value == null) JsonObject(this - key) else JsonObject(this + (key to value))

private fun JsonObject.objectOrNull(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.textOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.stringOrNull()

/** The content of a JSON string primitive; numbers and booleans are not names. */
private fun JsonPrimitive.stringOrNull(): String? = if (isString) content else null

private fun JsonObject.booleanOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.intOrNull(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull
