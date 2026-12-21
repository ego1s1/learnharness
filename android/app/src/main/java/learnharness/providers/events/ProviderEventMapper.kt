package learnharness.providers.events

/**
 * Maps one provider stream onto the app notification vocabulary.
 *
 * Stateful by design: `turn-started` and `turn-settled` are emitted at most
 * once per mapper instance, no matter how many chunks arrive. One mapper
 * instance is one turn.
 */
class ProviderEventMapper(private val chatId: String) {
    private var started = false
    private var settled = false

    fun map(event: ProviderStreamEvent): List<ProviderNotification> {
        // One turn: nothing after settlement belongs to this stream.
        if (settled) return emptyList()
        return when (event) {
            is ProviderStreamEvent.Started -> start()
            is ProviderStreamEvent.TextDelta -> if (event.text.isEmpty()) emptyList() else recordChanged()
            is ProviderStreamEvent.ToolCallStarted -> listOf(ProviderNotification.JobsChanged(chatId))
            is ProviderStreamEvent.ToolCallArgumentsDelta -> recordChanged()
            is ProviderStreamEvent.Finished -> settle()
            ProviderStreamEvent.Done -> settle()
            is ProviderStreamEvent.Failed -> settle()
        }
    }

    fun mapAll(events: Iterable<ProviderStreamEvent>): List<ProviderNotification> =
        events.flatMap { map(it) }

    private fun start(): List<ProviderNotification> {
        if (started) return emptyList()
        started = true
        return listOf(ProviderNotification.TurnStarted(chatId))
    }

    private fun recordChanged(): List<ProviderNotification> =
        listOf(ProviderNotification.RecordChanged(chatId))

    /** A turn that never started has nothing to settle. */
    private fun settle(): List<ProviderNotification> {
        if (!started || settled) return emptyList()
        settled = true
        return listOf(ProviderNotification.TurnSettled(chatId))
    }
}
