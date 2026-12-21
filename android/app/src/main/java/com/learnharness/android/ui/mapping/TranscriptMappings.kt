package com.learnharness.android.ui.mapping

import com.learnharness.android.ui.model.AssistantBlock
import com.learnharness.android.ui.model.MarkerKind
import com.learnharness.android.ui.model.TranscriptRow
import dev.learnharness.android.session.toSnapshotOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhMarkerMessage
import learnharness.contracts.LhMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhThinkingBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhUserBlocks
import learnharness.contracts.LhUserMessage
import learnharness.contracts.LhUserText
import kotlin.math.roundToLong

/**
 * Record -> transcript-row adapters (`TranscriptUiModels.kt`) over the PR-2
 * `LhMessage` union, following the desktop projection rules in
 * `src/core/view.ts` and the row renderers in `components/chat.tsx`
 * (`components/artifacts/tool-call-card.tsx`, `components/compaction-divider.tsx`,
 * `components/phase-divider.tsx`).
 *
 * A record is settled history: there is no live layer here, so assistant rows
 * are never streaming and tool rows are never running. One message maps to at
 * most one row; [toTranscriptRow] returns null when the message draws nothing.
 */

/** One drawable row for this record message, or null when the message has no
 *  phone presentation (a hidden marker, an empty assistant step, a tool call
 *  with no prose or reasoning of its own). */
fun LhMessage.toTranscriptRow(): TranscriptRow? = when (this) {
    is LhUserMessage -> toTranscriptRow()
    is LhAssistantMessage -> toTranscriptRow()
    is LhToolResultMessage -> toTranscriptRow()
    is LhMarkerMessage -> toTranscriptRow()
}

// ─── user ────────────────────────────────────────────────────────────────────

private fun LhUserMessage.toTranscriptRow(): TranscriptRow.User {
    val blocks = (content as? LhUserBlocks)?.blocks.orEmpty()
    val text = when (val body = content) {
        is LhUserText -> body.text
        is LhUserBlocks -> body.blocks.filterIsInstance<LhTextBlock>().joinToString("\n") { it.text }
    }
    val imageBlocks = blocks.filterIsInstance<LhImageBlock>()
    val images = imageBlocks.mapNotNull { it.toSnapshotOrNull() }
    return TranscriptRow.User(
        id = id,
        text = text,
        // Drawable snapshots when the blocks carry decodable data; otherwise
        // the count line stands for every declared image block.
        imageCount = if (images.isEmpty()) imageBlocks.size else images.size,
        images = images,
    )
}

// ─── assistant ───────────────────────────────────────────────────────────────

private fun LhAssistantMessage.toTranscriptRow(): TranscriptRow.Assistant? {
    // The view canon (src/core/view.ts): reasoning always renders ABOVE the
    // message it belongs to, because providers can emit trailing reasoning
    // after the answer text. Stable-partition the stored content: thinking
    // first (its own order kept), then prose.
    val thinking = content.filterIsInstance<LhThinkingBlock>()
        .filter { it.thinking.isNotBlank() }
        .map { AssistantBlock.Thinking(it.thinking) }
    val text = content.filterIsInstance<LhTextBlock>()
        .filter { it.text.isNotBlank() }
        .map { AssistantBlock.Text(it.text) }
    val blocks = thinking + text
    return if (blocks.isEmpty()) null else TranscriptRow.Assistant(id = id, blocks = blocks)
}

// ─── tool result ────────────────────────────────────────────────────────────

/**
 * The generic tool trace (`tool-call-card.tsx`). A toolResult record carries no
 * call arguments (they live on the assistant's toolCall block), so [TranscriptRow.ToolResult.input]
 * shows the structured [details] payload when there is one, while output/error
 * come from the result text the desktop reads too:
 *
 *  - error rows use the result content text (the desktop's `errorText`),
 *    falling back to the details text and finally "The tool call failed.";
 *  - clean rows use the result content text (the model-facing output),
 *    falling back to the details payload.
 */
private fun LhToolResultMessage.toTranscriptRow(): TranscriptRow.ToolResult {
    val detailsJson = details.toJsonElement()
    val contentText = content.filterIsInstance<LhTextBlock>()
        .joinToString("\n") { it.text }
        .ifBlank { null }
    return TranscriptRow.ToolResult(
        id = id,
        toolName = toolName,
        headline = headlineArg(toolName, detailsJson),
        input = inputText(detailsJson),
        output = if (isError) null else contentText ?: outputText(detailsJson),
        error = if (isError) contentText ?: outputText(detailsJson) ?: FAILED_TOOL_FALLBACK else null,
        running = false,
    )
}

private const val FAILED_TOOL_FALLBACK = "The tool call failed."

/** The longest one-line headline the collapsed trace shows before clipping. */
private const val HEADLINE_MAX = 80

/** The collapsed headline argument (`headlineArg` in tool-call-card.tsx): the
 *  call's subject when the details payload carries one. Question payloads
 *  have no path/pattern/session, so their first question line is the subject. */
