package dev.learnharness.android.mapping

import com.learnharness.android.ui.mapping.newUserMessage
import com.learnharness.android.ui.mapping.toLhUserMessage
import com.learnharness.android.ui.mapping.toTranscriptRow
import com.learnharness.android.ui.model.AssistantBlock
import com.learnharness.android.ui.model.MarkerKind
import com.learnharness.android.ui.model.TranscriptEntryKind
import com.learnharness.android.ui.model.TranscriptRow
import dev.learnharness.android.persistence.ContractJson
import dev.learnharness.android.persistence.GoldenFixtures
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import learnharness.contracts.ChatRecord
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhContentBlock
import learnharness.contracts.LhCost
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhMarkerMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhThinkingBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhUsage
import learnharness.contracts.LhUserBlocks
import learnharness.contracts.LhUserMessage
import learnharness.contracts.LhUserText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The record -> transcript-row adapter over the real golden chats plus
 * hand-built messages for every row kind and its edges (hidden markers, empty
 * assistant steps, tool errors, opaque details shapes).
 */
class TranscriptMappingTest {

    // ─── helpers ────────────────────────────────────────────────────────────

    private fun goldenRecord(name: String): ChatRecord =
        ContractJson.chatRecord(ContractJson.chatRecordFromJson(GoldenFixtures.chat(name)))

    private fun usage(): LhUsage = LhUsage(
        input = 1,
        output = 1,
        cacheRead = 0,
        cacheWrite = 0,
        totalTokens = 2,
        cost = LhCost(input = 0.0, output = 0.0, cacheRead = 0.0, cacheWrite = 0.0, total = 0.0),
    )

    private fun assistant(id: String, vararg content: LhContentBlock): LhAssistantMessage =
        LhAssistantMessage(
            id = id,
            content = content.toList(),
            api = "test",
            provider = "test",
            model = "test",
            usage = usage(),
            stopReason = "stop",
            timestamp = 0L,
        )

    private fun toolResult(
        id: String,
        toolName: String,
        details: Any? = null,
        content: List<LhContentBlock> = emptyList(),
        isError: Boolean = false,
    ): LhToolResultMessage = LhToolResultMessage(
        id = id,
        toolCallId = "call_$id",
        toolName = toolName,
        content = content,
        details = details,
        isError = isError,
        timestamp = 0L,
    )

    private fun marker(
        id: String,
        customType: String,
        content: String = "",
        display: Boolean = true,
        details: Any? = null,
    ): LhMarkerMessage = LhMarkerMessage(
        id = id,
        customType = customType,
        content = content,
        display = display,
        details = details,
        timestamp = 0L,
    )

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    // ─── golden records ─────────────────────────────────────────────────────

    @Test
    fun goldenTeachMasterMapsToDrawableRows() {
        val record = goldenRecord("chat_mv27rrra_feff23b6")
        val rows = record.messages.map { it.toTranscriptRow() }

        // Every message but one tool-call-only assistant step draws a row.
        assertEquals(95, rows.size)
        assertEquals(1, rows.count { it == null })
        val drawn = rows.filterNotNull()
        assertEquals(94, drawn.size)
        assertEquals(record.messages.size, rows.size)
        assertEquals(drawn.size, drawn.map { it.id }.toSet().size)

        val counts = drawn.groupingBy { it::class }.eachCount()
        assertEquals(16, counts[TranscriptRow.User::class])
        assertEquals(39, counts[TranscriptRow.Assistant::class])
        assertEquals(29, counts[TranscriptRow.ToolResult::class])
        assertEquals(10, counts[TranscriptRow.Marker::class])

        // Reading order is preserved: rows are the messages, minus the dropped one.
        val droppedId = record.messages.first { it.toTranscriptRow() == null }.id
        assertEquals(record.messages.map { it.id }.filter { it != droppedId }, drawn.map { it.id })
    }

    @Test
    fun goldenTeachMasterKeepsToolTracesAndMarkers() {
        val rows = goldenRecord("chat_mv27rrra_feff23b6").messages.mapNotNull { it.toTranscriptRow() }

        val read = rows.filterIsInstance<TranscriptRow.ToolResult>().first { it.toolName == "read" }
        assertEquals("test", read.output)
        assertNull(read.error)
        assertNull(read.input)
        assertEquals("", read.headline)
        assertEquals(TranscriptEntryKind.BLOCK, read.entryKind)

        val failed = rows.filterIsInstance<TranscriptRow.ToolResult>().first { it.error != null }
        assertEquals("quiz", failed.toolName)
        assertTrue(failed.error!!.contains("Invalid tool input"))
        assertNull(failed.output)

        val compaction = rows.filterIsInstance<TranscriptRow.Marker>().first { it.kind == MarkerKind.COMPACTION_CUT }
        assertEquals("History compacted", compaction.label)
        assertEquals("51k tok", compaction.meta) // tokensBefore = 50541
        assertEquals(TranscriptEntryKind.CUT, compaction.entryKind)

        val planning = rows.filterIsInstance<TranscriptRow.Marker>().first { it.kind == MarkerKind.PHASE_PLAN }
        assertEquals("Planning", planning.label)

        // Reasoning is presented above prose in every assistant row.
        for (row in rows.filterIsInstance<TranscriptRow.Assistant>()) {
            val kinds = row.blocks.map { it::class }
            assertEquals(kinds.sortedBy { if (it == AssistantBlock.Thinking::class) 0 else 1 }, kinds)
        }
        assertTrue(rows.filterIsInstance<TranscriptRow.Assistant>().any { row ->
            row.blocks.any { it is AssistantBlock.Thinking } && row.blocks.any { it is AssistantBlock.Text }
        })
    }

