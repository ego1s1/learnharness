package dev.learnharness.android.session

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.learnharness.android.persistence.GraphChainEntity
import dev.learnharness.android.persistence.GraphChainPremiseEntity
import dev.learnharness.android.persistence.GraphDao
import dev.learnharness.android.persistence.GraphNodeAliasEntity
import dev.learnharness.android.persistence.GraphNodeEntity
import dev.learnharness.android.persistence.LearnharnessDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [GraphDaoSource] over an in-memory Room graph ledger: the rows in, the raw
 * [GraphOverview] out, with append order and stored child order intact.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GraphDaoSourceTest {
    private lateinit var db: LearnharnessDatabase
    private lateinit var dao: GraphDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            LearnharnessDatabase::class.java,
        ).allowMainThreadQueries().build()
        db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
        dao = db.graphDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun anEmptyGraphLoadsEmpty() = runBlocking {
        assertEquals(GraphOverview(), GraphDaoSource(dao).load())
    }

    @Test
    fun nodeAndChainRowsMapInLedgerOrder() = runBlocking {
        val alpha = dao.insertNode(node("n_alpha", "Alpha", "Alpha is first.", "2026-01-01"))
        val beta = dao.insertNode(node("n_beta", "Beta", "Beta follows.", "2026-01-02"))
        // A link-append: the same id on a later line, never a replacement.
        val alphaAgain = dao.insertNode(node("n_alpha", "Alpha again", "Another phrasing.", "2026-02-02"))
        dao.insertNodeAliases(
            listOf(
                alias(alpha, idx = 0, "A"),
                alias(alpha, idx = 1, "Alpha one"),
                alias(alphaAgain, idx = 0, "A2"),
            ),
        )
        val chain = dao.insertChain(
            GraphChainEntity(id = "arg_ab", conclusion = "n_beta", createdAt = "2026-03-03"),
        )
        dao.insertChainPremises(
            listOf(GraphChainPremiseEntity(chainSeq = chain, idx = 0, nodeId = "n_alpha")),
        )

        val overview = GraphDaoSource(dao).load()

        assertEquals(
            GraphOverview(
                nodes = listOf(
                    GraphNodeRecord(
                        id = "n_alpha",
                        name = "Alpha",
                        statement = "Alpha is first.",
                        aliases = listOf("A", "Alpha one"),
                        createdAt = "2026-01-01",
                    ),
                    GraphNodeRecord(
                        id = "n_beta",
                        name = "Beta",
                        statement = "Beta follows.",
                        createdAt = "2026-01-02",
                    ),
                    GraphNodeRecord(
                        id = "n_alpha",
                        name = "Alpha again",
                        statement = "Another phrasing.",
                        aliases = listOf("A2"),
                        createdAt = "2026-02-02",
                    ),
                ),
                chains = listOf(
                    GraphChainRecord(
                        id = "arg_ab",
                        premises = listOf("n_alpha"),
                        conclusion = "n_beta",
                        createdAt = "2026-03-03",
                    ),
                ),
            ),
            overview,
        )
    }

    @Test
    fun premiseOrderIsTheStoredIdxOrder() = runBlocking {
        val chain = dao.insertChain(GraphChainEntity(id = "arg_abc", conclusion = "n_c", createdAt = "2026-04-04"))
        // Inserted shuffled; idx is the assertion's order.
        dao.insertChainPremises(
            listOf(
                GraphChainPremiseEntity(chainSeq = chain, idx = 2, nodeId = "n_c"),
                GraphChainPremiseEntity(chainSeq = chain, idx = 0, nodeId = "n_a"),
                GraphChainPremiseEntity(chainSeq = chain, idx = 1, nodeId = "n_b"),
            ),
        )

        val chainRecord = GraphDaoSource(dao).load().chains.single()

        assertEquals(listOf("n_a", "n_b", "n_c"), chainRecord.premises)
    }

    @Test
    fun aliasesAreReadAsStoredInIdxOrder() = runBlocking {
        val node = dao.insertNode(node("n_x", "X", "X is a proposition.", "2026-05-05"))
        dao.insertNodeAliases(
            listOf(
                alias(node, idx = 1, "second"),
                alias(node, idx = 0, "first"),
            ),
        )

        val nodeRecord = GraphDaoSource(dao).load().nodes.single()

        assertEquals(listOf("first", "second"), nodeRecord.aliases)
    }

    @Test
    fun rowsWithoutIdentityAreSkipped() = runBlocking {
        // No id: nothing to merge under, nothing to resolve a chain member to.
        dao.insertNode(node("", "Nameless", "No identity.", "2026-06-06"))
        dao.insertNode(node("n_ok", "Kept", "Has identity.", "2026-06-07"))
        // No conclusion: a chain that argues nothing.
        dao.insertChain(GraphChainEntity(id = "arg_empty", conclusion = "", createdAt = "2026-06-08"))

        val overview = GraphDaoSource(dao).load()

        assertEquals(listOf("n_ok"), overview.nodes.map { it.id })
        assertEquals(emptyList<GraphChainRecord>(), overview.chains)
    }

    private fun node(id: String, name: String, statement: String, createdAt: String) =
        GraphNodeEntity(id = id, name = name, statement = statement, createdAt = createdAt)

    private fun alias(nodeSeq: Long, idx: Int, alias: String) =
        GraphNodeAliasEntity(nodeSeq = nodeSeq, idx = idx, alias = alias)
}
