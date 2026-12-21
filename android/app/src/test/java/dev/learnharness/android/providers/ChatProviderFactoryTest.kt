package dev.learnharness.android.providers

import dev.learnharness.core.ports.AuthStore
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import learnharness.contracts.ServerEvent
import learnharness.contracts.ServerEventType
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Factory wiring over the real provider stack (OkHttp transport, SSE parser,
 * stream decoder, event mapper) with only the socket replaced by an OkHttp
 * interceptor. No test opens a connection; every credential is synthetic.
 */
class ChatProviderFactoryTest {

    private val testKey = "sk-test-0123456789abcdef"

    // ─── recorded SSE replay ────────────────────────────────────────────

    @Test
    fun recordedSseReplaysThroughTheResolverIntoAppEvents() = runBlocking {
        val http = FakeHttp { FakeResponse(RECORDED_SSE) }
        val ready = factory(http).connect("openai", mapOf("OPENAI_API_KEY" to testKey))
            as ProviderConnection.Ready

        val events = ready.stream(
            ChatCompletionRequest(
                model = "gpt-test",
                messages = listOf(ChatMessage(ChatRole.USER, "hello")),
            ),
            chatId = "chat_replay",
        ).toList()

        assertEquals(
            listOf(
                ServerEventType.TURN_STARTED,
                ServerEventType.RECORD_CHANGED,
                ServerEventType.RECORD_CHANGED,
                ServerEventType.JOBS_CHANGED,
                ServerEventType.RECORD_CHANGED,
                ServerEventType.RECORD_CHANGED,
                ServerEventType.TURN_SETTLED,
            ),
            events.map { it.type },
        )
        assertEquals(ServerEvent.TurnStarted("chat_replay"), events.first())
        assertEquals(ServerEvent.TurnSettled("chat_replay"), events.last())

        // The resolver's base URL and key are what actually reached the wire.
        val request = http.requests.single()
        assertEquals("https://api.openai.com/v1/chat/completions", request.url.toString())
        assertEquals("Bearer $testKey", request.header("Authorization"))
        assertEquals("text/event-stream", request.header("Accept"))

        val sent = Buffer().also { buffer -> request.body!!.writeTo(buffer) }.readUtf8()
        assertTrue(sent.contains("\"model\":\"gpt-test\""))
        assertTrue(sent.contains("\"stream\":true"))
    }

    @Test
    fun theSameStreamCanBeCollectedTwice() = runBlocking {
        val http = FakeHttp { FakeResponse(RECORDED_SSE) }
        val ready = factory(http).connect("openai", mapOf("OPENAI_API_KEY" to testKey))
            as ProviderConnection.Ready
        val request = ChatCompletionRequest(model = "gpt-test", messages = emptyList())

        val flow = ready.stream(request, chatId = "chat_twice")
        val first = flow.toList()
        val second = flow.toList()

        assertEquals(first.map { it.type }, second.map { it.type })
        assertEquals(2, http.requests.size)
    }

    @Test
    fun aTurnThatFailsStillSettlesAndEnds() = runBlocking {
        val http = FakeHttp {
            FakeResponse(
                listOf(
                    """data: {"id":"chatcmpl-recorded","model":"gpt-test","choices":[{"index":0,"delta":{"content":"partial"}}]}""",
                    "",
                    """data: {"error":{"message":"upstream exploded"}}""",
                    "",
                ).joinToString("\n"),
            )
        }
        val ready = factory(http).connect("openai", mapOf("OPENAI_API_KEY" to testKey))
            as ProviderConnection.Ready

        val events = ready.stream(
            ChatCompletionRequest(model = "gpt-test", messages = emptyList()),
            chatId = "chat_failed",
        ).toList()

        assertEquals(
            listOf(ServerEventType.TURN_STARTED, ServerEventType.RECORD_CHANGED, ServerEventType.TURN_SETTLED),
            events.map { it.type },
        )
    }

    // ─── missing key ────────────────────────────────────────────────────

