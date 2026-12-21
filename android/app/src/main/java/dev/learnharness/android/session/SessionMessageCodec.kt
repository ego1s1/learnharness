package dev.learnharness.android.session

import dev.learnharness.android.persistence.ContractJson
import dev.learnharness.core.ports.RawJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhContentBlock
import learnharness.contracts.LhCost
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhMarkerMessage
import learnharness.contracts.LhMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhThinkingBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhUsage
import learnharness.contracts.LhUserBlocks
import learnharness.contracts.LhUserContent
import learnharness.contracts.LhUserMessage
import learnharness.contracts.LhUserText
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.ToolCall

/**
 * JSON codec for the messages the session layer writes, plus the request
 * projection of a stored history.
 *
 * The record keeps exact JSON text, so only NEW messages are ever encoded: a
 * stored message travels as its original [RawJson] and is never re-serialized.
 * Encoded messages follow the native pi message union the record already
 * stores and read back through `ContractJson.message`.
 */
object SessionMessageCodec {
    /** The api/provider tags stamped on assistant messages from this client. */
    const val API = "openai-completions"
    const val PROVIDER = "openai"

    private val ZERO_USAGE = LhUsage(
        input = 0,
        output = 0,
        cacheRead = 0,
        cacheWrite = 0,
        totalTokens = 0,
        cost = LhCost(input = 0.0, output = 0.0, cacheRead = 0.0, cacheWrite = 0.0, total = 0.0),
    )

    fun user(id: String, text: String, timestamp: Long): LhUserMessage =
        LhUserMessage(id = id, content = LhUserText(text), timestamp = timestamp)

    fun assistant(
        id: String,
        text: String,
        toolCalls: List<LhToolCallBlock>,
        model: String,
        stopReason: String,
        timestamp: Long,
        errorMessage: String? = null,
    ): LhAssistantMessage = LhAssistantMessage(
        id = id,
        content = buildList {
            if (text.isNotEmpty()) add(LhTextBlock(text))
            addAll(toolCalls)
        },
        api = API,
        provider = PROVIDER,
        model = model,
        usage = ZERO_USAGE,
        stopReason = stopReason,
        timestamp = timestamp,
        errorMessage = errorMessage,
    )

    /** Exact JSON text for one new message. */
    fun encode(message: LhMessage): RawJson = RawJson(
        when (message) {
            is LhUserMessage -> userJson(message)
            is LhAssistantMessage -> assistantJson(message)
            is LhToolResultMessage -> toolResultJson(message)
            is LhMarkerMessage -> markerJson(message)
        }.toString(),
    )

    /** A stored message, or null for text this build cannot read. */
    fun decode(raw: RawJson): LhMessage? = runCatching {
        ContractJson.message(Json.parseToJsonElement(raw.text))
    }.getOrNull()

    fun decodeAll(raw: List<RawJson>): List<LhMessage> = raw.mapNotNull(::decode)

    /**
     * The stored history as provider request messages, in record order.
     * Markers are UI-only and never model input. An assistant message replays
     * its text plus every tool call block, and each tool result follows it as
     * a `tool` message carrying the originating call id, so a recorded tool
     * exchange goes back to the model exactly as it happened.
     */
    fun requestMessages(raw: List<RawJson>): List<ChatMessage> =
        decodeAll(raw).mapNotNull { message ->
            when (message) {
                is LhUserMessage -> ChatMessage(
                    role = ChatRole.USER,
                    content = SessionTranscript.userText(message.content),
                    imageDataUrls = (message.content as? LhUserBlocks)
                        ?.blocks
                        ?.filterIsInstance<LhImageBlock>()
                        ?.filter { it.data.isNotBlank() }
                        ?.map { "data:${it.mimeType};base64,${it.data}" }
                        ?: emptyList(),
                )
                is LhAssistantMessage -> ChatMessage(
                    role = ChatRole.ASSISTANT,
                    content = SessionTranscript.textOf(message.content).ifEmpty { null },
                    toolCalls = message.content.filterIsInstance<LhToolCallBlock>().map(::toolCall),
                )
                is LhToolResultMessage -> ChatMessage(
                    role = ChatRole.TOOL,
                    content = SessionTranscript.textOf(message.content),
                    toolCallId = message.toolCallId,
                    name = message.toolName,
                )
                is LhMarkerMessage -> null
            }
        }

