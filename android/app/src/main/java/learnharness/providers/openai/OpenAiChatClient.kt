package learnharness.providers.openai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import learnharness.providers.events.ProviderStreamEvent

/**
 * OpenAI-compatible chat-completions client.
 *
 * The API key is a parameter of [stream] on every call. This class stores no
 * key, writes no files, and has no logging of request or response bodies, so
 * nothing in this layer can persist a credential.
 *
 * Cancelling the collector closes the underlying response: a completion
 * handler closes the handle from the cancelling thread, which unblocks a
 * pending socket read.
 */
class OpenAiChatClient(private val transport: ChatTransport) {

    fun stream(request: ChatCompletionRequest, apiKey: String): Flow<ProviderStreamEvent> {
        require(apiKey.isNotBlank()) { "apiKey must not be blank" }
        return flow {
            val handle = transport.open(request, apiKey)
            val registration = currentCoroutineContext()[Job]?.invokeOnCompletion { handle.close() }
            try {
                val parser = SseParser()
                val decoder = OpenAiStreamDecoder()
                for (line in handle.lines) {
                    for (sse in parser.feed(line)) {
                        for (event in decoder.decode(sse)) emit(event)
                    }
                }
                for (sse in parser.finish()) {
                    for (event in decoder.decode(sse)) emit(event)
                }
            } finally {
                registration?.dispose()
                handle.close()
            }
        }.flowOn(Dispatchers.IO)
    }
}
