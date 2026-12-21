package dev.learnharness.android.session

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
import java.util.Locale

/**
 * Graph list state for the Android port (parity row 19, plan PR-7's first
 * slice: the chain list, the canvas later).
 *
 * The desktop reads one `/api/graph` snapshot (`src/core/graph.ts`
 * `graphSnapshot`: merged node and chain ledgers plus session labels) and the
 * chain table (`components/chain-table.tsx`) projects it into cluster →
 * chain → proposition rows. On Android the graph lives behind Room's
 * `GraphDao` (`persistence/Daos.kt`), and `learnharness.contracts.Graph` ports
 * only [learnharness.contracts.EmissionStats] so far. This holder therefore
 * takes the contract's list-relevant fields through its own small record
 * shapes ([GraphNodeRecord], [GraphChainRecord]) and keeps the read behind
 * the suspend seam [GraphOverviewSource]:
 *
 * - production plugs a `GraphDao` adapter in later (nodes, chains and their
 *   premise rows joined into records) - follow-up wiring, not this slice;
 * - tests script the seam with a fake, exactly like [ModelPickerState] does
 *   with `ModelCatalogSource`.
 *
 * The holder mirrors the desktop's read derivation:
 *
 * - node lines merge by id: the first line defines name/statement/createdAt,
 *   later lines' statements and aliases join `aliases` (`getGraph`),
 * - chain assertion lines merge by (sorted premises, conclusion); the first
 *   line's id and createdAt stand,
 * - each chain becomes a [GraphChainSummary]: the conclusion node's name is
 *   the label, the premises are resolved to nodes (an unknown id reads as
 *   itself), and the proposition count is premises + 1 (the chain table's
 *   `chainSize`),
 * - the search is the desktop's fuzzy filter over every member's name,
 *   statement and aliases ([fuzzyScore], the `src/core/fuzzy.ts` port).
 *
 * [GraphListUiState] is plain data: the screen renders the snapshot and
 * reports every intent through callbacks. The holder is confined to the
 * dispatcher of the scope it is given, like [SessionController].
 */

/** The desktop's load-failure line (`graph-view.tsx`: "Unable to load knowledge graph."). */
const val GRAPH_LOAD_ERROR: String = "Unable to load knowledge graph."

/**
 * One node ledger line, the fields the chain list reads off the contract's
 * `GraphNode` (`src/core/contracts/graph.ts`). Duplicate ids are legal
 * (link-appends); [mergeGraph] folds them.
 */
data class GraphNodeRecord(
    val id: String,
    val name: String,
    val statement: String = "",
    val aliases: List<String> = emptyList(),
    val createdAt: String = "",
)

/**
 * One chain assertion line, the fields the chain list reads off the
 * contract's `GraphChain`. [premises] are node ids.
 */
data class GraphChainRecord(
    val id: String,
    val premises: List<String>,
    val conclusion: String,
    val createdAt: String = "",
)

/** The raw ledger records one graph read returns (unmerged). */
data class GraphOverview(
    val nodes: List<GraphNodeRecord> = emptyList(),
    val chains: List<GraphChainRecord> = emptyList(),
)

/**
 * The graph read seam. Production will join `GraphDao`'s node, chain and
 * premise rows into a [GraphOverview]; tests script the answer. A failed read
 * throws and [GraphListState] turns it into [GraphListStatus.Failed].
 */
fun interface GraphOverviewSource {
    suspend fun load(): GraphOverview
}

/** One merged proposition, as a chain row or the list header reads it. */
data class GraphNodeSummary(
    val id: String,
    val name: String,
    val statement: String = "",
    val aliases: List<String> = emptyList(),
    val createdAt: String = "",
)

/**
 * One merged reasoning chain. [conclusion] is the identity anchor
 * (`chain-table.tsx` groups by the conclusion's birth), [premises] are sorted
 * by name for a stable line, and [createdAt] is the conclusion node's date
 * falling back to the chain line's.
 */
