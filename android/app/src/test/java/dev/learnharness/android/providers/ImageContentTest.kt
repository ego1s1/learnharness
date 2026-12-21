package dev.learnharness.android.providers

import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.ChatMessage
import learnharness.providers.openai.ChatRole
import learnharness.providers.openai.toJsonText
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageContentTest {
    @Test
    fun imagesSerializeAsContentParts() {
        val request = ChatCompletionRequest(
            model = "glm-5",
            messages = listOf(
                ChatMessage(
                    role = ChatRole.USER,
                    content = "look",
                    imageDataUrls = listOf("data:image/png;base64,aGVsbG8="),
                ),
            ),
        )
        val body = request.toJsonText()
        assertTrue(body.contains("\"image_url\""))
        assertTrue(body.contains("data:image/png;base64,aGVsbG8="))
        assertTrue(body.contains("\"look\""))
    }

    @Test
    fun textOnlyStaysPlainString() {
        val request = ChatCompletionRequest(
            model = "glm-5",
            messages = listOf(ChatMessage(ChatRole.USER, "hello")),
        )
        val body = request.toJsonText()
        assertFalse(body.contains("image_url"))
        assertTrue(body.contains("\"hello\""))
    }
}
