package dev.learnharness.android.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GraphNodeDetailState.from] over hand-built list snapshots: the two chain
 * roles, their overlap, the unknown id, and the blank-statement fallback.
 * No holder, no Room - the projection is pure.
 */
class GraphNodeDetailTest {
    private val alpha = GraphNodeSummary(
        id = "n_alpha",
        name = "Alpha",
        statement = "Alpha is the first proposition.",
        aliases = listOf("A", "A", " "),
        createdAt = "2026-01-01",
    )
    private val beta = GraphNodeSummary(
        id = "n_beta",
        name = "Beta",
        statement = "Beta follows from Alpha.",
        createdAt = "2026-01-02",
    )
    private val gamma = GraphNodeSummary(
        id = "n_gamma",
        name = "Gamma",
        statement = "Gamma is the conclusion.",
        createdAt = "2026-01-03",
    )

    /** Alpha is a premise here, Beta the conclusion. */
    private val ab = GraphChainSummary(
        id = "arg_ab",
        premises = listOf(alpha),
        conclusion = beta,
        createdAt = beta.createdAt,
    )

    /** Gamma is a premise here, Alpha the conclusion. */
    private val ga = GraphChainSummary(
        id = "arg_ga",
        premises = listOf(gamma),
        conclusion = alpha,
        createdAt = alpha.createdAt,
    )

    private fun state(
        nodes: List<GraphNodeSummary> = listOf(alpha, beta, gamma),
        chains: List<GraphChainSummary> = listOf(ab, ga),
    ) = GraphListUiState(status = GraphListStatus.Ready(chains = chains, nodes = nodes))

    @Test
    fun aPremiseOnlyNodeListsTheChainsItFeeds() {
        val detail = GraphNodeDetailState.from(state(), gamma.id)

        assertEquals(gamma, detail.node)
        assertFalse(detail.isMissing)
        assertEquals(listOf("arg_ga"), detail.premiseOf.map { it.id })
        assertTrue(detail.conclusionOf.isEmpty())
        assertEquals(1, detail.chainCount)
    }

    @Test
    fun aConclusionOnlyNodeListsTheChainsThatConcludeIt() {
        val detail = GraphNodeDetailState.from(state(), beta.id)

        assertEquals(beta, detail.node)
        assertEquals(listOf("arg_ab"), detail.conclusionOf.map { it.id })
        assertTrue(detail.premiseOf.isEmpty())
    }

    @Test
    fun aNodeInBothRolesKeepsEachGroupAndDedupesAliases() {
        val detail = GraphNodeDetailState.from(state(), alpha.id)

        assertEquals(listOf("arg_ab"), detail.premiseOf.map { it.id })
        assertEquals(listOf("arg_ga"), detail.conclusionOf.map { it.id })
        assertEquals(2, detail.chainCount)
        // Repeated and blank phrasings collapse; the ledger order stands.
        assertEquals(listOf("A"), detail.aliases)
    }

    @Test
    fun anUnknownIdIsTheMissingState() {
        val detail = GraphNodeDetailState.from(state(), "n_missing")

        assertTrue(detail.isMissing)
        assertNull(detail.node)
        assertEquals("", detail.title)
        assertEquals("", detail.statement)
        assertTrue(detail.premiseOf.isEmpty())
        assertTrue(detail.conclusionOf.isEmpty())
        assertTrue(detail.aliases.isEmpty())
        assertEquals(0, detail.chainCount)
    }

    @Test
    fun aBlankStatementFallsBackToTheName() {
        val quiet = GraphNodeSummary(id = "n_quiet", name = "Quiet proposition", statement = "")
        val detail = GraphNodeDetailState.from(
            state(nodes = listOf(quiet), chains = emptyList()),
            quiet.id,
        )

        assertEquals("Quiet proposition", detail.title)
        assertEquals("Quiet proposition", detail.statement)
    }
}