    @Test
    fun goldenPracticeRecordMapsItsMarkerCycle() {
        val record = goldenRecord("chat_mv293wv5_10656952")
        val rows = record.messages.mapNotNull { it.toTranscriptRow() }

        assertEquals(18, record.messages.size)
        assertEquals(17, rows.size)
        val counts = rows.groupingBy { it::class }.eachCount()
        assertEquals(2, counts[TranscriptRow.User::class])
        assertEquals(6, counts[TranscriptRow.Assistant::class])
        assertEquals(4, counts[TranscriptRow.ToolResult::class])
        assertEquals(5, counts[TranscriptRow.Marker::class])

        val markers = rows.filterIsInstance<TranscriptRow.Marker>()
        val graph = markers.first { it.kind == MarkerKind.GRAPH_CONTEXT }
        assertEquals("23 propositions · 17 chains", graph.meta)
        assertEquals("Next problem", markers.first { it.kind == MarkerKind.PRACTICE_NEXT }.label)
        // practice-thinking x2 and problem-dismissed: richer cards owned by later slices.
        assertEquals(3, markers.count { it.kind == MarkerKind.OTHER })
    }

    // ─── user rows ─────────────────────────────────────────────────────────

    @Test
    fun userTextMapsToTheLearnerRow() {
        val row = LhUserMessage(id = "u1", content = LhUserText("hello"), timestamp = 1L)
            .toTranscriptRow() as TranscriptRow.User

        assertEquals("u1", row.id)
        assertEquals("hello", row.text)
        assertEquals(0, row.imageCount)
        assertEquals(TranscriptEntryKind.LEARNER, row.entryKind)
    }

    @Test
    fun userBlocksJoinTextAndCountImages() {
        val row = LhUserMessage(
            id = "u2",
            content = LhUserBlocks(
                listOf(
                    LhTextBlock("first"),
                    LhImageBlock(data = "aGk=", mimeType = "image/png"),
                    LhTextBlock("second"),
                    LhImageBlock(data = "aGk=", mimeType = "image/jpeg"),
                ),
            ),
            timestamp = 1L,
        ).toTranscriptRow() as TranscriptRow.User

        assertEquals("first\nsecond", row.text)
        assertEquals(2, row.imageCount)
    }

    // ─── assistant rows ───────────────────────────────────────────────────

    @Test
    fun assistantPresentsReasoningAboveProse() {
        val row = assistant(
            "a1",
            LhTextBlock("the answer"),
            LhThinkingBlock("the reasoning"),
        ).toTranscriptRow() as TranscriptRow.Assistant

        assertEquals(
            listOf(AssistantBlock.Thinking("the reasoning"), AssistantBlock.Text("the answer")),
            row.blocks,
        )
        assertEquals(TranscriptEntryKind.PROSE, row.entryKind)
        assertEquals(false, row.streaming)
    }

    @Test
    fun assistantWithOnlyThinkingIsAWorkRow() {
        val row = assistant("a2", LhThinkingBlock("hmm")).toTranscriptRow() as TranscriptRow.Assistant

        assertEquals(listOf(AssistantBlock.Thinking("hmm")), row.blocks)
        assertEquals(TranscriptEntryKind.WORK, row.entryKind)
    }

    @Test
    fun assistantWithNothingDrawableIsDropped() {
        assertNull(assistant("a3", LhThinkingBlock("  "), LhTextBlock("")).toTranscriptRow())
        assertNull(assistant("a4", LhToolCallBlock(id = "call_1", name = "read")).toTranscriptRow())
        assertNull(assistant("a5").toTranscriptRow())
    }

    // ─── tool-result rows ─────────────────────────────────────────────────

