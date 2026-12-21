package dev.learnharness.android.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [graphLayout] as pure data: layering by longest premise depth, the stable
 * id order, the isolated final row, and the normalized bounds. No Compose, no
 * clock, no input-order dependence.
 */
class GraphLayoutTest {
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

    @Test
    fun emptyGraphLaysOutNothing() {
        val layout = graphLayout(emptyList(), emptyList())

        assertTrue(layout.nodes.isEmpty())
        assertNull(layout.node("anything"))
    }

    @Test
    fun singleChainPutsTheConclusionBelowItsPremise() {
        val layout = graphLayout(
            nodes = listOf(node("a", "Alpha"), node("b", "Beta")),
            chains = listOf(chain("arg", conclusion = "b", "a")),
        )

        val premise = layout.node("a")!!
        val conclusion = layout.node("b")!!
        assertEquals(0, premise.layer)
        assertEquals(1, conclusion.layer)
        assertTrue("conclusions sit below premises", premise.y < conclusion.y)
        assertEquals("Alpha", premise.name)
        assertFalse(premise.isolated)
        assertFalse(conclusion.isolated)
    }

    @Test
    fun diamondTakesTheLongestPremiseDepth() {
        val layout = graphLayout(
            nodes = listOf(node("a"), node("b"), node("c"), node("d")),
            chains = listOf(
                chain("ab", conclusion = "b", "a"),
                chain("ac", conclusion = "c", "a"),
                chain("bd", conclusion = "d", "b"),
                chain("cd", conclusion = "d", "c"),
                // A shortcut must not shorten the long way around.
                chain("ad", conclusion = "d", "a"),
            ),
        )

        assertEquals(0, layout.node("a")!!.layer)
        assertEquals(1, layout.node("b")!!.layer)
        assertEquals(1, layout.node("c")!!.layer)
        assertEquals(2, layout.node("d")!!.layer)
    }

    @Test
    fun isolatedNodesFillTheFinalRow() {
        val layout = graphLayout(
            nodes = listOf(node("a"), node("b"), node("c"), node("d")),
            chains = listOf(chain("ab", conclusion = "b", "a")),
        )

        val conclusion = layout.node("b")!!
        val isolated = listOf(layout.node("c")!!, layout.node("d")!!)
        assertEquals(listOf(2, 2), isolated.map { it.layer })
        assertTrue(isolated.all { it.isolated })
        assertTrue("the isolated row is last", isolated.all { it.y > conclusion.y })
        assertEquals(listOf("c", "d"), isolated.map { it.id })
    }

    @Test
    fun everyCoordinateStaysInsideTheUnitSquare() {
        val nodes = (1..7).map { node("n$it") }
        val layout = graphLayout(
            nodes = nodes,
            chains = listOf(
                chain("c1", conclusion = "n2", "n1"),
                chain("c2", conclusion = "n3", "n1"),
                chain("c3", conclusion = "n4", "n2", "n3"),
                chain("c4", conclusion = "n5", "n4"),
                // n6/n7 stay isolated: the final row is inside the bounds too.
            ),
        )

        assertEquals(nodes.size, layout.nodes.size)
        for (placed in layout.nodes) {
            assertTrue("x in bounds: $placed", placed.x in 0f..1f)
            assertTrue("y in bounds: $placed", placed.y in 0f..1f)
        }
        // Rows fill evenly: one node centers, a full row keeps margins.
        assertEquals(0.5f, layout.node("n1")!!.x)
    }

    @Test
    fun inputOrderNeverChangesTheLayout() {
        val nodes = listOf(node("b", "Beta"), node("a", "Alpha"), node("c", "Gamma"))
        val chains = listOf(
            chain("bc", conclusion = "c", "b"),
            chain("ac", conclusion = "c", "a"),
        )

        val forward = graphLayout(nodes, chains)
        val reversed = graphLayout(nodes.reversed(), chains.reversed())

        assertEquals(forward.nodes, reversed.nodes)
        // Within a layer the id order is the tie-break, not the input order.
        assertEquals(
            listOf("a", "b"),
            forward.nodes.filter { it.layer == 0 }.map { it.id },
        )
    }

    @Test
    fun aCycleSharesOneLayerInsteadOfSpinning() {
        val layout = graphLayout(
            nodes = listOf(node("a"), node("b")),
            chains = listOf(
                chain("ab", conclusion = "b", "a"),
                chain("ba", conclusion = "a", "b"),
            ),
        )

        assertEquals(layout.node("a")!!.layer, layout.node("b")!!.layer)
    }
}