data class GraphChainSummary(
    val id: String,
    val premises: List<GraphNodeSummary>,
    val conclusion: GraphNodeSummary,
    val createdAt: String = "",
) {
    /** The row's name: the conclusion's label (the desktop's `chainName`). */
    val label: String get() = conclusion.name

    /** Every proposition in the argument, premises first. */
    val members: List<GraphNodeSummary> get() = premises + conclusion

    /** Distinct node ids the chain touches. */
    val nodeIds: List<String> get() = members.map { it.id }

    /** The desktop's `chainSize`: premises plus the conclusion. */
    val propositionCount: Int get() = premises.size + 1

    /**
     * `formatChainLine` (`src/core/chains.ts`): sorted premise names, then an
     * arrow to the conclusion; a premise-less chain reads "(no premises)".
     */
    val line: String
        get() {
            val names = premises.map { it.name }.sorted()
            val conclusionName = conclusion.name
            return if (names.isEmpty()) "$conclusionName (no premises)"
            else names.joinToString(", ") + " → " + conclusionName
        }
}

/** The graph list's three load states, mirroring the desktop's loading / snapshot / failure trio. */
sealed interface GraphListStatus {
    /** No answer yet (first read or retry in flight). */
    data object Loading : GraphListStatus

    /** The graph answered; [chains] are label-sorted, [nodes] name-sorted. */
    data class Ready(
        val chains: List<GraphChainSummary>,
        val nodes: List<GraphNodeSummary>,
    ) : GraphListStatus

    /** The read threw; [message] is what the user is shown, retryable. */
    data class Failed(val message: String) : GraphListStatus
}

/** Everything the graph screen draws. */
data class GraphListUiState(
    val status: GraphListStatus = GraphListStatus.Loading,
    val query: String = "",
    /** The chain last opened from the list; survives a reload only if it still exists. */
    val selectedChainId: String? = null,
) {
    /** The merged chains, or empty unless [status] is Ready. */
    val chains: List<GraphChainSummary>
        get() = (status as? GraphListStatus.Ready)?.chains.orEmpty()

    /** The merged propositions, or empty unless [status] is Ready. */
    val nodes: List<GraphNodeSummary>
        get() = (status as? GraphListStatus.Ready)?.nodes.orEmpty()

    /** [chains] filtered and ranked by [query] (the chain table's fuzzy search). */
    val visibleChains: List<GraphChainSummary>
        get() = rankChains(chains, query)

    /** True when a query is narrowing the list. */
    val searching: Boolean get() = query.isNotBlank()

    /** The opened chain, if it still exists in the current snapshot. */
    val selectedChain: GraphChainSummary?
        get() = selectedChainId?.let { id -> chains.firstOrNull { it.id == id } }
}

/**
 * The graph list's state holder.
 *
 * [source] is the suspend read seam; [scope] confines state updates (the UI
 * main thread in production, one dispatcher thread in tests). Every reload
 * cancels the previous one, keeps the query, and keeps the selection only if
 * the chain survived.
 */
class GraphListState(
    private val source: GraphOverviewSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(GraphListUiState())
    val state: StateFlow<GraphListUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    /** Reads the graph into [state]; a retry cancels the previous read. */
    fun load() {
        loadJob?.cancel()
        _state.update { it.copy(status = GraphListStatus.Loading) }
        loadJob = scope.launch {
            val next = try {
                graphListReady(source.load())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GraphListStatus.Failed(e.message?.takeIf { it.isNotBlank() } ?: GRAPH_LOAD_ERROR)
            }
            _state.update { current ->
                val selected = current.selectedChainId?.takeIf { id ->
                    (next as? GraphListStatus.Ready)?.chains?.any { it.id == id } == true
                }
                current.copy(status = next, selectedChainId = selected)
            }
        }
    }

    /** The search text; the visible list is derived, never stored. */
    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    /** Opens [chainId]: the row highlights. An id not in the snapshot is ignored. */
    fun selectChain(chainId: String) {
        _state.update { current ->
            if (current.chains.none { it.id == chainId }) current
            else current.copy(selectedChainId = chainId)
        }
    }

    /** Drops the opened chain (back from the chain's detail). */
    fun clearSelection() {
        _state.update { it.copy(selectedChainId = null) }
    }
}

