package dev.learnharness.android.session

import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.SessionListItem
import com.learnharness.android.ui.model.sessionMeta

/**
 * Fuzzy-ranked session search for the Android session list.
 *
 * The list used to substring-filter titles; this slice ranks instead, reusing
 * the [fuzzyScore] port (`src/core/fuzzy.ts`, shared with the model picker and
 * the graph list) rather than growing a second scorer. The title is the
 * primary field and the row's meta line ([sessionMeta], the sidebar's second
 * line) is the secondary one:
 *
 * - the kind filter runs first, so ranking never sees an excluded row,
 * - a blank query keeps the filtered input order,
 * - a title match always outranks a meta-only match, and
 * - equal scores keep the input order, which is the caller's recency order.
 *
 * Non-matches (no title and no meta hit) are dropped. [nowMillis] only feeds
 * [sessionMeta]'s relative time; tests pin it, production takes the clock.
 */
fun rankSessions(
    sessions: List<SessionListItem>,
    query: String,
    kindFilter: SessionKindFilter,
    nowMillis: Long = System.currentTimeMillis(),
): List<SessionListItem> {
    val matchingKind = sessions.filter { kindFilter.accepts(it.kind) }
    if (query.isBlank()) return matchingKind

    return matchingKind
        .mapIndexedNotNull { index, item ->
            val titleScore = fuzzyScore(query, item.title) ?: 0
            val metaScore = fuzzyScore(query, sessionMeta(item, nowMillis)) ?: 0
            if (titleScore == 0 && metaScore == 0) {
                null
            } else {
                RankedSession(item = item, titleScore = titleScore, metaScore = metaScore, index = index)
            }
        }
        .sortedWith(
            compareByDescending<RankedSession> { it.titleScore }
                .thenByDescending { it.metaScore }
                .thenBy { it.index },
        )
        .map { it.item }
}

/** One scored row: the two field scores plus its position for stable ties. */
private data class RankedSession(
    val item: SessionListItem,
    val titleScore: Int,
    val metaScore: Int,
    val index: Int,
)
