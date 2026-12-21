package learnharness.providers.openai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * OkHttp transport for streaming chat completions.
 *
 * The key lives only in the local [Request] built inside [open]; this class
 * stores no credential and writes nothing to disk. Callers own the
 * [OkHttpClient] so timeouts, interceptors and a test client can be injected.
 */
class OkHttpTransport(
    private val config: OpenAiConfig = OpenAiConfig(),
    private val client: OkHttpClient = OkHttpClient(),
) : ChatTransport {

    override fun open(request: ChatCompletionRequest, apiKey: String): ChatStreamHandle {
        val call = client.newCall(buildRequest(request, apiKey))
        val response = call.execute()
        if (!response.isSuccessful) {
            val body = try {
                redactSecret(response.boundedErrorBody(), apiKey)
            } finally {
                response.close()
            }
            throw ProviderHttpException(response.code, body)
        }
        val source = response.body?.source() ?: run {
            response.close()
            throw ProviderHttpException(response.code, "empty response body")
        }
        return object : ChatStreamHandle {
            override val lines: Sequence<String> = sequence {
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    yield(line)
                }
            }.constrainOnce()

            override fun close() {
                response.close()
            }
        }
    }

    /** Builds the wire request; exposed so tests can assert headers without a socket. */
    fun buildRequest(request: ChatCompletionRequest, apiKey: String): Request {
        require(apiKey.isNotBlank()) { "apiKey must not be blank" }
        val body = request.toJsonText().toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder()
            .url(config.chatCompletionsUrl)
            .header("Authorization", "Bearer $apiKey")
        request.sessionId?.takeIf { it.isNotBlank() }?.let { sessionId ->
            builder.header("x-opencode-session", sessionId)
        }
        return builder
            .header("Accept", "text/event-stream")
            .header("Content-Type", "application/json")
            .post(body)
            .build()
    }

    companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * Reads at most [limit] characters of a response body. The caller owns and
 * closes the [Response]; this never buffers more than the bound.
 */
internal fun Response.boundedErrorBody(limit: Int = 64 * 1024): String {
    val source = body?.source() ?: return ""
    val out = StringBuilder()
    while (out.length < limit) {
        val line = source.readUtf8Line() ?: break
        out.append(line).append('\n')
    }
    return out.toString().take(limit)
}

/**
 * Removes a credential from provider-controlled text before it reaches an
 * exception message that a caller might log.
 */
internal fun redactSecret(text: String, secret: String): String =
    if (secret.isEmpty()) text else text.replace(secret, "[redacted]")
