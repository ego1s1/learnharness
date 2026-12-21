package dev.learnharness.android.providers

import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.OkHttpTransport
import learnharness.providers.openai.toJsonText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportSessionHeaderTest {
    private val request = ChatCompletionRequest(
        model = "glm-5",
        messages = listOf(ChatMessage(ChatRole.USER, "hello")),
        sessionId = "chat_123",
    )

    @Test
    fun sessionIdBecomesHeader() {
        val built = OkHttpTransport().buildRequest(request, "test-key")
        assertEquals("chat_123", built.header("x-opencode-session"))
    }

    @Test
    fun sessionIdStaysOutOfBody() {
        val body = request.toJsonText()
        assertTrue(!body.contains("chat_123"))
        assertTrue(!body.contains("session"))
    }

    @Test
    fun noSessionNoHeader() {
        val built = OkHttpTransport().buildRequest(request.copy(sessionId = null), "test-key")
        assertNull(built.header("x-opencode-session"))
    }
}
