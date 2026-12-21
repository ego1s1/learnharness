package dev.learnharness.android.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * GraphListState against a scripted [GraphOverviewSource] - no Room, no DAO.
 * The scope is one dispatcher thread, the same confinement the production
 * holder gets from the main thread.
 */
class GraphListStateTest {
    private lateinit var dispatcher: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope

    private val alpha = GraphNodeRecord(
        id = "n_alpha",
        name = "Alpha",
        statement = "Alpha is the first proposition.",
        aliases = listOf("A"),
        createdAt = "2026-01-01",
    )
    private val beta = GraphNodeRecord(
        id = "n_beta",
        name = "Beta",
        statement = "Beta follows from Alpha.",
        createdAt = "2026-01-02",
    )
    private val gamma = GraphNodeRecord(
        id = "n_gamma",
        name = "Gamma",
        statement = "Gamma is the conclusion.",
        createdAt = "2026-01-03",
    )

    @Before
    fun setUp() {
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dispatcher.close()
    }

    // ─── ready projection ─────────────────────────────────────────────

    @Test
    fun readyMergesLedgerLinesAndProjectsChainSummaries() = runBlocking {
        val source = FakeGraphSource {
            GraphOverview(
                nodes = listOf(
                    alpha,
                    beta,
                    gamma,
                    // A link-append: same id, a phrasing instead of a rename.
                    alpha.copy(
                        name = "Renamed",
                        statement = "Another phrasing of Alpha.",
                        aliases = listOf("Alpha two"),
                        createdAt = "2026-09-09",
                    ),
                ),
                chains = listOf(
                    GraphChainRecord(
                        id = "arg_first",
                        premises = listOf("n_alpha", "n_beta"),
                        conclusion = "n_gamma",
                        createdAt = "2026-02-02",
                    ),
                    // The same argument asserted again, premises reordered.
                    GraphChainRecord(
                        id = "arg_second",
                        premises = listOf("n_beta", "n_alpha"),
                        conclusion = "n_gamma",
                        createdAt = "2026-03-03",
                    ),
                ),
            )
        }
        val graph = GraphListState(source, scope)

        graph.load()

        val state = graph.state.await { it.status is GraphListStatus.Ready }
        assertEquals(1, state.chains.size)
        val chain = state.chains.single()
        // The first line's id stands, and the conclusion is the label.
        assertEquals("arg_first", chain.id)
        assertEquals("Gamma", chain.label)
        assertEquals(3, chain.propositionCount)
        assertEquals(listOf("Alpha", "Beta"), chain.premises.map { it.name })
        assertEquals("Alpha, Beta → Gamma", chain.line)
        // The conclusion node's date is the row's date, not the chain line's.
        assertEquals("2026-01-03", chain.createdAt)
        // Nodes merge: the first line's name stands; the later phrasing joins aliases.
        assertEquals(3, state.nodes.size)
        val merged = state.nodes.single { it.id == "n_alpha" }
        assertEquals("Alpha", merged.name)
        assertEquals("Alpha is the first proposition.", merged.statement)
        assertEquals(listOf("A", "Another phrasing of Alpha.", "Alpha two"), merged.aliases)
        assertEquals("2026-01-01", merged.createdAt)
    }

    @Test
    fun anEmptyGraphIsReadyWithNoChains() = runBlocking {
        val graph = GraphListState(FakeGraphSource { GraphOverview() }, scope)

        graph.load()

        val state = graph.state.await { it.status is GraphListStatus.Ready }
        assertTrue(state.chains.isEmpty())
        assertTrue(state.nodes.isEmpty())
        assertTrue(state.visibleChains.isEmpty())
    }

    @Test
    fun anUnresolvedMemberReadsAsItsId() = runBlocking {
        val source = FakeGraphSource {
            GraphOverview(
                chains = listOf(
                    GraphChainRecord(id = "arg_x", premises = listOf("n_missing"), conclusion = "n_ghost"),
                ),
            )
        }
        val graph = GraphListState(source, scope)

        graph.load()

        val chain = graph.state.await { it.status is GraphListStatus.Ready }.chains.single()
        assertEquals("n_ghost", chain.label)
        assertEquals(listOf("n_missing"), chain.premises.map { it.name })
        assertEquals("n_missing → n_ghost", chain.line)
    }

    // ─── search ──────────────────────────────────────────────────────

