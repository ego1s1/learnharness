package learnharness.providers.events

/**
 * The 12-type live-notification vocabulary, mirrored from
 * `src/core/events.ts` (base tree). Declaration order is the TypeScript
 * `SERVER_EVENT_TYPES` order and [ALL] preserves it.
 *
 * When PR-2's `learnharness.contracts.ServerEventType` is available in the
 * same compilation unit this enum is replaced by it; the provider layer only
 * needs the wire names and membership, not the payload hierarchy.
 */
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
        /** The runtime vocabulary in wire order (the SSE channel's source of truth). */
        val ALL: List<ServerEventType> = entries

        fun fromWire(value: String): ServerEventType? = entries.firstOrNull { it.wire == value }
    }
}
