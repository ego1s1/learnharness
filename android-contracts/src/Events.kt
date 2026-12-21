package learnharness.contracts

/**
 * Live app notification vocabulary (`src/core/events.ts`).
 *
 * Consumers fetch authoritative state after a notification and refetch on
 * reconnect; notifications are not a durable replay log. The TypeScript
 * module's globalThis-backed listener set is replaced by [ServerEventBus]:
 * on Android one bus instance lives in the app container (wired in PR-5), so
 * the globalThis trick that exists to defeat duplicate JS module instances is
 * not needed. The bus is single-threaded by design; the Android layer
 * dispatches on the main dispatcher.
 *
 * Pure Kotlin declarations only: no Android framework types.
 */

/** The core event vocabulary plus the namespaced plugin extension channel. */
enum class ServerEventType(val wire: String) {
    TURN_STARTED("turn-started"),
    TURN_SETTLED("turn-settled"),
    JOBS_CHANGED("jobs-changed"),
    ACTIVITY_CHANGED("activity-changed"),
    CHATS_CHANGED("chats-changed"),
    SOURCES_CHANGED("sources-changed"),
    SUBSCRIPTIONS_CHANGED("subscriptions-changed"),
    RECORD_CHANGED("record-changed"),
    COMPACTION_CHANGED("compaction-changed"),
    SIDE_CHATS_CHANGED("side-chats-changed"),
    PLUGINS_CHANGED("plugins-changed"),
    PLUGIN_MESSAGE("plugin-message");

    companion object {
        /** The runtime vocabulary, in wire order (the SSE channel's source of
         *  truth). */
        val ALL: List<ServerEventType> = values().toList()

        fun fromWire(value: String?): ServerEventType? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** One notification. The sealed hierarchy is the Kotlin distribution of the
 *  TypeScript `{ type } & ServerEvents[T]` mapped type, so narrowing the
 *  subtype narrows the payload. */
sealed interface ServerEvent {
    val type: ServerEventType

    /** A native conversation turn began server-side. */
    data class TurnStarted(val chatId: String) : ServerEvent {
        override val type: ServerEventType = ServerEventType.TURN_STARTED
    }

    /** A turn settled after turn persistence; refetch the saved record. */
    data class TurnSettled(val chatId: String) : ServerEvent {
        override val type: ServerEventType = ServerEventType.TURN_SETTLED
    }

    /** A job record changed. [chatId] is present when known. */
    data class JobsChanged(val chatId: String? = null) : ServerEvent {
        override val type: ServerEventType = ServerEventType.JOBS_CHANGED
    }

    /** An extraction run changed phase (activity dock). */
    object ActivityChanged : ServerEvent {
        override val type: ServerEventType = ServerEventType.ACTIVITY_CHANGED
    }

    /** The session list changed (create, delete, title). */
    object ChatsChanged : ServerEvent {
        override val type: ServerEventType = ServerEventType.CHATS_CHANGED
    }

    /** Source inventory, display names, or folders changed. */
    object SourcesChanged : ServerEvent {
        override val type: ServerEventType = ServerEventType.SOURCES_CHANGED
    }

    /** Web subscription state changed; no account or credential data. */
    object SubscriptionsChanged : ServerEvent {
        override val type: ServerEventType = ServerEventType.SUBSCRIPTIONS_CHANGED
    }

    /** A chat record changed WITHOUT a turn; refetch and adopt it. */
    data class RecordChanged(val chatId: String) : ServerEvent {
        override val type: ServerEventType = ServerEventType.RECORD_CHANGED
    }

    /** Context compaction started or finished for this chat. Live state,
     *  never a persisted marker. */
    data class CompactionChanged(val chatId: String, val running: Boolean) : ServerEvent {
        override val type: ServerEventType = ServerEventType.COMPACTION_CHANGED
    }

    /** A side conversation changed; notify-then-fetch. */
    data class SideChatsChanged(val chatId: String) : ServerEvent {
        override val type: ServerEventType = ServerEventType.SIDE_CHATS_CHANGED
    }

    /** Plugin availability/lifecycle changed. Explicit false fences
     *  community execution before any refetch. */
    data class PluginsChanged(val communityEnabled: Boolean? = null) : ServerEvent {
        override val type: ServerEventType = ServerEventType.PLUGINS_CHANGED
    }

    /** Live-only, plugin-scoped notification. [data] is opaque JSON. */
    data class PluginMessage(
        val pluginId: String,
        val topic: String,
        val data: Any? = null
    ) : ServerEvent {
        override val type: ServerEventType = ServerEventType.PLUGIN_MESSAGE
    }
}

fun interface ServerEventListener {
    fun onEvent(event: ServerEvent)
}

/** The shared listener set. Emitters never queue: zero subscribers is a no-op.
 *  A listener that throws never breaks the others or the emitter. */
class ServerEventBus {
    private val listeners = LinkedHashSet<ServerEventListener>()

    /** Listen. The returned function unsubscribes (mirrors the TS API). */
    fun subscribe(listener: ServerEventListener): () -> Unit {
        listeners.add(listener)
        return { listeners.remove(listener) }
    }

    /** Notify every listener over a snapshot, so subscribing or unsubscribing
     *  mid-emit cannot mutate the set under iteration. */
    fun emit(event: ServerEvent) {
        for (listener in listeners.toList()) {
            try {
                listener.onEvent(event)
            } catch (e: Exception) {
                println("[events] listener failed on ${event.type.wire}: $e")
            }
        }
    }

    /** Test-only view of the subscriber count. */
    fun listenerCount(): Int = listeners.size
}
