package learnharness.providers.openai

/**
 * One dispatched server-sent event (after a blank line terminates it).
 * [data] joins multiple `data:` lines with `\n` per the SSE spec.
 */
data class SseEvent(val event: String?, val data: String, val id: String? = null)

/**
 * Incremental SSE line parser (WHATWG event-stream rules, the subset the
 * OpenAI-compatible wire format uses):
 *
 * - blank line dispatches the buffered event;
 * - a line starting with `:` is a comment and is ignored;
 * - `field: value` / `field:value` / `field` forms are accepted;
 * - `data` lines accumulate, `event` and `id` are last-wins;
 * - unknown fields (including `retry`) are ignored;
 * - `\r\n` and a trailing `\r` are tolerated.
 *
 * Feed lines one at a time and call [finish] at end of input to flush an event
 * that was not terminated by a blank line.
 */
class SseParser {
    private val data = StringBuilder()
    private var event: String? = null
    private var id: String? = null

    fun feed(rawLine: String): List<SseEvent> {
        val line = rawLine.removeSuffix("\r")
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return emptyList()
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
            "event" -> event = value
            "id" -> id = value
            else -> Unit
        }
        return emptyList()
    }

    fun finish(): List<SseEvent> = dispatch()

    private fun dispatch(): List<SseEvent> {
        if (data.isEmpty()) {
            event = null
            id = null
            return emptyList()
        }
        val dispatched = SseEvent(event, data.toString(), id)
        data.setLength(0)
        event = null
        id = null
        return listOf(dispatched)
    }
}
