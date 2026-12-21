package learnharness.providers.openai

import learnharness.providers.json.JsonValue
import learnharness.providers.json.jsonArray
import learnharness.providers.json.jsonObject
import learnharness.providers.json.toJson

/**
 * One function call an assistant message made, replayed so a follow-up
 * request can pair it with its tool result. [arguments] is the JSON text the
 * model produced, kept verbatim.
 */
data class ToolCall(
    val id: String,
    val name: String,
    val arguments: String,
)

/** One message in the request history. */
data class ChatMessage(
    val role: ChatRole,
    val content: String? = null,
    val toolCallId: String? = null,
    val name: String? = null,
    /** Calls carried by an assistant message; empty for every other role. */
    val toolCalls: List<ToolCall> = emptyList(),
    /** Vision parts as data URLs; serialized as content array parts. */
    val imageDataUrls: List<String> = emptyList(),
)

enum class ChatRole(val wire: String) {
    SYSTEM("system"),
    USER("user"),
    ASSISTANT("assistant"),
    TOOL("tool"),
}

/** A function tool offered to the model. [parameters] is a JSON schema. */
data class ToolDefinition(
    val name: String,
    val description: String? = null,
    val parameters: JsonValue? = null,
)

/**
 * One streaming chat-completions request. It carries no credential: the API
 * key is a per-call parameter on `OpenAiChatClient.stream`, so a request
 * object can be logged, cached or stored without leaking a secret.
 */
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val stream: Boolean = true,
    val temperature: Double? = null,
    val tools: List<ToolDefinition> = emptyList(),
    /** Routing hint for providers that need one (OpenCode Go requires the
     *  x-opencode-session header). Sent as a header, never in the JSON body. */
    val sessionId: String? = null,
)

fun ChatCompletionRequest.toJson(): JsonValue.Obj = jsonObject(
    "model" to JsonValue.of(model),
    "stream" to JsonValue.of(stream),
    "temperature" to temperature?.let { JsonValue.of(it) },
    "messages" to jsonArray(
        messages.map { message ->
            jsonObject(
                "role" to JsonValue.of(message.role.wire),
                "content" to if (message.imageDataUrls.isEmpty()) {
                    message.content?.let { JsonValue.of(it) }
                } else {
                    jsonArray(buildList {
                        message.content?.let { text ->
                            add(jsonObject("type" to JsonValue.of("text"), "text" to JsonValue.of(text)))
                        }
                        message.imageDataUrls.forEach { url ->
                            add(
                                jsonObject(
                                    "type" to JsonValue.of("image_url"),
                                    "image_url" to jsonObject("url" to JsonValue.of(url)),
                                ),
                            )
                        }
                    })
                },
                "tool_call_id" to message.toolCallId?.let { JsonValue.of(it) },
                "name" to message.name?.let { JsonValue.of(it) },
                "tool_calls" to message.toolCalls.takeIf { it.isNotEmpty() }?.let { calls ->
                    jsonArray(
                        calls.map { call ->
                            jsonObject(
                                "id" to JsonValue.of(call.id),
                                "type" to JsonValue.of("function"),
                                "function" to jsonObject(
                                    "name" to JsonValue.of(call.name),
                                    "arguments" to JsonValue.of(call.arguments),
                                ),
                            )
                        },
                    )
                },
            )
        },
    ),
    "tools" to tools.takeIf { it.isNotEmpty() }?.let { defs ->
        jsonArray(
            defs.map { tool ->
                jsonObject(
                    "type" to JsonValue.of("function"),
                    "function" to jsonObject(
                        "name" to JsonValue.of(tool.name),
                        "description" to tool.description?.let { JsonValue.of(it) },
                        "parameters" to (tool.parameters ?: jsonObject("type" to JsonValue.of("object"))),
                    ),
                )
            },
        )
    },
)

/** Serialized request body, exactly the bytes the transport sends. */
fun ChatCompletionRequest.toJsonText(): String = toJson().toJson()
