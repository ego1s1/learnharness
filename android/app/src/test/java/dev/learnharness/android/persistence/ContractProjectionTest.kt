package dev.learnharness.android.persistence

import learnharness.contracts.ChatKind
import learnharness.contracts.MarkerType
import learnharness.contracts.ModelRef
import learnharness.contracts.ThinkingLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Golden fixtures are real records from the desktop app. These tests pin the
 * PR-2 contract projections against them: a projection change that alters a
 * real record's meaning must fail here.
 */
class ContractProjectionTest {

    // ─── settings.json ───────────────────────────────────────────────────

    @Test
    fun settingsFixtureProjectsIntoTheContractRecord() {
        val settings = ContractJson.settingsFromJson(GoldenFixtures.settings())

        assertEquals(1, settings.version)
        assertEquals(false, settings.agent?.tools?.get("explain"))

        val strong = settings.models?.strong
        assertEquals(ModelRef("openrouter", "deepseek/deepseek-v4.1-flash"), strong?.model)
        assertEquals("openrouter:deepseek/deepseek-v4.1-flash", strong?.model?.qualified())
        assertEquals(ThinkingLevel.LOW, strong?.thinkingLevel)

        val vision = settings.models?.vision
        assertEquals(ModelRef("openrouter", "qwen/qwen3.8-max-0902"), vision?.model)

        // All three slots carry a model: first-run is configured.
        assertTrue(settings.models!!.configured)

        assertEquals(50_000, settings.compaction?.thresholdTokens)
        assertNull(settings.appearance)
        assertNull(settings.general)
        assertTrue("unknown top-level keys must land in extra", settings.extra.isEmpty())
    }

    // ─── chats/*.json ────────────────────────────────────────────────────

    @Test
    fun teachMasterProjectsEveryMessageShape() {
        val stored = ContractJson.chatRecordFromJson(GoldenFixtures.chat("chat_mv27rrra_feff23b6"))
        val record = ContractJson.chatRecord(stored)

        assertEquals("chat_mv27rrra_feff23b6", record.id)
        assertEquals("test session, no probing or teaching required. follow my orders:…", record.title)
        // Absent on disk: legacy version, still readable, kind reads as teach.
        assertEquals(1, record.version)
        assertTrue(record.isReadableByThisBuild())
        assertEquals(ChatKind.TEACH, record.effectiveKind())

        assertEquals(95, record.messages.size)
        assertTrue(record.messages.all { it.id.isNotEmpty() })

        val markers = record.messages.filterIsInstance<learnharness.contracts.LhMarkerMessage>()
        assertEquals(10, markers.size)
        val markerTypes = markers.mapNotNull { it.markerType }.toSet()
        assertTrue(markerTypes.containsAll(setOf(
            MarkerType.PROBE_HANDOFF,
            MarkerType.SUBAGENT_STEER,
            MarkerType.SUBAGENT_ABORT,
            MarkerType.PLAN_BLOCK,
            MarkerType.COMPACTION,
        )))

        val assistants = record.messages.filterIsInstance<learnharness.contracts.LhAssistantMessage>()
        assertEquals(40, assistants.size)
        assertTrue(assistants.all { it.usage.cost.total >= 0.0 && it.stopReason.isNotEmpty() })

        val toolResults = record.messages.filterIsInstance<learnharness.contracts.LhToolResultMessage>()
        assertEquals(29, toolResults.size)
        assertTrue(toolResults.all { it.toolCallId.isNotEmpty() && it.toolName.isNotEmpty() })

        // Per-chat model override and plan tree.
        assertEquals(ModelRef("openrouter", "deepseek/deepseek-v4.1-flash"), record.settings?.model)
        assertEquals(ThinkingLevel.LOW, record.settings?.thinkingLevel)
        assertNotNull(record.tree)
        assertEquals(1, record.tree!!.version)
        assertTrue(record.tree!!.nodes.isNotEmpty())
        assertTrue(record.tree!!.edges.isNotEmpty())

        // 25 turn records with steps.
        assertEquals(25, record.turns.size)
        assertTrue(record.turns.all { it.id.isNotEmpty() && it.steps.isNotEmpty() })
        assertTrue(record.turns.flatMap { it.steps }.any { it.reasoningTokens != null })
        assertTrue(record.extractions.isEmpty())
    }

    @Test
    fun practiceRecordKeepsItsKindAndMarkerCycle() {
        val stored = ContractJson.chatRecordFromJson(GoldenFixtures.chat("chat_mv293wv5_10656952"))
        val record = ContractJson.chatRecord(stored)

        assertEquals("chat_mv293wv5_10656952", record.id)
        assertEquals(ChatKind.PRACTICE, record.kind)
        assertEquals(ChatKind.PRACTICE, record.effectiveKind())
        assertTrue(record.isReadableByThisBuild())

        val markerTypes = record.messages.filterIsInstance<learnharness.contracts.LhMarkerMessage>().mapNotNull { it.markerType }
        assertEquals(
            listOf(MarkerType.GRAPH_CONTEXT, MarkerType.PRACTICE_THINKING, MarkerType.PRACTICE_THINKING, MarkerType.PRACTICE_NEXT, MarkerType.PROBLEM_DISMISSED),
            markerTypes,
        )
        assertEquals(5, record.turns.size)
        assertEquals(ModelRef("openrouter", "deepseek/deepseek-v4.1-flash"), record.settings?.model)
        assertNull(record.tree)
    }

    @Test
    fun everyGoldenChatProjectsWithoutLosingMessages() {
        val files = GoldenFixtures.chatFiles()
        assertEquals(2, files.size)
        for (file in files) {
            val stored = ContractJson.chatRecordFromJson(GoldenFixtures.chat(file.nameWithoutExtension))
            val record = ContractJson.chatRecord(stored)
            assertEquals(file.nameWithoutExtension, record.id)
            assertEquals(stored.messages.size, record.messages.size)
            assertFalse(record.messages.isEmpty())
        }
    }
}