private fun headlineArg(tool: String, element: JsonElement?): String {
    val o = element as? JsonObject ?: return ""
    val candidate = when (tool) {
        "read", "ls", "show_image" -> o.string("path")
        "list_propositions" -> o.string("session") ?: o.string("pattern")
        else -> o.string("pattern")
    } ?: o.string("questionText")
        ?: o.string("tool")
    return candidate?.let(::oneLine)?.take(HEADLINE_MAX)?.trimEnd().orEmpty()
}

/** Expandable input payload: structured details pretty-printed, as the
 *  desktop prints the call's arguments. Plain-text details are output, not
 *  input, so they stay out of the Input well. */
private fun inputText(element: JsonElement?): String? = when (element) {
    is JsonObject, is JsonArray -> pretty(element)
    else -> null
}

/** Expandable output payload (`outputText` in tool-call-card.tsx). */
private fun outputText(element: JsonElement?): String? = when (element) {
    null, is JsonNull -> null
    is JsonPrimitive -> element.contentOrNull
    is JsonObject -> {
        if ("text" in element) {
            val text = (element["text"] as? JsonPrimitive)?.contentOrNull
            val images = (element["images"] as? JsonArray)?.size ?: 0
            if (images > 0) {
                listOfNotNull(text, "[$images image${if (images > 1) "s" else ""} attached to the model]")
                    .joinToString("\n")
                    .trim()
            } else {
                text
            }
        } else {
            pretty(element)
        }
    }
    is JsonArray -> pretty(element)
}

// ─── marker ─────────────────────────────────────────────────────────────────

private fun LhMarkerMessage.toTranscriptRow(): TranscriptRow.Marker? {
    if (!display) return null
    val kind = MarkerKind.fromCustomType(customType)
    return TranscriptRow.Marker(
        id = id,
        kind = kind,
        label = kind.defaultLabel.ifBlank { fallbackLabel() },
        meta = metaText(kind),
    )
}

/** The label for markers a later slice will render as a richer card: the
 *  marker's own first content line when it has one, else its humanized type. */
private fun LhMarkerMessage.fallbackLabel(): String =
    content.lineSequence().firstOrNull { it.isNotBlank() }?.let(::oneLine)?.take(HEADLINE_MAX)?.trimEnd()
        ?: customType.replace('-', ' ').replaceFirstChar { it.uppercaseChar() }

/** The quiet suffix the marker row can carry: the compaction token count
 *  (`compaction-divider.tsx`) and the graph-context pick sizes
 *  (`graph-context-card.tsx`). */
private fun LhMarkerMessage.metaText(kind: MarkerKind): String? {
    val o = details.toJsonElement() as? JsonObject ?: return null
    return when (kind) {
        MarkerKind.COMPACTION_CUT, MarkerKind.COMPACTION_MOMENT -> {
            val tokens = o.string("tokensBefore")?.toLongOrNull() ?: 0L
            if (tokens > 0) "${(tokens / 1000.0).roundToLong()}k tok" else null
        }
        MarkerKind.GRAPH_CONTEXT -> {
            val propositions = (o["propositions"] as? JsonArray)?.size ?: 0
            val chains = (o["chains"] as? JsonArray)?.size ?: 0
            if (propositions == 0 && chains == 0) {
                null
            } else {
                listOf(
                    "$propositions proposition${if (propositions == 1) "" else "s"}",
                    if (chains > 0) "$chains chain${if (chains == 1) "" else "s"}" else null,
                ).filterNotNull().joinToString(" · ")
            }
        }
        else -> null
    }
}

// ─── reverse: a new learner message the session layer can persist ──────────

/**
 * The reverse of the learner row for a brand-new message: plain text content,
 * exactly the legacy storage shape (`newUserMessage` in native-messages.ts).
 * The caller owns the record id and clock; images travel as session-owned
 * snapshots and are not part of this plain-text path.
 */
fun newUserMessage(id: String, text: String, timestamp: Long): LhUserMessage =
    LhUserMessage(id = id, content = LhUserText(text), timestamp = timestamp)

/** Re-persist a projected learner row as the record message it came from. */
fun TranscriptRow.User.toLhUserMessage(timestamp: Long): LhUserMessage =
    newUserMessage(id = id, text = text, timestamp = timestamp)

// ─── JSON helpers ───────────────────────────────────────────────────────────

private val prettyJson = Json { prettyPrint = true }

private fun pretty(element: JsonElement): String =
    prettyJson.encodeToString(JsonElement.serializer(), element)

/** Opaque details are exact JSON from the storage adapter, but hand-built
 *  messages may pass plain values; normalize both to one tree. */
private fun Any?.toJsonElement(): JsonElement? = when (this) {
    null -> null
    is JsonNull -> null
    is JsonElement -> this
    is String -> runCatching { Json.parseToJsonElement(this) }.getOrElse { JsonPrimitive(this) }
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    else -> runCatching { Json.parseToJsonElement(toString()) }.getOrNull() ?: JsonPrimitive(toString())
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

/** Collapse all whitespace runs so a headline stays one line. */
private fun oneLine(value: String): String = value.trim().replace(Regex("\\s+"), " ")
