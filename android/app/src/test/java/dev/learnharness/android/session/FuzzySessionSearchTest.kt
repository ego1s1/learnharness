package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.SessionListItem
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fuzzy session ranking over plain [SessionListItem] rows - no store, no UI.
 * The clock is pinned so [com.learnharness.android.ui.model.sessionMeta]'s
 * relative time is deterministic.
 */
class FuzzySessionSearchTest {
    @Test
    fun aBlankQueryKeepsTheInputOrder() {
        val rows = listOf(
            session("a", "Alpha"),
            session("b", "Beta"),
            session("c", "Gamma"),
        )

        assertEquals(rows, rankSessions(rows, "", SessionKindFilter.ALL, NOW))
        assertEquals(rows, rankSessions(rows, "   ", SessionKindFilter.ALL, NOW))
    }

    @Test
    fun aTitleMatchOutranksAMetaOnlyMatch() {
        val metaOnly = session("meta", "Algebra notes", pendingQuestion = true)
        val titleMatch = session("title", "Waiting queue")

        val ranked = rankSessions(listOf(metaOnly, titleMatch), "waiting", SessionKindFilter.ALL, NOW)

        // The meta row matches only through "Waiting for input · …"; the title
        // row matches the primary field, so it leads even though it came second.
        assertEquals(listOf(titleMatch, metaOnly), ranked)
    }

    @Test
    fun aSubsequenceMatchBeatsASubstringFreeNonMatch() {
        val buried = session("buried", "Kotlin coroutines")
        val prefix = session("prefix", "Coroutines deep dive")
        val nonMatch = session("none", "Algebra notes")

        val ranked = rankSessions(listOf(buried, nonMatch, prefix), "corout", SessionKindFilter.ALL, NOW)

        // A prefix hit scores above a buried substring, and the row with no
        // substring hit at all is dropped.
        assertEquals(listOf(prefix, buried), ranked)
    }

    @Test
    fun equalScoresKeepTheOriginalRecencyOrder() {
        val newer = session("newer", "Alpha newest")
        val weaker = session("weaker", "Notes on alpha")
        val older = session("older", "Alpha oldest")

        val ranked = rankSessions(listOf(newer, weaker, older), "alpha", SessionKindFilter.ALL, NOW)

        // newer and older tie on the title score; input order (recency) wins.
        assertEquals(listOf(newer, older, weaker), ranked)
    }

    @Test
    fun theKindFilterAppliesBeforeRanking() {
        val teach = session("teach", "Alpha teach", kind = SessionKind.TEACH)
        val practice = session("practice", "Alpha practice", kind = SessionKind.PRACTICE)
        val rows = listOf(teach, practice)

        assertEquals(rows, rankSessions(rows, "alpha", SessionKindFilter.ALL, NOW))
        assertEquals(listOf(teach), rankSessions(rows, "alpha", SessionKindFilter.TEACHING, NOW))
        assertEquals(listOf(practice), rankSessions(rows, "alpha", SessionKindFilter.PRACTICE, NOW))
        // The filter composes with the blank-query passthrough too.
        assertEquals(listOf(practice), rankSessions(rows, "", SessionKindFilter.PRACTICE, NOW))
    }

    @Test
    fun matchingIsCaseInsensitive() {
        val row = session("a", "Kotlin Coroutines")

        assertEquals(listOf(row), rankSessions(listOf(row), "KOTLIN", SessionKindFilter.ALL, NOW))
        assertEquals(listOf(row), rankSessions(listOf(row), "kotlin", SessionKindFilter.ALL, NOW))
    }

    // ─── helpers ─────────────────────────────────────────────────────

    private fun session(
        id: String,
        title: String,
        kind: SessionKind = SessionKind.TEACH,
        pendingQuestion: Boolean = false,
    ): SessionListItem = SessionListItem(
        id = id,
        title = title,
        updatedAt = UPDATED_AT,
        kind = kind,
        pendingQuestion = pendingQuestion,
    )

    private companion object {
        /** 2023-11-14T22:13:20Z. */
        const val NOW = 1_700_000_000_000L
        const val UPDATED_AT = "2023-11-13T00:00:00Z"
    }
}
