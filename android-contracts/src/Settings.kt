package learnharness.contracts

/**
 * The user-settings record: a versioned, DELTA-shaped record holding every
 * non-secret product preference (`src/core/settings.ts`).
 *
 * DELTA SEMANTICS: only explicit user choices are stored. Absent fields
 * resolve to the factory defaults in [FACTORY_SETTINGS]; models are the
 * exception (BYOK: an absent model resolves to empty, never a factory pin).
 * Adding a knob needs no migration because old records simply lack the key.
 *
 * Kotlin cannot distinguish "absent" from "explicit null" for a nullable
 * field. The TypeScript record uses that distinction only where both values
 * resolve identically (`appearance.background`, `fontFamily`, markdown
 * colors), so the collapse is behaviour-preserving; per-color overrides keep
 * explicit nulls inside the map. Unknown TOP-LEVEL keys are preserved in
 * [UserSettings.extra], mirroring the TypeScript sanitizer.
 *
 * The sanitizer and resolution functions are deferred to PR-6 (settings
 * screens) and PR-4 (model resolution); this file is the shape only.
 */

/** The settings schema version this code understands. Bumped only for
 *  breaking shape changes. */
const val CURRENT_SETTINGS_VERSION: Int = 1

/** The chunk budget's validated floor. */
const val EXTRACTION_CHUNK_TOKENS_FLOOR: Int = 500

/** The compaction threshold's validated floor. */
const val COMPACTION_THRESHOLD_FLOOR: Int = 32_000

/** Transcript width bounds (rem), shared by the slider and the sanitizer. */
const val TRANSCRIPT_WIDTH_MIN_REM: Int = 46
const val TRANSCRIPT_WIDTH_MAX_REM: Int = 120
const val TRANSCRIPT_WIDTH_STEP_REM: Int = 2

/** Prose font-size bounds (px). */
const val PROSE_FONT_MIN: Int = 12
const val PROSE_FONT_MAX: Int = 24

/** The preference order for an UNSET thinking level: the first entry the
 *  chosen model supports wins; a non-reasoning model resolves "off". */
val DEFAULT_THINKING_ORDER: List<ThinkingLevel> = listOf(
    ThinkingLevel.MEDIUM,
    ThinkingLevel.LOW,
    ThinkingLevel.HIGH,
    ThinkingLevel.MINIMAL,
    ThinkingLevel.XHIGH,
    ThinkingLevel.MAX
)

/** The capability tiers a user can pin models into. */
enum class ModelSlotName(val wire: String) {
    STRONG("strong"),
    CHEAP("cheap"),
    VISION("vision");

