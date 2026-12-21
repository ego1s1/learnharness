package learnharness.contracts

/**
 * Graph contract shapes (`src/core/contracts/graph.ts`).
 *
 * PR-2 ports only [EmissionStats]: `ExtractionRunUsage.stats` carries it in
 * the chat record, so it is part of the core chat-record shape. Every other
 * graph type is deferred to the PR that owns it: ledger record types to PR-3
 * (persistence adapters) and derived snapshot/extraction types to PR-7
 * (graph basics).
 */

/** Counts merged into graph ledgers by one extraction run, also saved with
 *  extraction usage. Older usage records may omit [chains] and carry edge
 *  counts instead; current merges write chain counts. */
data class EmissionStats(
    /** New graph nodes appended. */
    val nodes: Long,
    /** New reasoning chains appended. */
    val chains: Long? = null,
    /** Chains removed by simplification during this merge, separate from new
     *  appends counted in [chains]. Absent contributes zero removals. */
    val droppedChains: Long? = null
)
