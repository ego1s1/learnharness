package learnharness.providers.openai

import learnharness.providers.events.FinishReason
import learnharness.providers.events.ProviderStreamEvent
import learnharness.providers.json.JsonParseException
import learnharness.providers.json.parseJson

/**
 * Turns dispatched SSE events into [ProviderStreamEvent]s.
 *
 * Failure policy: a `data:` payload that is neither valid JSON nor the
 * `[DONE]` sentinel is treated as a corrupt stream. The decoder emits one
 * terminal [ProviderStreamEvent.Failed] and ignores everything after it,
 * because silently skipping a broken chunk could drop assistant text or a
 * tool call without anyone noticing. Provider error objects take the same
 * terminal path.
 *
 * Empty content strings and empty argument fragments are dropped: they carry
 * no information. Whitespace-only fragments are kept.
 */
class OpenAiStreamDecoder {
    private var started = false
    private var finished = false
    private var terminated = false

    fun decode(sse: SseEvent): List<ProviderStreamEvent> {
        if (terminated) return emptyList()
        val payload = sse.data.trim()
        if (payload == DONE_SENTINEL) {
            terminated = true
            return listOf(ProviderStreamEvent.Done)
        }
        val root = try {
            parseJson(payload)
        } catch (e: JsonParseException) {
            terminated = true
            return listOf(ProviderStreamEvent.Failed("malformed SSE data: ${e.message}", e))
        }
        val chunk = try {
            ChatChunk.parse(root)
        } catch (e: Exception) {
            terminated = true
            return listOf(ProviderStreamEvent.Failed("undecodable chat chunk: ${e.message}", e))
        }
        if (chunk.error != null) {
            terminated = true
            return listOf(ProviderStreamEvent.Failed(chunk.error))
        }

        val out = mutableListOf<ProviderStreamEvent>()
        if (!started && chunk.choices.isNotEmpty()) {
            started = true
            out += ProviderStreamEvent.Started(chunk.model, chunk.id)
        }
        for (choice in chunk.choices) {
            val content = choice.delta.content
            if (!content.isNullOrEmpty()) out += ProviderStreamEvent.TextDelta(content)
            for (call in choice.delta.toolCalls) {
                if (call.id != null || call.name != null) {
                    out += ProviderStreamEvent.ToolCallStarted(call.index, call.id, call.name)
                }
                val fragment = call.arguments
                if (!fragment.isNullOrEmpty()) {
                    out += ProviderStreamEvent.ToolCallArgumentsDelta(call.index, call.id, fragment)
                }
            }
            val reason = choice.finishReason
            if (reason != null && !finished) {
                finished = true
                out += ProviderStreamEvent.Finished(FinishReason.fromWire(reason))
            }
        }
        return out
    }

    companion object {
        const val DONE_SENTINEL = "[DONE]"
    }
}
