package dev.learnharness.android.session

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [graphForceLayout] as pure data: the seeded settle spreads chains, separates
 * disconnected components, keeps isolated propositions on a ring, never
 * leaves the unit square (or produces NaN/Infinity), and is independent of
 * input order. No Compose, no clock.
 */
class GraphForceLayoutTest {
    private fun node(id: String, name: String = id): GraphNodeSummary =
        GraphNodeSummary(id = id, name = name)

    private fun chain(
        id: String,
        conclusion: String,
        vararg premises: String,
    ): GraphChainSummary = GraphChainSummary(
        id = id,
        premises = premises.map { node(it) },
        conclusion = node(conclusion),
    )

    private fun distance(a: GraphLayoutNode, b: GraphLayoutNode): Float =
        hypot(a.x - b.x, a.y - b.y)

    private fun centroid(layout: GraphLayout, ids: List<String>): Pair<Float, Float> {
        val placed = ids.map { layout.node(it)!! }
        return placed.sumOf { it.x.toDouble() }.toFloat() / placed.size to
            placed.sumOf { it.y.toDouble() }.toFloat() / placed.size
    }

    @Test
    fun emptyGraphLaysOutNothing() {
        val layout = graphForceLayout(emptyList(), emptyList())

        assertTrue(layout.nodes.isEmpty())
    }

    @Test
    fun singleNodeSitsAtTheCenter() {
        val layout = graphForceLayout(listOf(node("solo")), emptyList())

        val placed = layout.node("solo")!!
        assertEquals(0.5f, placed.x, 1e-6f)
        assertEquals(0.5f, placed.y, 1e-6f)
        assertTrue(placed.isolated)
    }

    @Test
    fun aChainSpreadsAlongTheForceDirection() {
        val layout = graphForceLayout(
            nodes = listOf(node("a"), node("b"), node("c")),
            chains = listOf(
                chain("ab", conclusion = "b", "a"),
                chain("bc", conclusion = "c", "b"),
            ),
        )

        val a = layout.node("a")!!
        val b = layout.node("b")!!
        val c = layout.node("c")!!
        // Link springs push neighbors to a stable, non-zero separation -
        // without the settle every node would sit on one point.
        assertTrue("a and b separate", distance(a, b) > 0.1f)
        assertTrue("b and c separate", distance(b, c) > 0.1f)
        // The chain is a line: the middle node sits between its neighbors.
        val endToEnd = distance(a, c)
        assertTrue(endToEnd > distance(a, b))
        assertTrue(endToEnd > distance(b, c))
    }

    @Test
    fun disconnectedComponentsSeparate() {
        val layout = graphForceLayout(
            nodes = listOf(node("a"), node("b"), node("c"), node("d")),
            chains = listOf(
                chain("ab", conclusion = "b", "a"),
                chain("cd", conclusion = "d", "c"),
            ),
        )

        val (ax, ay) = centroid(layout, listOf("a", "b"))
        val (cx, cy) = centroid(layout, listOf("c", "d"))
        val between = hypot(ax - cx, ay - cy)
        val within = (distance(layout.node("a")!!, layout.node("b")!!) +
            distance(layout.node("c")!!, layout.node("d")!!)) / 2f
        // Repulsion pushes the two blobs apart past their own link length.
        assertTrue("components $between apart vs $within within", between > within)
    }

    @Test
    fun isolatedNodesSitOnARing() {
        val layout = graphForceLayout(
            nodes = listOf(node("a"), node("b"), node("c"), node("d"), node("e")),
            chains = listOf(chain("ab", conclusion = "b", "a")),
        )

        val isolated = listOf("c", "d", "e").map { layout.node(it)!! }
        assertTrue(isolated.all { it.isolated })
        val centerX = isolated.sumOf { it.x.toDouble() }.toFloat() / isolated.size
        val centerY = isolated.sumOf { it.y.toDouble() }.toFloat() / isolated.size
        val radii = isolated.map { hypot(it.x - centerX, it.y - centerY) }
        // A circle stays a circle under the aspect-preserving normalization.
        assertTrue("radii $radii are equal", radii.max() - radii.min() < 1e-4f)
        assertTrue("ring has a real radius", radii.min() > 0f)
    }

    @Test
    fun inputOrderNeverChangesTheLayout() {
        val nodes = listOf(node("b", "Beta"), node("a", "Alpha"), node("c", "Gamma"), node("d", "Delta"))
        val chains = listOf(
            chain("bc", conclusion = "c", "b"),
            chain("ac", conclusion = "c", "a"),
            chain("cd", conclusion = "d", "c"),
        )

        val forward = graphForceLayout(nodes, chains)
        val reversed = graphForceLayout(nodes.reversed(), chains.reversed())

        assertEquals(forward.nodes, reversed.nodes)
    }

    @Test
    fun coordinatesAreFiniteAndInsideTheUnitSquare() {
        val layout = graphForceLayout(
            nodes = (1..9).map { node("n$it") },
            chains = listOf(
                chain("12", conclusion = "n2", "n1"),
                chain("23", conclusion = "n3", "n2"),
                chain("34", conclusion = "n4", "n3"),
                // A cycle must not spin the settle into huge values.
                chain("45", conclusion = "n5", "n4"),
                chain("54", conclusion = "n4", "n5"),
                chain("56", conclusion = "n6", "n5"),
                // A self-loop contributes no spring at all.
                chain("77", conclusion = "n7", "n7"),
            ),
        )

        assertEquals(9, layout.nodes.size)
        for (placed in layout.nodes) {
            assertTrue("x finite: $placed", placed.x.isFinite())
            assertTrue("y finite: $placed", placed.y.isFinite())
            assertTrue("x in bounds: $placed", placed.x in 0f..1f)
            assertTrue("y in bounds: $placed", placed.y in 0f..1f)
        }
    }

    @Test
    fun allIsolatedNodesStillFillTheUnitSquare() {
        val layout = graphForceLayout((1..4).map { node("n$it") }, emptyList())

        assertEquals(4, layout.nodes.size)
        assertTrue(layout.nodes.all { it.isolated })
        for (placed in layout.nodes) {
            assertTrue(placed.x in 0f..1f && placed.y in 0f..1f)
        }
        // Four points on a ring are distinct.
        assertEquals(4, layout.nodes.map { it.x to it.y }.toSet().size)
    }

    @Test
    fun theLayeredProjectionStaysTheMembershipAndMetadataSource() {
        val nodes = listOf(node("a"), node("b"), node("c"), node("d"))
        val chains = listOf(
            chain("ab", conclusion = "b", "a"),
            chain("bd", conclusion = "d", "b"),
        )

        val layered = graphLayout(nodes, chains)
        val forced = graphForceLayout(nodes, chains)

        assertEquals(
            layered.nodes.map { Triple(it.id, it.layer, it.isolated) },
            forced.nodes.map { Triple(it.id, it.layer, it.isolated) },
        )
        // Only the coordinates come from the settle.
        assertEquals(layered.nodes.map { it.name }, forced.nodes.map { it.name })
    }
}