    @Test
    fun aMissingKeyIsUnavailableAndNeverTouchesTheNetwork() {
        val http = FakeHttp { error("no request may be sent") }

        val unavailable = factory(http).connect("openai", emptyMap()) as ProviderConnection.Unavailable

        assertEquals("openai", unavailable.providerId)
        assertEquals(ProviderConfigResult.MissingKey("openai", "OPENAI_API_KEY"), unavailable.reason)
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun anUnknownProviderIsUnavailable() {
        val http = FakeHttp { error("no request may be sent") }

        val unavailable = factory(http).connect("no-such-provider", mapOf("OPENAI_API_KEY" to testKey))
            as ProviderConnection.Unavailable

        assertEquals(ProviderConfigResult.UnknownProvider("no-such-provider"), unavailable.reason)
        assertTrue(http.requests.isEmpty())
    }

    // ─── catalog fetch ─────────────────────────────────────────────────

    @Test
    fun theCatalogFetchUsesTheResolvedEndpointAndKey() = runBlocking {
        val http = FakeHttp { FakeResponse(CATALOG_JSON, contentType = "application/json") }
        val ready = factory(http).connect("openai", mapOf("OPENAI_API_KEY" to testKey))
            as ProviderConnection.Ready

        val models = ready.catalog()

        assertEquals(listOf("gpt-test"), models.map { it.id })
        assertEquals("openai", models.single().ownedBy)
        assertEquals(1_700_000_000L, models.single().created)
        assertEquals("model", models.single().objectType)

        val request = http.requests.single()
        assertEquals("https://api.openai.com/v1/models", request.url.toString())
        assertEquals("Bearer $testKey", request.header("Authorization"))
        assertEquals("GET", request.method)
    }

    @Test
    fun theCatalogUsesTheProvidersOwnBaseUrl() = runBlocking {
        val http = FakeHttp { FakeResponse("""{"data":[]}""", contentType = "application/json") }
        val ready = factory(http).connect("openrouter", mapOf("OPENROUTER_API_KEY" to "sk-or-test-fixture"))
            as ProviderConnection.Ready

        ready.catalog()

        assertEquals("https://openrouter.ai/api/v1/models", http.requests.single().url.toString())
    }

    // ─── the AuthStore port ────────────────────────────────────────────

    @Test
    fun connectsThroughTheAuthStorePort() = runBlocking {
        val store = object : AuthStore {
            override suspend fun authVars(): Map<String, String> = mapOf("OPENAI_API_KEY" to testKey)
            override suspend fun setAuthVar(name: String, value: String) = Unit
            override suspend fun deleteAuthVar(name: String) = Unit
        }

        val connection = factory(FakeHttp { FakeResponse("") }).connect("openai", store)

        assertTrue(connection is ProviderConnection.Ready)
        assertEquals("openai", connection.providerId)
    }

    // ─── helpers ────────────────────────────────────────────────────────

    private fun factory(http: FakeHttp): ChatProviderFactory =
        ChatProviderFactory(httpClient = OkHttpClient.Builder().addInterceptor(http).build())

    private class FakeHttp(private val respond: (Request) -> FakeResponse) : Interceptor {
        val requests = mutableListOf<Request>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            requests += request
            val fake = respond(request)
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(fake.code)
                .message(fake.message)
                .body(fake.body.toResponseBody(fake.contentType.toMediaType()))
                .build()
        }
    }

    private data class FakeResponse(
        val body: String,
        val code: Int = 200,
        val message: String = "OK",
        val contentType: String = "text/event-stream",
    )

    private companion object {
        /**
         * Recorded shape of an OpenAI-compatible streaming reply (ids and text
         * synthetic): text deltas, one tool call split across chunks, finish
         * reason, done sentinel.
         */
        val RECORDED_SSE: String = listOf(
            """data: {"id":"chatcmpl-recorded","object":"chat.completion.chunk","created":1700000000,"model":"gpt-test","choices":[{"index":0,"delta":{"role":"assistant","content":"Hello"},"finish_reason":null}]}""",
            "",
            """data: {"id":"chatcmpl-recorded","object":"chat.completion.chunk","created":1700000000,"model":"gpt-test","choices":[{"index":0,"delta":{"content":" world"},"finish_reason":null}]}""",
            "",
            """data: {"id":"chatcmpl-recorded","object":"chat.completion.chunk","created":1700000000,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_recorded","type":"function","function":{"name":"lookup","arguments":"{\"q\":"}}]},"finish_reason":null}]}""",
            "",
            """data: {"id":"chatcmpl-recorded","object":"chat.completion.chunk","created":1700000000,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"x\"}"}}]},"finish_reason":null}]}""",
            "",
            """data: {"id":"chatcmpl-recorded","object":"chat.completion.chunk","created":1700000000,"model":"gpt-test","choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}""",
            "",
            "data: [DONE]",
            "",
        ).joinToString("\n")

        /** OpenAI-style list with a duplicate, a blank id and an id-less entry. */
        val CATALOG_JSON: String =
            """{"object":"list","data":[{"id":"gpt-test","object":"model","owned_by":"openai","created":1700000000},{"id":"gpt-test"},{"id":"   "},{"object":"model"}]}"""
    }
}
