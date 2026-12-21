package dev.learnharness.android.session

import kotlin.math.max
import kotlin.math.min

/**
 * The graph canvas's layout (parity row 19, the canvas slice after the chain
 * list).
 *
 * The desktop settles the graph with a d3-force simulation
 * (`src/core/layout.ts`) and the canvas draws whatever world-space positions
 * come out (`components/graph-canvas.ts`). The phone slice keeps the
 * *structure* that simulation encodes and drops the simulation itself: a
 * deterministic layered layout, so the same graph always draws the same way
 * and nothing has to settle before the first frame.
 *
 * The rules:
 *
 * - **Layers are longest premise depth** ([premiseDepths], the same
 *   longest-path-over-SCC idea as the desktop's `inferenceDepths`): a
 *   proposition sits one row below the deepest premise that supports it, so
 *   every premise-to-conclusion edge reads downward. Cycles condense first
 *   (Tarjan SCC), so mutual support shares one row instead of spinning.
 * - **Stable order**: within a row, nodes sort by id; rows fill evenly across
 *   the width. Input order never matters.
 * - **Normalized**: every coordinate lands in `0..1` on both axes (one
 *   margin unit on each side), so the canvas just multiplies by its size.
 * - **Isolated nodes last**: a proposition in no chain has no dependency
 *   structure to place, so it lines up in its own final row (the desktop's
 *   orphan rule).
 *
 * Pure data in, pure data out: no Compose, no coroutines, no clock.
 */

/**
 * One merged proposition placed on the canvas.
 *
 * [layer] is the row index (0 = foundations, no premises below them; the
 * isolated row is last). [x]/[y] are normalized centers in `0..1`.
 */
data class GraphLayoutNode(
    val id: String,
    val name: String,
    val layer: Int,
    val x: Float,
    val y: Float,
    /** True when the node appears in no chain: the final row. */
    val isolated: Boolean = false,
)

/** The placed graph, in draw order (row by row, id within a row). */
data class GraphLayout(
    val nodes: List<GraphLayoutNode> = emptyList(),
) {
    private val byId: Map<String, GraphLayoutNode> = nodes.associateBy { it.id }

    /** The placement of [id], or null when the graph does not contain it. */
    fun node(id: String): GraphLayoutNode? = byId[id]
}

/**
 * Lays out [nodes] and [chains]: the projection [GraphListState] produces.
 *
 * Chain members that name no node still get placed (the projection already
 * falls back to the id as the name), so an argument's arrow never points at
 * nothing.
 */
fun graphLayout(
    nodes: List<GraphNodeSummary>,
    chains: List<GraphChainSummary>,
): GraphLayout {
    val members = LinkedHashMap<String, GraphNodeSummary>()
    for (node in nodes) members.putIfAbsent(node.id, node)
    for (chain in chains) {
        for (member in chain.members) members.putIfAbsent(member.id, member)
    }
    if (members.isEmpty()) return GraphLayout()

    val touched = LinkedHashSet<String>()
    val edges = ArrayList<PremiseEdge>()
    for (chain in chains) {
        touched += chain.conclusion.id
        for (premise in chain.premises) {
            touched += premise.id
            edges += PremiseEdge(premise.id, chain.conclusion.id)
        }
    }

    val isolated = members.keys.filter { it !in touched }.sorted()
    val depths = if (touched.isEmpty()) emptyMap() else premiseDepths(touched, edges)
    val deepest = depths.values.maxOrNull() ?: -1

    // Rows by depth, then the isolated row. Sorted maps and sorted ids make
    // the result independent of the input order.
    val rows = sortedMapOf<Int, MutableList<String>>()
    for (id in touched.sorted()) {
        rows.getOrPut(depths[id] ?: 0) { mutableListOf() } += id
    }
    if (isolated.isNotEmpty()) rows.getOrPut(deepest + 1) { mutableListOf() } += isolated

    val isolatedIds = isolated.toHashSet()
    val rowCount = rows.size
    val placed = ArrayList<GraphLayoutNode>(members.size)
    rows.entries.forEachIndexed { rowIndex, (layer, ids) ->
        // One margin unit above and below: centers live strictly inside 0..1.
        val y = (rowIndex + 1f) / (rowCount + 1f)
        ids.forEachIndexed { column, id ->
            placed += GraphLayoutNode(
                id = id,
                name = members.getValue(id).name,
                layer = layer,
                x = (column + 1f) / (ids.size + 1f),
                y = y,
                isolated = id in isolatedIds,
            )
        }
    }
    return GraphLayout(placed)
}