    companion object {
        fun fromWire(value: String?): ModelSlotName? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** Background-agent roles whose models the Agent settings expose. */
enum class BackgroundModelRole(val wire: String) {
    RESEARCHER("researcher"),
    DEMO_BUILDER("demoBuilder"),
    VISUAL_MAKER("visualMaker"),
    EXTRACTOR("extractor"),
    AUDITOR("auditor"),
    /** Listed for the schema-level override only; runs in the foreground. */
    SIDE_QUESTION("sideQuestion");

    companion object {
        fun fromWire(value: String?): BackgroundModelRole? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** Collapsible transcript blocks whose starting state is configurable. */
enum class DisclosureKind(val wire: String) {
    USER_THINKING("userThinking"),
    WHY("why"),
    AGENT_THINKING("agentThinking");

    companion object {
        fun fromWire(value: String?): DisclosureKind? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** Search engines in automatic preference order. */
enum class SearchEngineId(val wire: String) {
    TAVILY("tavily"),
    BRAVE("brave"),
    EXA("exa"),
    FIRECRAWL("firecrawl"),
    OLLAMA("ollama"),
    DEEPSEEK_SEARCH("deepseek-search");

    companion object {
        fun fromWire(value: String?): SearchEngineId? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** Dictation engines. `PARAKEET` is the on-device sherpa engine, which does
 *  not port to Android; the value stays readable so old records still parse. */
enum class DictationEngineId(val wire: String) {
    DEEPGRAM("deepgram"),
    PARAKEET("parakeet"),
    CUSTOM("custom"),
    OPENAI("openai"),
    GROQ("groq");

    companion object {
        fun fromWire(value: String?): DictationEngineId? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

enum class GroqDictationModel(val wire: String) {
    WHISPER_LARGE_V3_TURBO("whisper-large-v3-turbo"),
    WHISPER_LARGE_V3("whisper-large-v3");

    companion object {
        fun fromWire(value: String?): GroqDictationModel? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** The 12 theme colors, in the exact order and with the exact names the
 *  desktop Settings grid uses (`THEME_COLOR_KEYS` in `src/core/themes.ts`).
 *  Kept verbatim so Compose primitives map one token to one color later. */
enum class ThemeColorKey(val wire: String) {
    BACKGROUND("background"),
    ACCENT("accent"),
    SURFACE("surface"),
    BOLD("bold"),
    BORDER("border"),
    ITALIC("italic"),
    TEXT("text"),
    CODE("code"),
    TEXT_MUTED("textMuted"),
    ERROR("error"),
    SUCCESS("success"),
    WARNING("warning");

    companion object {
        fun fromWire(value: String?): ThemeColorKey? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** A full palette: every theme color, each a #hex string. */
typealias ThemeColors = Map<ThemeColorKey, String>

/** The `appearance.colors` keys whose override lives in the settings record.
 *  `background`, bold and italic keep their own fields. The names are the
 *  desktop `COLOR_OVERRIDE_KEYS`, verbatim. */
enum class ColorOverrideKey(val wire: String) {
    SURFACE("surface"),
    BORDER("border"),
    TEXT("text"),
    TEXT_MUTED("textMuted"),
    ACCENT("accent"),
    CODE("code"),
    ERROR("error"),
    SUCCESS("success"),
    WARNING("warning");

    companion object {
        fun fromWire(value: String?): ColorOverrideKey? =
            value?.let { v -> values().firstOrNull { it.wire == v } }
    }
}

/** Hex color wins over the theme; a null value means the theme's color. */
typealias AppearanceColorOverrides = Map<ColorOverrideKey, String?>

enum class CustomProviderAuthMode(val wire: String) {
    KEYLESS("keyless"),
    API_KEY("apiKey")
}

// ─── Learner-source boundary ────────────────────────────────────────────────

/** Non-secret, user-wide learner-source preferences. Absence means OFF; a
 *  restricted empty list means no learner-source access. */
data class FileAccessSettings(
    val restricted: Boolean,
    val folders: List<String> = emptyList()
)

// ─── Models ─────────────────────────────────────────────────────────────────

/** A per-role model/thinking override; every field falls back independently. */
data class RoleModelOverride(
    val model: ModelRef? = null,
    val thinkingLevel: ThinkingLevel? = null
)

/** One slot tier's stored preference. A slot is configured only when
 *  [model] is present; a level-only slot is inert. */
data class ModelSlot(
    val cacheRetention: CacheRetention? = null,
    val model: ModelRef? = null,
    val thinkingLevel: ThinkingLevel? = null
)

/** The `models` settings section: all slots optional. */
data class ModelsSettings(
    val strong: ModelSlot? = null,
    val cheap: ModelSlot? = null,
    val vision: ModelSlot? = null
) {
    operator fun get(slot: ModelSlotName): ModelSlot? = when (slot) {
        ModelSlotName.STRONG -> strong
        ModelSlotName.CHEAP -> cheap
        ModelSlotName.VISION -> vision
    }

    /** The first-run gate: all three slots carry a model. */
    val configured: Boolean
        get() = strong?.model != null && cheap?.model != null && vision?.model != null
}

// ─── Custom OpenAI-compatible endpoint (non-secret config only) ─────────────

data class CustomModel(
    val id: String,
    /** Accepts image input. Default false (text-only). */
    val image: Boolean? = null,
    /** Accepts a reasoning effort. Default false. */
    val reasoning: Boolean? = null,
    val context: Int? = null,
    val maxTokens: Int? = null
)

/** One user pin; absent field = no pin. `reasoning` is tri-state: true
 *  declares support, false removes the declaration, absent uses discovery. */
data class CustomModelOverride(
    val context: Int? = null,
    val maxTokens: Int? = null,
    val reasoning: Boolean? = null
)

data class CustomProviderSettings(
    /** Server-owned random authorization nonce; never a credential hash. */
    val credentialBindingId: String? = null,
    val authMode: CustomProviderAuthMode? = null,
    /** Normalized base URL. Empty/absent = not configured. */
    val baseUrl: String? = null,
    val models: List<CustomModel> = emptyList(),
    /** User pins keyed by model id. */
    val overrides: Map<String, CustomModelOverride> = emptyMap(),
    /** Model ids typed by hand for endpoints with no usable /models list. */
    val manualModels: List<String> = emptyList()
)

// ─── Settings sections ─────────────────────────────────────────────────────

data class GeneralSettings(
    /** Automatic startup/24h update checks (factory: true). */
    val autoUpdate: Boolean? = null
)

data class DictationSettings(
    val engine: DictationEngineId? = null,
    /** A language code from `core/dictation.ts`. Modeled as String because the
     *  ~150-code catalog and its validation are deferred to PR-8. */
    val language: String? = null,
    val customBaseUrl: String? = null,
    val customModel: String? = null,
    val groqModel: GroqDictationModel? = null
)

data class SearchSettings(
    val engine: SearchEngineId? = null
)

data class GraphToolsSettings(
    /** Absent = enabled. */
    val enabled: Boolean? = null
)

data class AgentSettings(
    /** Maximum simultaneous background-worker requests (factory 8). */
    val workerRequestConcurrency: Int? = null,
    /** Background-role overrides; absent role = config pin. */
    val models: Map<BackgroundModelRole, RoleModelOverride> = emptyMap(),
    /** Tool toggles keyed by tool id; absent key = enabled. */
    val tools: Map<String, Boolean> = emptyMap(),
    /** System-prompt override switches keyed by segment path; absent = off. */
    val prompts: Map<String, Boolean> = emptyMap(),
    val search: SearchSettings? = null,
    val graphTools: GraphToolsSettings? = null,
    val fileAccess: FileAccessSettings? = null
)

data class MdRenderingSettings(
    val headingWeight: Int? = null,
    val boldColor: String? = null,
    val italicColor: String? = null
)

data class AppearanceSettings(
    /** Active theme id. Absent or gone = "default". */
    val theme: String? = null,
    /** Background override; null = the theme's. */
    val background: String? = null,
    val colors: AppearanceColorOverrides = emptyMap(),
    /** Reading font by name; null = Source Sans 3. */
    val fontFamily: String? = null,
    /** Reading font size in px (12-24, factory 16). */
    val proseFontSize: Int? = null,
    val codeLigatures: Boolean? = null,
    val sessionNameSerif: Boolean? = null,
    val compactSessionList: Boolean? = null,
    /** Transcript max width in rem, or absent = Full. */
    val transcriptMaxWidth: Int? = null,
    val adaptiveQuestions: Boolean? = null,
    val mdRendering: MdRenderingSettings? = null,
    val expandByDefault: Map<DisclosureKind, Boolean> = emptyMap()
)

data class GraphSettings(
    /** MASTER switch: off = no extraction, no auditor. */
    val enabled: Boolean? = null,
    /** Display-only: off = home shows chains instead of the canvas. */
    val rendering: Boolean? = null,
    /** The extractor's transcript-token chunk budget (factory 4096, floor 500). */
    val extractionChunkTokens: Int? = null
)

data class CompactionSettings(
    val thresholdTokens: Int? = null,
    val includeReasoning: Boolean? = null
)

/** THE record. Every section optional (delta); unknown top-level keys are
 *  preserved in [extra] so a newer record survives an older app. */
data class UserSettings(
    val version: Int = CURRENT_SETTINGS_VERSION,
    val general: GeneralSettings? = null,
    val dictation: DictationSettings? = null,
    /** Explicit app-wide opt-in; absent/invalid is off. */
    val claudeCode: EnabledToggle? = null,
    /** Explicit app-wide opt-in for Antigravity ACP; absent/invalid is off. */
    val antigravity: EnabledToggle? = null,
    val agent: AgentSettings? = null,
    val models: ModelsSettings? = null,
    val customProvider: CustomProviderSettings? = null,
    val appearance: AppearanceSettings? = null,
    val graph: GraphSettings? = null,
    val compaction: CompactionSettings? = null,
    /** Unknown top-level keys, preserved verbatim (forward compatibility). */
    val extra: Map<String, Any?> = emptyMap()
)

/** `{ enabled?: boolean }` used by the claudeCode / antigravity opt-ins. */
data class EnabledToggle(
    val enabled: Boolean? = null
)

// ─── Factory defaults ──────────────────────────────────────────────────────

/** The concrete appearance view (factory shape; also the future
 *  EffectiveAppearance). */
data class ResolvedAppearance(
    val theme: String,
    val background: String?,
    val colors: AppearanceColorOverrides,
    val fontFamily: String?,
    val proseFontSize: Int,
    val codeLigatures: Boolean,
    val sessionNameSerif: Boolean,
    val compactSessionList: Boolean,
    /** null = Full (no transcript cap). */
    val transcriptMaxWidth: Int?,
    val adaptiveQuestions: Boolean,
    val mdRendering: ResolvedMdRendering,
    val expandByDefault: Map<DisclosureKind, Boolean>
)

data class ResolvedMdRendering(
    val headingWeight: Int,
    val boldColor: String?,
    val italicColor: String?
)

data class ResolvedGraph(
    val enabled: Boolean,
    val rendering: Boolean,
    val extractionChunkTokens: Int
)

data class ResolvedCompaction(
    val thresholdTokens: Int,
    val includeReasoning: Boolean
)

/** The factory defaults for everything core can pin. NO factory models exist:
 *  the model sections stay empty until the user picks. */
data class FactorySettings(
    val version: Int,
    val agent: AgentSettings,
    val general: GeneralSettings,
    val dictation: DictationSettings,
    val appearance: ResolvedAppearance,
    val graph: ResolvedGraph,
    val compaction: ResolvedCompaction
)

val FACTORY_SETTINGS: FactorySettings = FactorySettings(
    version = CURRENT_SETTINGS_VERSION,
    agent = AgentSettings(workerRequestConcurrency = 8),
    general = GeneralSettings(autoUpdate = true),
    dictation = DictationSettings(
        engine = DictationEngineId.DEEPGRAM,
        language = "en",
        customBaseUrl = "",
        customModel = "",
        groqModel = GroqDictationModel.WHISPER_LARGE_V3_TURBO
    ),
    appearance = ResolvedAppearance(
        theme = "default",
        background = null,
        colors = emptyMap(),
        fontFamily = null,
        proseFontSize = 16,
        codeLigatures = false,
        sessionNameSerif = true,
        compactSessionList = false,
        transcriptMaxWidth = null,
        adaptiveQuestions = true,
        mdRendering = ResolvedMdRendering(headingWeight = 900, boldColor = null, italicColor = null),
        expandByDefault = mapOf(
            DisclosureKind.USER_THINKING to true,
            DisclosureKind.WHY to false,
            DisclosureKind.AGENT_THINKING to false
        )
    ),
    graph = ResolvedGraph(enabled = true, rendering = true, extractionChunkTokens = 4096),
    compaction = ResolvedCompaction(thresholdTokens = 150_000, includeReasoning = false)
)
