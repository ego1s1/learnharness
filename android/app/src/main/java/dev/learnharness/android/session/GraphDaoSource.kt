package dev.learnharness.android.session

import dev.learnharness.android.persistence.GraphDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The production [GraphOverviewSource]: `GraphDao`'s ledger tables joined into
 * the raw, unmerged [GraphOverview] the desktop reads off `nodes.jsonl` and
 * `chains.jsonl` (`src/store/graph.ts`).
 *
 * Mapping (append order is the ledger's identity, so it is never re-sorted):
 *
 * - one [GraphNodeRecord] per `graph_nodes` row, in `seq` order. Duplicate ids
 *   stay duplicate lines: a later row for the same id is a link-append, and
 *   [mergeGraph] folds it exactly like `getGraph` does.
 * - [GraphNodeRecord.aliases] are the row's `graph_node_aliases` rows in `idx`
 *   order, verbatim. Nothing is deduplicated here; merge-time folding owns
 *   that.
 * - one [GraphChainRecord] per `graph_chains` row, in `seq` order, with its
 *   `graph_chain_premises` rows in `idx` order. Premise order is the stored
 *   assertion's order, not a sorted one.
 * - names, statements, conclusions and timestamps copy the stored columns.
 *
 * Malformed rows are skipped, never guessed at - the same doctrine as the
 * desktop fs adapter's strict shape guards (`readValid` in
 * `src/store/graph.ts`):
 *
 * - a node row with a blank id and a chain row with a blank id or conclusion
 *   carry no identity, so they cannot be merged or resolved; they are dropped.
 * - an alias or premise row whose parent row is absent attaches to nothing and
 *   is ignored (the foreign keys should make this impossible; a database
 *   opened without them can still hold one).
 * - a premise naming a node that has no row is kept: endpoint existence is
 *   the derivation's concern ([graphListReady] renders an unknown id as
 *   itself), not the ledger reader's.
 *
 * Every read runs on [Dispatchers.IO] (Room's suspend queries must never touch
 * the main thread). The four queries are not one transaction, so a graph
 * rewrite running between them could tear this snapshot; the graph screen
 * reloads on change and the next read heals it.
 */
class GraphDaoSource(private val dao: GraphDao) : GraphOverviewSource {
    override suspend fun load(): GraphOverview = withContext(Dispatchers.IO) {
        // Ordered by (parent seq, idx) in the DAO; sorting by idx again keeps
        // the child order explicit and independent of the query's ORDER BY.
        val aliasesByNode = dao.nodeAliases()
            .groupBy { it.nodeSeq }
            .mapValues { (_, rows) -> rows.sortedBy { it.idx } }
        val premisesByChain = dao.chainPremises()
            .groupBy { it.chainSeq }
            .mapValues { (_, rows) -> rows.sortedBy { it.idx } }

        val nodes = dao.nodes().mapNotNull { row ->
            if (row.id.isBlank()) return@mapNotNull null
            GraphNodeRecord(
                id = row.id,
                name = row.name,
                statement = row.statement,
                aliases = aliasesByNode[row.seq].orEmpty().map { it.alias },
                createdAt = row.createdAt,
            )
        }
        val chains = dao.chains().mapNotNull { row ->
            if (row.id.isBlank() || row.conclusion.isBlank()) return@mapNotNull null
            GraphChainRecord(
                id = row.id,
                premises = premisesByChain[row.seq].orEmpty().map { it.nodeId },
                conclusion = row.conclusion,
                createdAt = row.createdAt,
            )
        }

        GraphOverview(nodes = nodes, chains = chains)
    }
}
