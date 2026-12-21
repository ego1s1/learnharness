package learnharness.providers.events

/**
 * Provider-origin notifications expressed in the vocabulary of
 * `src/core/events.ts`.
 *
 * Only four of the twelve types originate in a provider stream:
 *
 * | Wire event                  | Notification      |
 * | --------------------------- | ----------------- |
 * | first streamed chunk        | `turn-started`    |
 * | text delta                  | `record-changed`  |
 * | tool-call start             | `jobs-changed`    |
 * | tool-call argument fragment | `record-changed`  |
 * | finish reason / `[DONE]` / stream failure | `turn-settled` |
 *
 * The other eight types belong to subsystems that do not exist in this module
 * (extraction activity, chat list, sources, subscriptions, compaction, side
 * chats, plugins, plugin messages). They are part of [ServerEventType] so the
 * vocabulary is complete and every emitted type can be checked for membership,
 * but this layer never fabricates them.
 *
 * Notifications are live-only, exactly like the TypeScript bus: consumers
 * refetch the durable record after receiving one.
 */
sealed interface ProviderNotification {
    val type: ServerEventType
    val chatId: String

    data class TurnStarted(override val chatId: String) : ProviderNotification {
        override val type: ServerEventType = ServerEventType.TURN_STARTED
    }

    data class TurnSettled(override val chatId: String) : ProviderNotification {
        override val type: ServerEventType = ServerEventType.TURN_SETTLED
    }

    data class RecordChanged(override val chatId: String) : ProviderNotification {
        override val type: ServerEventType = ServerEventType.RECORD_CHANGED
    }

    data class JobsChanged(override val chatId: String) : ProviderNotification {
        override val type: ServerEventType = ServerEventType.JOBS_CHANGED
    }
}
