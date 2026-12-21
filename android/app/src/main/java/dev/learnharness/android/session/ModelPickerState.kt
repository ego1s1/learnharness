package dev.learnharness.android.session

import dev.learnharness.android.providers.ChatProviderFactory
import dev.learnharness.android.providers.ProviderConfigResult
import dev.learnharness.android.providers.ProviderConnection
import dev.learnharness.core.ports.AuthStore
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
import learnharness.contracts.ChatSettings
import learnharness.contracts.ModelRef
import learnharness.providers.catalog.ModelInfo
import java.util.Locale

/**
 * Model-picker state for the Android port.
 *
 * The desktop picker (`components/model-picker.tsx` over
 * `components/model-catalog.ts`) reads a federated catalog over HTTP and
 * writes the per-chat record through `PUT /api/chats/:id/settings`. On Android
 * there is no server: the catalog comes from one provider's `GET /models`
 * through [ChatProviderFactory] (`Ready.catalog()`), or the provider itself
 * reports why it cannot connect (`Unavailable(reason)`). The picker writes the
 * same record shape the desktop route validates: [ChatSettings.model] is a
 * [ModelRef] carrying the provider and the picked model id, and any thinking
 * level already stored is preserved.
 *
 * Four catalog states mirror the desktop hook's `catalog`/`failed` pair plus
 * the provider refusal the desktop shows as "No models":
 *
 * - [ModelCatalogState.Loading] - the first read (or a retry) is in flight,
 * - [ModelCatalogState.Ready] - the normalized list (deduped, sorted by id),
 * - [ModelCatalogState.Unavailable] - no client could be built; the reason is
 *   the factory's [ProviderConfigResult] (missing key, unknown provider, no
 *   endpoint),
 * - [ModelCatalogState.Failed] - the fetch itself failed; retryable.
 *
 * The holder is confined to the dispatcher of the scope it is given, like
 * [SessionController]: callers pass the UI main thread in production and one
 * dispatcher thread in tests. [ModelCatalogSource] is the seam that keeps
 * tests off the network.
 */

/** The desktop's catalog load copy (`MODEL_CATALOG_LOAD_ERROR`). */
const val MODEL_CATALOG_LOAD_ERROR: String =
    "Model catalog could not be loaded. Check the connection and retry."

/** A settings write failed; the pick stays visible locally. */
const val MODEL_SAVE_ERROR: String = "Could not save the model choice."

/** Owner heading for catalog entries that carry no owner. */
const val UNOWNED_GROUP_LABEL: String = "Models"

/** One provider's catalog, as the picker sees it. */
sealed interface ModelCatalogState {
    /** No answer yet (first read or retry in flight). */
    data object Loading : ModelCatalogState

    /** The provider answered; [models] is deduped and sorted by id. */
    data class Ready(val models: List<ModelInfo>) : ModelCatalogState

    /** The provider cannot connect; [reason] is the factory's own result. */
    data class Unavailable(val reason: ProviderConfigResult) : ModelCatalogState {
        /** The picker's one-line explanation. */
        val message: String get() = reason.userMessage()
    }

    /** The catalog request threw; [message] is what the user is shown. */
    data class Failed(val message: String) : ModelCatalogState
}

/** What one catalog read produced before it reaches the picker states. */
sealed interface ModelCatalogResult {
    /** `GET /models` answered; the list may be empty. */
    data class Models(val models: List<ModelInfo>) : ModelCatalogResult

    /** The provider cannot connect (missing key, unknown provider, no endpoint). */
    data class Unavailable(val reason: ProviderConfigResult) : ModelCatalogResult
}

/**
 * The picker's catalog seam: production reads through [ChatProviderFactory],
 * tests script the answer. A failed fetch throws; [ModelPickerState] turns
 * that into [ModelCatalogState.Failed].
 */
fun interface ModelCatalogSource {
    suspend fun load(providerId: String): ModelCatalogResult
}

/**
 * The production source: resolve the provider through the factory with the
 * app's auth map, then fetch its catalog with the same endpoint and key.
 */
fun ChatProviderFactory.catalogSource(auth: AuthStore): ModelCatalogSource =
    ModelCatalogSource { providerId ->
        when (val connection = connect(providerId, auth)) {
            is ProviderConnection.Ready -> ModelCatalogResult.Models(connection.catalog())
            is ProviderConnection.Unavailable -> ModelCatalogResult.Unavailable(connection.reason)
        }
    }

/** One owner heading and the models under it, in the order the list draws them. */
data class ModelGroup(val label: String, val models: List<ModelInfo>)

/**
 * Everything the picker screen draws. Plain data: the screen renders this
 * snapshot and reports intent through callbacks.
 */
data class ModelPickerUiState(
    val providerId: String,
    val catalog: ModelCatalogState = ModelCatalogState.Loading,
    val query: String = "",
    /** The record's current model; kept even while the catalog is unavailable. */
    val selection: ModelRef? = null,
    /** A failed settings write; the pick still shows locally. */
    val saveError: String? = null,
) {
    /** The normalized catalog, or empty unless [catalog] is Ready. */
    val models: List<ModelInfo>
        get() = (catalog as? ModelCatalogState.Ready)?.models.orEmpty()

    /** [models] matching [query], best fuzzy match first (desktop rank order). */
    val visibleModels: List<ModelInfo>
        get() = rankModels(models, query)

    /** [visibleModels] under owner headings; the grouped list renders these. */
    val groups: List<ModelGroup>
        get() = groupModels(visibleModels)

    /** True when [model] is the record's selection for this provider. */
    fun isSelected(model: ModelInfo): Boolean {
        val picked = selection ?: return false
        return picked.provider == providerId && picked.id == model.id
    }
}