/** [graphLayout] over a ready snapshot (the screen's shape). */
fun graphLayout(ready: GraphListStatus.Ready): GraphLayout =
    graphLayout(ready.nodes, ready.chains)

/** One directed premise → conclusion relation. */
private data class PremiseEdge(val premise: String, val conclusion: String)

/** One iterative Tarjan frame: the node and the next successor to visit. */
private class DepthFrame(val id: String, var next: Int = 0)

/**
 * Longest premise depth per node (the desktop `inferenceDepths` port).
 *
 * Tarjan SCC condensation first (cycle-safe: mutual support shares its
 * component's depth), then the longest path over the always-acyclic
 * condensation. Tarjan emits sinks first, so descending component index is
 * topological order (sources first) and one pass suffices. Iterative, O(V+E),
 * deterministic.
 */
private fun premiseDepths(
    nodeIds: Collection<String>,
    edges: List<PremiseEdge>,
): Map<String, Int> {
    val valid = nodeIds.toSet()
    val adjacency = HashMap<String, MutableList<String>>()
    for (edge in edges) {
        if (edge.premise == edge.conclusion) continue
        if (edge.premise !in valid || edge.conclusion !in valid) continue
        adjacency.getOrPut(edge.premise) { mutableListOf() } += edge.conclusion
    }

    val num = HashMap<String, Int>()
    val low = HashMap<String, Int>()
    val onStack = HashSet<String>()
    val stack = ArrayDeque<String>()
    val component = HashMap<String, Int>()
    var counter = 0
    var componentCount = 0

    for (start in valid.sorted()) {
        if (start in num) continue
        num[start] = counter
        low[start] = counter
        counter++
        stack.addLast(start)
        onStack += start
        val work = ArrayDeque<DepthFrame>()
        work.addLast(DepthFrame(start))
        while (work.isNotEmpty()) {
            val frame = work.last()
            val node = frame.id
            val successors = adjacency[node].orEmpty()
            if (frame.next < successors.size) {
                val next = successors[frame.next]
                frame.next++
                if (next !in num) {
                    num[next] = counter
                    low[next] = counter
                    counter++
                    stack.addLast(next)
                    onStack += next
                    work.addLast(DepthFrame(next))
                } else if (next in onStack) {
                    low[node] = min(low.getValue(node), num.getValue(next))
                }
            } else {
                work.removeLast()
                if (low[node] == num[node]) {
                    while (true) {
                        val member = stack.removeLast()
                        onStack -= member
                        component[member] = componentCount
                        if (member == node) break
                    }
                    componentCount++
                }
                val parent = work.lastOrNull()?.id
                if (parent != null) {
                    low[parent] = min(low.getValue(parent), low.getValue(node))
                }
            }
        }
    }

    val predecessors = Array(componentCount) { sortedSetOf<Int>() }
    for (edge in edges) {
        val from = component[edge.premise] ?: continue
        val to = component[edge.conclusion] ?: continue
        if (from != to) predecessors[to] += from
    }
    val depth = IntArray(componentCount)
    for (c in componentCount - 1 downTo 0) {
        var d = 0
        for (p in predecessors[c]) d = max(d, depth[p] + 1)
        depth[c] = d
    }
    return nodeIds.associateWith { depth[component[it] ?: 0] }
}