    @Test
    fun theQueryFiltersByFuzzyMatchOverMemberText() = runBlocking {
        val delta = GraphNodeRecord(id = "n_delta", name = "Delta", statement = "Eigenvalues by hand.")
        val source = FakeGraphSource {
            GraphOverview(
                nodes = listOf(alpha, beta, gamma, delta),
                chains = listOf(
                    GraphChainRecord(id = "arg_ab", premises = listOf("n_alpha"), conclusion = "n_beta"),
                    GraphChainRecord(id = "arg_gd", premises = listOf("n_gamma"), conclusion = "n_delta"),
                ),
            )
        }
        val graph = GraphListState(source, scope)
        graph.load()
        graph.state.await { it.status is GraphListStatus.Ready }

        // Label match: Delta's chain.
        graph.setQuery("delta")
        assertEquals(listOf("arg_gd"), graph.state.value.visibleChains.map { it.id })

        // Statement-only match: Alpha's statement names it.
        graph.setQuery("first proposition")
        assertEquals(listOf("arg_ab"), graph.state.value.visibleChains.map { it.id })

        // A no-match search is not an error: the graph stays loaded.
        graph.setQuery("no-such-chain")
        assertTrue(graph.state.value.visibleChains.isEmpty())
        assertTrue(graph.state.value.status is GraphListStatus.Ready)

        // Clearing restores the label order.
        graph.setQuery("")
        assertEquals(listOf("arg_ab", "arg_gd"), graph.state.value.visibleChains.map { it.id })
    }

    // ─── selection ───────────────────────────────────────────────────

    @Test
    fun selectingAChainOpensItAndReloadKeepsOnlyASurvivingSelection() = runBlocking {
        var overview = GraphOverview(
            nodes = listOf(alpha, beta, gamma),
            chains = listOf(
                GraphChainRecord(id = "arg_ab", premises = listOf("n_alpha"), conclusion = "n_beta"),
                GraphChainRecord(id = "arg_bg", premises = listOf("n_beta"), conclusion = "n_gamma"),
            ),
        )
        val graph = GraphListState(FakeGraphSource { overview }, scope)
        graph.load()
        graph.state.await { it.status is GraphListStatus.Ready }

        graph.selectChain("arg_bg")
        assertEquals("arg_bg", graph.state.value.selectedChainId)
        assertEquals("Gamma", graph.state.value.selectedChain?.label)

        // An id outside the snapshot never becomes a selection.
        graph.selectChain("arg_missing")
        assertEquals("arg_bg", graph.state.value.selectedChainId)

        // A reload that still has the chain keeps the selection.
        graph.load()
        graph.state.await { it.status is GraphListStatus.Ready && it.selectedChainId == "arg_bg" }

        // A reload without it prunes the selection.
        overview = overview.copy(
            chains = listOf(GraphChainRecord(id = "arg_ab", premises = listOf("n_alpha"), conclusion = "n_beta")),
        )
        graph.load()
        val state = graph.state.await { it.status is GraphListStatus.Ready && it.chains.size == 1 }
        assertNull(state.selectedChainId)
        assertNull(state.selectedChain)
    }

    // ─── failure ─────────────────────────────────────────────────────

    @Test
    fun aThrownLoadBecomesFailedAndARetryRecovers() = runBlocking {
        var fail = true
        val source = FakeGraphSource {
            if (fail) throw IllegalStateException("graph exploded")
            GraphOverview(nodes = listOf(alpha))
        }
        val graph = GraphListState(source, scope)

        graph.load()

        val failed = graph.state.await { it.status is GraphListStatus.Failed }
        assertEquals("graph exploded", (failed.status as GraphListStatus.Failed).message)

        fail = false
        graph.load()

        val ready = graph.state.await { it.status is GraphListStatus.Ready }
        assertEquals(1, ready.nodes.size)
        assertEquals(2, source.calls)
    }

    @Test
    fun aFailureWithoutAMessageUsesTheDesktopCopy() = runBlocking {
        val graph = GraphListState(FakeGraphSource { throw IllegalStateException() }, scope)

        graph.load()

        val state = graph.state.await { it.status is GraphListStatus.Failed }
        assertEquals(GRAPH_LOAD_ERROR, (state.status as GraphListStatus.Failed).message)
    }

    // ─── helpers ─────────────────────────────────────────────────────

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withTimeout(5_000) { first(predicate) }

    private class FakeGraphSource(
        private val result: suspend () -> GraphOverview,
    ) : GraphOverviewSource {
        var calls = 0

        override suspend fun load(): GraphOverview {
            calls++
            return result()
        }
    }
}