/**
 * The picker's state holder.
 *
 * [initialSettings] is the chat's stored record (or null for a fresh
 * session); its model is the starting check and its thinking level survives a
 * pick. [persistSettings] receives the whole next record - wire it to
 * `ChatStore.saveSettings(chatId, it)` - and the id string the picker saved is
 * `settings.model.id`.
 *
 * Writes are serialized: every save reads the latest record when it gets the
 * lock, so a slow write can never resurrect an older pick after a newer one.
 */
class ModelPickerState(
    val providerId: String,
    private val catalogSource: ModelCatalogSource,
    initialSettings: ChatSettings? = null,
    private val persistSettings: suspend (ChatSettings) -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(
        ModelPickerUiState(providerId = providerId, selection = initialSettings?.model),
    )
    val state: StateFlow<ModelPickerUiState> = _state.asStateFlow()

    /** The chat's current record; a pick copies it and replaces only `model`. */
    private var settings: ChatSettings? = initialSettings

    private var loadJob: Job? = null
    private val saveMutex = Mutex()

    /**
     * Reads the provider's catalog into [state]. A retry cancels the previous
     * read; the query and the selection survive every reload.
     */
    fun load() {
        loadJob?.cancel()
        _state.update { it.copy(catalog = ModelCatalogState.Loading) }
        loadJob = scope.launch {
            val next = try {
                when (val result = catalogSource.load(providerId)) {
                    is ModelCatalogResult.Models ->
                        ModelCatalogState.Ready(normalizeCatalog(result.models))
                    is ModelCatalogResult.Unavailable ->
                        ModelCatalogState.Unavailable(result.reason)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() } ?: MODEL_CATALOG_LOAD_ERROR
                ModelCatalogState.Failed(message)
            }
            _state.update { it.copy(catalog = next) }
        }
    }

    /** The search text; the visible list is derived, never stored. */
    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    /**
     * Picks [modelId] for this provider: the check moves immediately and the
     * record is written through [persistSettings] in the background.
     */
    fun select(modelId: String) {
        val id = modelId.trim()
        if (id.isEmpty()) return
        val model = ModelRef(provider = providerId, id = id)
        settings = (settings ?: ChatSettings()).copy(model = model)
        _state.update { it.copy(selection = model, saveError = null) }
        scope.launch {
            saveMutex.withLock {
                val snapshot = settings ?: return@withLock
                try {
                    persistSettings(snapshot)
                    _state.update { it.copy(saveError = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(saveError = e.message ?: MODEL_SAVE_ERROR) }
                }
            }
        }
    }
}

// ─── pure projection helpers (desktop parity) ──────────────────────────────

/**
 * Port of `fuzzyScore` (`src/core/fuzzy.ts`): space-separated tokens, each
 * must match some field (case-insensitive substring). Exact field beats a
 * prefix beats a buried substring, and whole-query contiguity adds a bonus.
 * Returns null when any token matches nothing; 0 for an empty query.
 */
fun fuzzyScore(query: String, vararg fields: String): Int? {
    val tokens = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return 0
    val hay = fields.map { it.lowercase(Locale.ROOT) }

    var total = 0
    for (token in tokens) {
        var best = -1
        for (field in hay) {
            val score = when {
                field == token -> 100
                field.startsWith(token) -> 60
                else -> {
                    val at = field.indexOf(token)
                    if (at != -1) 30 - minOf(at, 27) else -1
                }
            }
            best = maxOf(best, score)
        }
        if (best < 0) return null
        total += best
    }
    val joined = tokens.joinToString(" ")
    if (hay.any { it.contains(joined) }) total += 50
    return total
}

/**
 * Dedupe by id (first entry wins, exactly like `ModelCatalog.parse`), drop
 * blank ids, and sort by id. The case-insensitive order matches the desktop
 * menu's `localeCompare`, with the raw id as a deterministic tie-break.
 */
fun normalizeCatalog(models: List<ModelInfo>): List<ModelInfo> =
    models.filter { it.id.isNotBlank() }
        .distinctBy { it.id }
        .sortedWith(
            compareBy<ModelInfo> { it.id.lowercase(Locale.ROOT) }.thenBy { it.id },
        )

/** Fuzzy-ranks [models] over id and owner; a blank query keeps the id order. */
fun rankModels(models: List<ModelInfo>, query: String): List<ModelInfo> =
    models.mapNotNull { model ->
        fuzzyScore(query, model.id, model.ownedBy.orEmpty())?.let { score -> model to score }
    }
        .sortedWith(
            compareByDescending<Pair<ModelInfo, Int>> { it.second }
                .thenBy { it.first.id.lowercase(Locale.ROOT) }
                .thenBy { it.first.id },
        )
        .map { it.first }

/**
 * Groups ranked models under their catalog owner, alphabetically, with the
 * owner-less fallback group last. Rank order is kept inside each group.
 */
fun groupModels(models: List<ModelInfo>): List<ModelGroup> =
    models.groupBy { it.ownedBy?.trim().orEmpty() }
        .map { (owner, entries) -> ModelGroup(owner.ifEmpty { UNOWNED_GROUP_LABEL }, entries) }
        .sortedWith(
            compareBy<ModelGroup> { it.label == UNOWNED_GROUP_LABEL }
                .thenBy { it.label.lowercase(Locale.ROOT) },
        )

/** One quiet line explaining why a provider has no catalog. */
fun ProviderConfigResult.userMessage(): String = when (this) {
    is ProviderConfigResult.MissingKey -> "Not configured: add $envVar in Settings."
    is ProviderConfigResult.NoBaseUrl -> "No endpoint is known for $providerId."
    is ProviderConfigResult.UnknownProvider -> "Unknown provider: $providerId."
    is ProviderConfigResult.Resolved -> "Connected to $baseUrl."
}