    /** A recorded call as its wire replay: arguments stay JSON text. */
    private fun toolCall(block: LhToolCallBlock): ToolCall = ToolCall(
        id = block.id,
        name = block.name,
        arguments = when (val arguments = block.arguments) {
            null -> "{}"
            is String -> arguments
            is JsonElement -> arguments.toString()
            else -> JsonPrimitive(arguments.toString()).toString()
        },
    )

    // ─── encoding ───────────────────────────────────────────────────────

    private fun userJson(message: LhUserMessage): JsonObject = buildJsonObject {
        put("role", "user")
        put("id", message.id)
        put("content", userContentJson(message.content))
        put("timestamp", message.timestamp)
    }

    private fun assistantJson(message: LhAssistantMessage): JsonObject = buildJsonObject {
        put("role", "assistant")
        put("id", message.id)
        put("content", JsonArray(message.content.map(::blockJson)))
        put("api", message.api)
        put("provider", message.provider)
        put("model", message.model)
        put("usage", usageJson(message.usage))
        put("stopReason", message.stopReason)
        put("timestamp", message.timestamp)
        message.responseId?.let { put("responseId", it) }
        message.rawStopReason?.let { put("rawStopReason", it) }
        message.thinkingLevel?.let { put("thinkingLevel", it.wire) }
        message.errorMessage?.let { put("errorMessage", it) }
        message.cliContextWindow?.let { put("cliContextWindow", it) }
        message.cliContextUsed?.let { put("cliContextUsed", it) }
    }

    private fun toolResultJson(message: LhToolResultMessage): JsonObject = buildJsonObject {
        put("role", "toolResult")
        put("id", message.id)
        put("toolCallId", message.toolCallId)
        put("toolName", message.toolName)
        put("content", JsonArray(message.content.map(::blockJson)))
        message.details?.let { put("details", elementOf(it)) }
        put("isError", message.isError)
        put("timestamp", message.timestamp)
        message.lhQuestionOccurrence?.let { put("lhQuestionOccurrence", elementOf(it)) }
    }

    private fun markerJson(message: LhMarkerMessage): JsonObject = buildJsonObject {
        put("role", "custom")
        put("id", message.id)
        put("customType", message.customType)
        put("content", message.content)
        put("display", message.display)
        message.details?.let { put("details", elementOf(it)) }
        put("timestamp", message.timestamp)
    }

    private fun userContentJson(content: LhUserContent): JsonElement = when (content) {
        is LhUserText -> JsonPrimitive(content.text)
        is LhUserBlocks -> JsonArray(content.blocks.map(::blockJson))
    }

    private fun blockJson(block: LhContentBlock): JsonObject = when (block) {
        is LhTextBlock -> buildJsonObject {
            put("type", "text")
            put("text", block.text)
        }
        is LhThinkingBlock -> buildJsonObject {
            put("type", "thinking")
            put("thinking", block.thinking)
            block.thinkingSignature?.let { put("thinkingSignature", it) }
        }
        is LhToolCallBlock -> buildJsonObject {
            put("type", "toolCall")
            put("id", block.id)
            put("name", block.name)
            block.arguments?.let { put("arguments", elementOf(it)) }
            block.argumentsError?.let { put("argumentsError", it) }
        }
        is LhImageBlock -> buildJsonObject {
            put("type", "image")
            put("data", block.data)
            put("mimeType", block.mimeType)
        }
    }

    private fun usageJson(usage: LhUsage): JsonObject = buildJsonObject {
        put("input", usage.input)
        put("output", usage.output)
        put("cacheRead", usage.cacheRead)
        put("cacheWrite", usage.cacheWrite)
        put("totalTokens", usage.totalTokens)
        put(
            "cost",
            buildJsonObject {
                put("input", usage.cost.input)
                put("output", usage.cost.output)
                put("cacheRead", usage.cost.cacheRead)
                put("cacheWrite", usage.cost.cacheWrite)
                put("total", usage.cost.total)
            },
        )
        usage.reasoning?.let { put("reasoning", it) }
    }

    /** Opaque payloads stay as they are when JSON, else become a primitive. */
    private fun elementOf(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> runCatching { Json.parseToJsonElement(value) }.getOrElse { JsonPrimitive(value) }
        else -> JsonPrimitive(value.toString())
    }
}
