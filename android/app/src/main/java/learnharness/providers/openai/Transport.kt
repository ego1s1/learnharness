package learnharness.providers.openai

/** Base URLs for the OpenAI-compatible endpoints; a provider may override both. */
data class OpenAiConfig(
    val baseUrl: String = "https://api.openai.com/v1",
) {
    val chatCompletionsUrl: String get() = "${baseUrl.trimEnd('/')}/chat/completions"
    val modelsUrl: String get() = "${baseUrl.trimEnd('/')}/models"
}

/** Non-2xx response from a provider endpoint. [body] is bounded by the caller. */
class ProviderHttpException(
    val statusCode: Int,
    val body: String,
) : Exception("provider HTTP $statusCode: ${body.take(BODY_PREVIEW)}") {
    companion object {
        private const val BODY_PREVIEW = 512
    }
}

/** An open streaming response. [lines] is single-pass and valid until [close]. */
interface ChatStreamHandle : AutoCloseable {
    val lines: Sequence<String>
}

/**
 * The network seam. The API key is a parameter of every call, never a field,
 * so no transport implementation can hold one between calls.
 */
interface ChatTransport {
    fun open(request: ChatCompletionRequest, apiKey: String): ChatStreamHandle
}