// ─── pure projection helpers (desktop parity) ──────────────────────────────

/**
 * Merges ledger lines exactly like `getGraph` (`src/core/graph.ts`): node
 * lines by id with the first line defining and later phrasings joining
 * aliases, chain lines by (sorted premises, conclusion) with the first line
 * standing.
 */
fun mergeGraph(overview: GraphOverview): GraphOverview {
    val nodes = LinkedHashMap<String, GraphNodeRecord>()
    for (line in overview.nodes) {
        val existing = nodes[line.id]
        if (existing == null) {
            nodes[line.id] = line.copy(aliases = line.aliases.distinct())
            continue
        }
        val aliases = existing.aliases.toMutableList()
        for (phrasing in listOf(line.statement) + line.aliases) {
            if (phrasing.isNotEmpty() && phrasing !in aliases) aliases += phrasing
        }
        nodes[line.id] = existing.copy(aliases = aliases)
    }

    val chains = LinkedHashMap<String, GraphChainRecord>()
    for (line in overview.chains) {
        val key = chainKey(line.premises, line.conclusion)
        if (!chains.containsKey(key)) chains[key] = line
    }
    return GraphOverview(nodes = nodes.values.toList(), chains = chains.values.toList())
}

/** The desktop's chain merge key: sorted premises + conclusion. */
fun chainKey(premises: List<String>, conclusion: String): String =
    premises.sorted().joinToString("+") + ">" + conclusion

/**
 * Projects a raw read into [GraphListStatus.Ready]: merge, resolve members,
 * label-sort chains and name-sort nodes. An id that names no node still
 * appears, by its own id (the desktop's `nameOf` fallback).
 */
fun graphListReady(overview: GraphOverview): GraphListStatus.Ready {
    val merged = mergeGraph(overview)
    val byId = merged.nodes.associateBy { it.id }

    fun node(id: String): GraphNodeSummary {
        val record = byId[id]
        return GraphNodeSummary(
            id = id,
            name = record?.name?.takeIf { it.isNotBlank() } ?: id,
            statement = record?.statement.orEmpty(),
            aliases = record?.aliases.orEmpty(),
            createdAt = record?.createdAt.orEmpty(),
        )
    }

    val chains = merged.chains.map { chain ->
        val conclusion = node(chain.conclusion)
        GraphChainSummary(
            id = chain.id,
            premises = chain.premises
                .map(::node)
                .sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id })),
            conclusion = conclusion,
            createdAt = conclusion.createdAt.ifBlank { chain.createdAt },
        )
    }.sortedWith(compareBy({ it.label.lowercase(Locale.ROOT) }, { it.id }))

    val nodes = merged.nodes
        .map { node(it.id) }
        .sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))

    return GraphListStatus.Ready(chains = chains, nodes = nodes)
}

/**
 * The chain table's search: a chain is visible when any member matches the
 * query on name, statement or aliases; chains rank by their best member
 * score, then by label. A blank query keeps the label order.
 */
fun rankChains(chains: List<GraphChainSummary>, query: String): List<GraphChainSummary> {
    if (query.isBlank()) return chains
    return chains
        .mapNotNull { chain ->
            val best = chain.members.mapNotNull { node ->
                fuzzyScore(query, node.name, node.statement, *node.aliases.toTypedArray())
            }.maxOrNull()
            if (best == null) null else chain to best
        }
        .sortedWith(
            compareByDescending<Pair<GraphChainSummary, Int>> { it.second }
                .thenBy { it.first.label.lowercase(Locale.ROOT) }
                .thenBy { it.first.id },
        )
        .map { it.first }
}
