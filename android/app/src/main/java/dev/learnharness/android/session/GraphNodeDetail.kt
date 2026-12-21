package dev.learnharness.android.session

/**
 * The node detail projection for the graph screen (parity row 19, the node
 * card after the chain list and the canvas).
 *
 * The desktop's node card (`components/graph-view.tsx`: `NodeCardText` plus
 * the Sessions block) is the surface this slice parallels: one proposition's
 * identity and the places it came from. Android's contracts carry no session
 * links on [GraphNodeSummary] yet, so the card's provenance section has no
 * counterpart here; what one list snapshot can answer is the node itself, its
 * recorded phrasings ([aliases]) and the reasoning chains it takes part in:
 *
 * - [premiseOf]: chains whose [GraphChainSummary.premises] contain the node,
 * - [conclusionOf]: chains whose conclusion is the node.
 *
 * A chain can land in both groups (a proposition that is a premise and a
 * conclusion of the same argument), and the groups keep the snapshot's own
 * chain order, so the detail reads in the same order as the list behind it.
 *
 * Plain data: [from] reads a [GraphListUiState] and never touches the holder.
 */
data class GraphNodeDetailState(
    /** The proposition the card describes, or null when the id is unknown. */
    val node: GraphNodeSummary?,
    val premiseOf: List<GraphChainSummary> = emptyList(),
    val conclusionOf: List<GraphChainSummary> = emptyList(),
    /** The node's phrasings: distinct, non-blank, in ledger order. */
    val aliases: List<String> = emptyList(),
) {
    /** True when [GraphNodeDetailState.from] found no node for the id. */
    val isMissing: Boolean get() = node == null

    /** The card's title: the node's name, or its id when the name is blank. */
    val title: String get() = node?.name?.takeIf { it.isNotBlank() } ?: node?.id.orEmpty()

    /**
     * The statement line, falling back to [title] when the ledger has no
     * statement: an empty field reads as the best identity anchor there is,
     * never as a blank row (the desktop's `nameOf` habit).
     */
    val statement: String get() = node?.statement?.takeIf { it.isNotBlank() } ?: title

    /** How many chain rows the card shows (one per group membership). */
    val chainCount: Int get() = premiseOf.size + conclusionOf.size

    companion object {
        /**
         * Projects [state] around [nodeId].
         *
         * An id that names no node in the snapshot returns the missing state
         * with every list empty - the card says so instead of inventing a
         * proposition from a chain mention.
         */
        fun from(state: GraphListUiState, nodeId: String): GraphNodeDetailState {
            val node = state.nodes.firstOrNull { it.id == nodeId }
                ?: return GraphNodeDetailState(node = null)
            return GraphNodeDetailState(
                node = node,
                premiseOf = state.chains.filter { chain -> chain.premises.any { it.id == nodeId } },
                conclusionOf = state.chains.filter { chain -> chain.conclusion.id == nodeId },
                aliases = node.aliases.filter { it.isNotBlank() }.distinct(),
            )
        }
    }
}
