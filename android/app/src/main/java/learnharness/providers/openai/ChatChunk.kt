package learnharness.providers.openai

import learnharness.providers.json.JsonValue
import learnharness.providers.json.asArray
import learnharness.providers.json.asLong
import learnharness.providers.json.asString
import learnharness.providers.json.get

/**
 * The subset of an OpenAI-compatible `chat.completion.chunk` this layer reads.
 * Unknown fields are ignored on purpose: providers add their own.
 */
internal data class ChatChunk(
    val id: String?,
    val model: String?,
    val choices: List<Choice>,
    val error: String?,
) {
    data class Choice(
        val index: Int,
        val delta: Delta,
        val finishReason: String?,
    )

    data class Delta(
        val role: String?,
        val content: String?,
        val toolCalls: List<ToolCall>,
    )

    data class ToolCall(
        val index: Int,
        val id: String?,
        val type: String?,
        val name: String?,
        val arguments: String?,
    )

    companion object {
        fun parse(root: JsonValue): ChatChunk {
            val errorValue = root["error"]
            val error = when {
                errorValue == null -> null
                else -> errorValue["message"].asString()
                    ?: errorValue.asString()
                    ?: "provider error"
            }
            val choices = root["choices"].asArray().orEmpty().map { choice ->
                val delta = choice["delta"]
                Choice(
                    index = choice["index"].asLong()?.toInt() ?: 0,
                    delta = Delta(
                        role = delta["role"].asString(),
                        content = delta["content"].asString(),
                        toolCalls = delta["tool_calls"].asArray().orEmpty().map { call ->
                            ToolCall(
                                index = call["index"].asLong()?.toInt() ?: 0,
                                id = call["id"].asString(),
                                type = call["type"].asString(),
                                name = call["function"]?.get("name").asString(),
                                arguments = call["function"]?.get("arguments").asString(),
                            )
                        },
                    ),
                    finishReason = choice["finish_reason"].asString(),
                )
            }
            return ChatChunk(
                id = root["id"].asString(),
                model = root["model"].asString(),
                choices = choices,
                error = error,
            )
        }
    }
}