    @Test
    fun structuredDetailsFillHeadlineInputAndOutput() {
        val details = json("""{"questionText": "What is X?", "answers": []}""")
        val row = toolResult(
            id = "t1",
            toolName = "quiz",
            details = details,
            content = listOf(LhTextBlock("""{"kind":"quiz"}""")),
        ).toTranscriptRow() as TranscriptRow.ToolResult

        assertEquals("quiz", row.toolName)
        assertEquals("What is X?", row.headline)
        assertEquals(
            """
            {
                "questionText": "What is X?",
                "answers": []
            }
            """.trimIndent(),
            row.input,
        )
        assertEquals("""{"kind":"quiz"}""", row.output)
        assertNull(row.error)
        assertEquals(false, row.running)
        assertEquals(TranscriptEntryKind.BLOCK, row.entryKind)
    }

    @Test
    fun stringDetailsBecomeOutputNotInput() {
        val row = toolResult(
            id = "t2",
            toolName = "read",
            details = "test",
            content = listOf(LhTextBlock("test")),
        ).toTranscriptRow() as TranscriptRow.ToolResult

        assertEquals("", row.headline)
        assertNull(row.input)
        assertEquals("test", row.output)
        assertNull(row.error)
    }

    @Test
    fun cleanResultWithoutDetailsFallsBackToContent() {
        val row = toolResult(id = "t3", toolName = "ls", content = listOf(LhTextBlock("a.txt")))
            .toTranscriptRow() as TranscriptRow.ToolResult

        assertEquals("a.txt", row.output)
        assertNull(row.input)
    }

    @Test
    fun errorResultUsesContentText() {
        val row = toolResult(
            id = "t4",
            toolName = "quiz",
            details = json("""{"tool":"quiz","problems":["bad node"]}"""),
            content = listOf(LhTextBlock("Invalid tool input for tool \"quiz\"")),
            isError = true,
        ).toTranscriptRow() as TranscriptRow.ToolResult

        assertEquals("Invalid tool input for tool \"quiz\"", row.error)
        assertNull(row.output)
        assertTrue(row.input!!.contains("\"problems\""))
    }

    @Test
    fun errorResultFallsBackToDetailsThenTheDesktopSentence() {
        val fromDetails = toolResult(id = "t5", toolName = "x", details = "boom", isError = true)
            .toTranscriptRow() as TranscriptRow.ToolResult
        assertEquals("boom", fromDetails.error)

        val fallback = toolResult(id = "t6", toolName = "x", isError = true)
            .toTranscriptRow() as TranscriptRow.ToolResult
        assertEquals("The tool call failed.", fallback.error)
    }

    // ─── marker rows ─────────────────────────────────────────────────────

    @Test
    fun hiddenMarkersDrawNothing() {
        assertNull(marker("m1", "side-question", display = false).toTranscriptRow())
    }

    @Test
    fun knownMarkerTypesMapToTheirKinds() {
        val expected = mapOf(
            "probe-handoff" to MarkerKind.PHASE_PLAN,
            "compaction" to MarkerKind.COMPACTION_CUT,
            "practice-next" to MarkerKind.PRACTICE_NEXT,
            "graph-context" to MarkerKind.GRAPH_CONTEXT,
            "subagent-steer" to MarkerKind.STEER,
            "subagent-abort" to MarkerKind.ABORT,
        )
        for ((customType, kind) in expected) {
            val row = marker("m_$customType", customType).toTranscriptRow() as TranscriptRow.Marker
            assertEquals(customType, kind, row.kind)
        }
    }

    @Test
    fun unknownMarkerFallsBackToContentThenType() {
        val withContent = marker("m2", "mystery-card", content = "First line\nsecond line")
            .toTranscriptRow() as TranscriptRow.Marker
        assertEquals(MarkerKind.OTHER, withContent.kind)
        assertEquals("First line", withContent.label)

        val empty = marker("m3", "plan-block").toTranscriptRow() as TranscriptRow.Marker
        assertEquals("Plan block", empty.label)
    }

    @Test
    fun compactionMarkerCarriesTheTokenSuffix() {
        val row = marker(
            "m4",
            "compaction",
            details = json("""{"tokensBefore": 50541, "firstKeptMessageId": "msg_1"}"""),
        ).toTranscriptRow() as TranscriptRow.Marker

        assertEquals(MarkerKind.COMPACTION_CUT, row.kind)
        assertEquals("51k tok", row.meta)
    }

    // ─── reverse mapping ─────────────────────────────────────────────────

    @Test
    fun newUserMessagePersistsPlainText() {
        val message = newUserMessage(id = "u9", text = "hi", timestamp = 42L)

        assertEquals(LhUserMessage(id = "u9", content = LhUserText("hi"), timestamp = 42L), message)
    }

    @Test
    fun learnerRowRoundTripsThroughTheRecord() {
        val row = TranscriptRow.User(id = "u10", text = "round trip")

        assertEquals(row, row.toLhUserMessage(timestamp = 7L).toTranscriptRow())
    }
}
