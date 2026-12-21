package dev.learnharness.android.session

import com.learnharness.android.ui.model.AssistantBlock
import com.learnharness.android.ui.model.MarkerKind
import com.learnharness.android.ui.model.SessionPhase
import com.learnharness.android.ui.model.TranscriptRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhContentBlock
import learnharness.contracts.LhMarkerMessage
import learnharness.contracts.LhMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhThinkingBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhUserBlocks
import learnharness.contracts.LhUserContent
import learnharness.contracts.LhUserMessage
import learnharness.contracts.LhUserText
import learnharness.contracts.Phase3

/**
 * Projects a stored native transcript into the phone's chat rows and the
 * teaching phase, mirroring the desktop folds the record can answer:
 * `phaseAt3Lh` (src/core/phases.ts:148) and the marker/row families of
 * `components/transcript-flow.tsx`.
 *
 * These are display projections only: nothing here mutates a record or a
 * message. Unknown block shapes are kept as text by the contract decoder, so a
 * newer provider block still reaches the screen.
 */
object SessionTranscript {

    /** Rows for a saved transcript, in record order. */
    fun rows(messages: List<LhMessage>): List<TranscriptRow> = messages.mapNotNull(::row)

    fun row(message: LhMessage): TranscriptRow? = when (message) {
        is LhUserMessage -> TranscriptRow.User(
            id = message.id,
            text = userText(message.content),
            images = (message.content as? LhUserBlocks)
                ?.blocks
                ?.filterIsInstance<LhImageBlock>()
                ?.mapNotNull { it.toSnapshotOrNull() }
                ?: emptyList(),
        )
        is LhAssistantMessage -> assistantRow(message)
        is LhToolResultMessage -> TranscriptRow.ToolResult(
            id = message.id,
            toolName = message.toolName,
            output = textOf(message.content).ifEmpty { null },
            error = if (message.isError) textOf(message.content).ifEmpty { "Tool failed" } else null,
        )
        is LhMarkerMessage -> markerRow(message)
    }

    /** The live tail of a streaming assistant message. */
    fun liveAssistantRow(message: LhAssistantMessage): TranscriptRow.Assistant =
        TranscriptRow.Assistant(
            id = message.id,
            blocks = assistantBlocks(message.content),
            streaming = true,
        )

    /** The learner text of either user content shape. */
    fun userText(content: LhUserContent): String = when (content) {
        is LhUserText -> content.text
        is LhUserBlocks -> textOf(content.blocks)
    }

    /** Concatenated text blocks; reasoning and tool payloads are not prose. */
    fun textOf(blocks: List<LhContentBlock>): String =
        blocks.filterIsInstance<LhTextBlock>().joinToString("") { it.text }

    /** The phase at the end of the transcript (the chat header's chip). */
    fun phase(messages: List<LhMessage>): SessionPhase = when (phase3(messages)) {
        Phase3.PROBE -> SessionPhase.PROBE
        Phase3.PLAN -> SessionPhase.PLAN
        Phase3.TEACH -> SessionPhase.TEACH
    }

    /**
     * The native phase fold, the subset of `phaseAt3Lh` this layer can answer:
     * probe -> plan at the first clean `probe_done` result, plan -> teach at
     * the first assistant tool call to quiz/explain carrying a non-empty
     * `nodeId`. Plugin-question annotations are not modeled yet.
     */
    fun phase3(messages: List<LhMessage>): Phase3 {
        val probeCalls = mutableSetOf<String>()
        val concluded = mutableSetOf<String>()
        for (message in messages) {
            when (message) {
                is LhAssistantMessage -> {
                    if (message.stopReason == "error" || message.stopReason == "aborted") continue
                    for (block in message.content) {
                        if (block is LhToolCallBlock && block.name == "probe_done") probeCalls += block.id
                    }
                }
                is LhToolResultMessage -> {
                    if (
                        message.toolName == "probe_done" &&
                        message.toolCallId in probeCalls &&
                        !message.isError &&
                        !explicitlyRefused(message.details)
                    ) {
                        concluded += message.id
                    }
                }
                else -> Unit
            }
        }
        var phase = Phase3.PROBE
        for (message in messages) {
            if (phase == Phase3.PROBE && message is LhToolResultMessage && message.id in concluded) {
                phase = Phase3.PLAN
            }
            if (phase == Phase3.PLAN && message is LhAssistantMessage && message.content.any(::isTeachQuestionCall)) {
                phase = Phase3.TEACH
            }
        }
        return phase
    }

    private fun isTeachQuestionCall(block: LhContentBlock): Boolean =
        block is LhToolCallBlock &&
            (block.name == "quiz" || block.name == "explain") &&
            taggedNodeId(block.arguments)

    /** `taggedNodeId` (src/core/phases.ts:32): a non-empty string `nodeId`. */
    private fun taggedNodeId(arguments: Any?): Boolean {
        val nodeId = when (arguments) {
            is JsonObject -> (arguments["nodeId"] as? JsonPrimitive)?.contentOrNull
            is Map<*, *> -> arguments["nodeId"] as? String
            is String -> runCatching {
                (Json.parseToJsonElement(arguments) as? JsonObject)
                    ?.get("nodeId")
                    ?.let { (it as? JsonPrimitive)?.contentOrNull }
            }.getOrNull()
            else -> null
        }
        return !nodeId.isNullOrEmpty()
    }

    /** `details.ok === false` is the one explicit probe refusal. */
    private fun explicitlyRefused(details: Any?): Boolean = when (details) {
        is JsonObject -> (details["ok"] as? JsonPrimitive)?.booleanOrNull == false
        is Map<*, *> -> details["ok"] == false
        else -> false
    }

    private fun assistantRow(message: LhAssistantMessage): TranscriptRow.Assistant? {
        val blocks = assistantBlocks(message.content)
        if (blocks.isEmpty()) return null
        return TranscriptRow.Assistant(id = message.id, blocks = blocks)
    }

    private fun assistantBlocks(content: List<LhContentBlock>): List<AssistantBlock> =
        content.mapNotNull { block ->
            when (block) {
                is LhTextBlock -> AssistantBlock.Text(block.text)
                is LhThinkingBlock -> AssistantBlock.Thinking(block.thinking)
                else -> null
            }
        }

    private fun markerRow(message: LhMarkerMessage): TranscriptRow.Marker? {
        if (!message.display) return null
        val kind = MarkerKind.fromCustomType(message.customType)
        return TranscriptRow.Marker(
            id = message.id,
            kind = kind,
            label = kind.defaultLabel.ifEmpty { message.content },
        )
    }
}
