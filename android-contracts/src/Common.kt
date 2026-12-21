package learnharness.contracts

/**
 * Shared domain vocabulary used by more than one contract file.
 *
 * Mirror of the small cross-domain pieces of the TypeScript core:
 * `{ provider: string; id: string }` model coordinates, pi's thinking levels
 * and cache retentions (`src/core/settings.ts`, `src/core/contracts/chat.ts`),
 * and the session phase (`src/core/phases.ts`).
 *
 * These are pure Kotlin declarations: no Android framework types.
 */

/** Provider-qualified model coordinates ("provider:id"), the shape stored in
 *  `ChatSettings.model`, `ModelSlot.model` and `RoleModelOverride.model`. */
data class ModelRef(
    val provider: String,
    val id: String
) {
    /** The "provider:id" form used in usage logs and catalog lookups. */
    fun qualified(): String = "$provider:$id"
}

/** pi thinking levels. The order of [DEFAULT_THINKING_ORDER] in Settings.kt is
 *  the preference order used when a model is selected without an explicit
 *  level. */
enum class ThinkingLevel(val wire: String) {
    OFF("off"),
    MINIMAL("minimal"),
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    XHIGH("xhigh"),
    MAX("max");

    companion object {
        /** Unknown or absent values return null; callers decide the fallback. */
        fun fromWire(value: String?): ThinkingLevel? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** Native Pi cache-retention preference (`CACHE_RETENTIONS`). */
enum class CacheRetention(val wire: String) {
    NONE("none"),
    SHORT("short"),
    LONG("long");

    companion object {
        fun fromWire(value: String?): CacheRetention? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** The three teaching-session phases, derived sequentially from the
 *  transcript (probe -> plan -> teach). */
enum class Phase3(val wire: String) {
    PROBE("probe"),
    PLAN("plan"),
    TEACH("teach");

    companion object {
        fun fromWire(value: String?): Phase3? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}
