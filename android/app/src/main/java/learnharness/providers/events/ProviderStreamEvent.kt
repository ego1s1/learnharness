package learnharness.providers.events

/** Why a chat-completions stream ended. Unknown provider values map to [OTHER]. */
enum class FinishReason(val wire: String) {
    STOP("stop"),
    TOOL_CALLS("tool_calls"),
    LENGTH("length"),
    CONTENT_FILTER("content_filter"),
    OTHER("other");

    companion object {
        fun fromWire(value: String?): FinishReason =
            entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

/**
 * Provider-level stream events: the decoded meaning of the OpenAI-compatible
 * SSE stream, before any app vocabulary is applied. Content is preserved
 * exactly; consumers assemble it.
 */
sealed interface ProviderStreamEvent {
    /** First chunk of the reply. Emitted once per stream. */
    data class Started(val model: String?, val responseId: String?) : ProviderStreamEvent

    /** A non-empty assistant text fragment. */
    data class TextDelta(val text: String) : ProviderStreamEvent

    /** A tool call appeared (id and/or name). Arguments arrive separately. */
    data class ToolCallStarted(val index: Int, val callId: String?, val name: String?) : ProviderStreamEvent

    /** A non-empty fragment of a tool call's JSON arguments. */
    data class ToolCallArgumentsDelta(val index: Int, val callId: String?, val fragment: String) : ProviderStreamEvent

    /** The provider reported a finish reason. */
    data class Finished(val reason: FinishReason) : ProviderStreamEvent

    /** The `[DONE]` sentinel. Always the last event of a clean stream. */
    data object Done : ProviderStreamEvent

    /** The stream is corrupt or the provider reported an error. Terminal. */
    data class Failed(val message: String, val cause: Throwable? = null) : ProviderStreamEvent
}
