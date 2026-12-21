package learnharness.contracts

/**
 * Plan-tree shapes: the session-scoped dependency tree authored by the
 * teacher and stored on `ChatRecord.tree`
 * (`src/core/contracts/plan.ts`).
 *
 * PR-2 ports the stored shapes only. The derivations (`derivePlanStatuses`,
 * `derivePlanStatusesLh`, `derivedNodeStatus`, `PlanToolResult`) are deferred
 * to PR-5, which owns transcript projection.
 */

/** One authored plan node. */
data class PlanNode(
    /** Opaque, agent-chosen slug, stable across edits. */
    val id: String,
    /** Short label for the tree panel. */
    val title: String,
    /** 1-2 sentences: what this node covers. */
    val summary: String? = null
)

/** One prerequisite edge: [to] depends on [from]. */
data class PlanEdge(
    val from: String,
    val to: String
)

/** The stored tree. [version] increments on every mutation. */
data class PlanTree(
    val nodes: List<PlanNode> = emptyList(),
    val edges: List<PlanEdge> = emptyList(),
    val version: Int
)

/** Derived, never stored: a node's display status. */
enum class PlanNodeStatus(val wire: String) {
    CURRENT("current"),
    VISITED("visited"),
    UPCOMING("upcoming")
}
