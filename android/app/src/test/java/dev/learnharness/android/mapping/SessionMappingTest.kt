package dev.learnharness.android.mapping

import com.learnharness.android.ui.mapping.toSessionListItem
import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.SessionPhase
import dev.learnharness.android.persistence.ContractJson
import dev.learnharness.android.persistence.GoldenFixtures
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatListItem
import learnharness.contracts.ChatSummary
import learnharness.contracts.Phase3
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The session-list adapter over real golden records: the summary fields copy
 * verbatim, and the live turn/compaction flags come from the caller, never
 * from the saved record.
 */
class SessionMappingTest {

    private fun goldenSummary(
        name: String,
        phase: Phase3,
        pendingQuestion: Boolean = false,
        pendingProblem: Boolean = false,
    ): ChatSummary {
        val record = ContractJson.chatRecord(ContractJson.chatRecordFromJson(GoldenFixtures.chat(name)))
        return ChatSummary(
            id = record.id,
            title = record.title,
            createdAt = record.createdAt,
            updatedAt = record.updatedAt,
            kind = record.effectiveKind(),
            messageCount = record.messages.size,
            phase = phase,
            pendingQuestion = pendingQuestion,
            pendingProblem = pendingProblem,
            settings = record.settings,
        )
    }

    @Test
    fun goldenTeachSummaryProjectsIntoARow() {
        val summary = goldenSummary("chat_mv27rrra_feff23b6", Phase3.TEACH, pendingQuestion = true)
        val item = ChatListItem(summary = summary, busy = true, compacting = false)

        val row = item.toSessionListItem()

        assertEquals(summary.id, row.id)
        assertEquals(summary.title, row.title)
        assertEquals(summary.updatedAt, row.updatedAt)
        assertEquals(SessionKind.TEACH, row.kind)
        assertEquals(SessionPhase.TEACH, row.phase)
        assertEquals(95, row.messageCount)
        assertEquals(true, row.pendingQuestion)
        assertEquals(false, row.pendingProblem)
        assertEquals(true, row.busy)
        assertEquals(false, row.compacting)
    }

    @Test
    fun goldenPracticeSummaryKeepsItsKindAndProblemFlag() {
        val summary = goldenSummary("chat_mv293wv5_10656952", Phase3.TEACH, pendingProblem = true)
        val row = ChatListItem(summary = summary, busy = false, compacting = false).toSessionListItem()

        assertEquals(SessionKind.PRACTICE, row.kind)
        assertEquals(18, row.messageCount)
        assertEquals(true, row.pendingProblem)
        assertEquals(false, row.pendingQuestion)
    }

    @Test
    fun liveFlagsOverrideTheItemsOwnState() {
        val summary = goldenSummary("chat_mv27rrra_feff23b6", Phase3.PROBE)
        val item = ChatListItem(summary = summary, busy = false, compacting = false)

        val row = item.toSessionListItem(busy = true, compacting = true)

        assertEquals(true, row.busy)
        assertEquals(true, row.compacting)
    }

    @Test
    fun everyPhaseMaps() {
        val summary = goldenSummary("chat_mv293wv5_10656952", Phase3.PROBE)
        val item = ChatListItem(summary = summary, busy = false, compacting = false)

        assertEquals(SessionPhase.PROBE, item.toSessionListItem().phase)
        assertEquals(SessionPhase.PLAN, item.copy(summary = summary.copy(phase = Phase3.PLAN)).toSessionListItem().phase)
        assertEquals(SessionPhase.TEACH, item.copy(summary = summary.copy(phase = Phase3.TEACH)).toSessionListItem().phase)
    }

    @Test
    fun everyKindMaps() {
        val summary = goldenSummary("chat_mv293wv5_10656952", Phase3.TEACH)
        val item = ChatListItem(summary = summary, busy = false, compacting = false)

        assertEquals(SessionKind.PRACTICE, item.toSessionListItem().kind)
        assertEquals(
            SessionKind.TEACH,
            item.copy(summary = summary.copy(kind = ChatKind.TEACH)).toSessionListItem().kind,
        )
    }
}
