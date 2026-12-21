package dev.learnharness.android.persistence

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import dev.learnharness.core.ports.ChatRecord
import dev.learnharness.core.ports.ExtractionRunUsage
import dev.learnharness.core.ports.ImageSnapshot
import dev.learnharness.core.ports.RawJson
import dev.learnharness.core.ports.TurnUsage
import learnharness.contracts.AgentSettings
import learnharness.contracts.AppearanceSettings
import learnharness.contracts.CallUsage
import learnharness.contracts.CacheRetention
import learnharness.contracts.ChatKind
import learnharness.contracts.ChatSettings
import learnharness.contracts.ColorOverrideKey
import learnharness.contracts.CompactionSettings
import learnharness.contracts.CustomModel
import learnharness.contracts.CustomModelOverride
import learnharness.contracts.CustomProviderAuthMode
import learnharness.contracts.CustomProviderSettings
import learnharness.contracts.DisclosureKind
import learnharness.contracts.DictationEngineId
import learnharness.contracts.DictationSettings
import learnharness.contracts.EmissionStats
import learnharness.contracts.EnabledToggle
import learnharness.contracts.ExtractionStageUsage
import learnharness.contracts.ExtractionStages
import learnharness.contracts.FileAccessSettings
import learnharness.contracts.GeneralSettings
import learnharness.contracts.GraphSettings
import learnharness.contracts.GraphToolsSettings
import learnharness.contracts.GroqDictationModel
import learnharness.contracts.LhAssistantMessage
import learnharness.contracts.LhContentBlock
import learnharness.contracts.LhCost
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhMarkerMessage
import learnharness.contracts.LhMessage
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhThinkingBlock
import learnharness.contracts.LhToolCallBlock
import learnharness.contracts.LhToolResultMessage
import learnharness.contracts.LhUsage
import learnharness.contracts.LhUserBlocks
import learnharness.contracts.LhUserContent
import learnharness.contracts.LhUserMessage
import learnharness.contracts.LhUserText
import learnharness.contracts.MdRenderingSettings
import learnharness.contracts.ModelRef
import learnharness.contracts.ModelSlot
import learnharness.contracts.ModelsSettings
import learnharness.contracts.PlanEdge
import learnharness.contracts.PlanNode
import learnharness.contracts.PlanTree
import learnharness.contracts.RoleModelOverride
import learnharness.contracts.SearchEngineId
import learnharness.contracts.SearchSettings
import learnharness.contracts.ThinkingLevel
import learnharness.contracts.BackgroundModelRole
import learnharness.contracts.ChatRecord as ContractChatRecord
import learnharness.contracts.ExtractionRunUsage as ContractExtractionRunUsage
import learnharness.contracts.ImageMimeType
import learnharness.contracts.ImageSnapshot as ContractImageSnapshot
import learnharness.contracts.TurnUsage as ContractTurnUsage
import learnharness.contracts.UserSettings as ContractUserSettings
import learnharness.contracts.CURRENT_SETTINGS_VERSION

/**
 * JSON <-> contract projections for the golden fixtures.
 *
 * Direction matters:
 *  - [chatRecordFromJson] / [settingsFromJson] turn a stored document into the
 *    storage view, keeping opaque payloads as exact JSON text (the PR-3
 *    design's fidelity rule).
 *  - [chatRecord] / [settings] project that storage view into the PR-2
 *    contracts for consumers that want typed fields.
 *
 * A key absent on disk stays absent (null) wherever the contract models it
 * nullable; [FACTORY_SETTINGS] supplies defaults only where the contract does
 * not (and nothing here pins a factory model).
 */
object ContractJson {
    private val json = Json

    // ─── settings ────────────────────────────────────────────────────────

    private val SETTINGS_KEYS = setOf(
        "version", "general", "dictation", "claudeCode", "antigravity", "agent",
        "models", "customProvider", "appearance", "graph", "compaction",
    )

    fun settings(text: String): ContractUserSettings =
        settingsFromJson(json.parseToJsonElement(text).jsonObject)

    fun settingsFromJson(root: JsonObject): ContractUserSettings = ContractUserSettings(
        version = root.int("version") ?: CURRENT_SETTINGS_VERSION,
        general = root.obj("general")?.let { GeneralSettings(autoUpdate = it.bool("autoUpdate")) },
        dictation = root.obj("dictation")?.let { o ->
            DictationSettings(
                engine = DictationEngineId.fromWire(o.string("engine")),
                language = o.string("language"),
                customBaseUrl = o.string("customBaseUrl"),
                customModel = o.string("customModel"),
                groqModel = GroqDictationModel.fromWire(o.string("groqModel")),
            )
        },
        claudeCode = root.obj("claudeCode")?.let { EnabledToggle(it.bool("enabled")) },
        antigravity = root.obj("antigravity")?.let { EnabledToggle(it.bool("enabled")) },
        agent = root.obj("agent")?.let { o ->
            AgentSettings(
                workerRequestConcurrency = o.int("workerRequestConcurrency"),
                models = o.obj("models").orEmpty().mapNotNull { (key, value) ->
                    BackgroundModelRole.fromWire(key)?.let { role ->
                        role to (value as? JsonObject)?.let(::roleModelOverride).orEmptyOverride()
                    }
                }.toMap(),
                tools = o.obj("tools").orEmpty().mapNotNull { (key, value) ->
                    (value as? JsonPrimitive)?.booleanOrNull?.let { key to it }
                }.toMap(),
                prompts = o.obj("prompts").orEmpty().mapNotNull { (key, value) ->
                    (value as? JsonPrimitive)?.booleanOrNull?.let { key to it }
                }.toMap(),
                search = o.obj("search")?.let { SearchSettings(engine = SearchEngineId.fromWire(it.string("engine"))) },
                graphTools = o.obj("graphTools")?.let { GraphToolsSettings(enabled = it.bool("enabled")) },
                fileAccess = o.obj("fileAccess")?.let { FileAccessSettings(restricted = it.bool("restricted") ?: true, folders = it.strings("folders")) },
            )
        },
        models = root.obj("models")?.let { o ->
            ModelsSettings(
                strong = o.obj("strong")?.let(::modelSlot),
                cheap = o.obj("cheap")?.let(::modelSlot),
                vision = o.obj("vision")?.let(::modelSlot),
            )
        },
        customProvider = root.obj("customProvider")?.let { o ->
            CustomProviderSettings(
                credentialBindingId = o.string("credentialBindingId"),
                authMode = when (o.string("authMode")) {
                    "keyless" -> CustomProviderAuthMode.KEYLESS
                    "apiKey" -> CustomProviderAuthMode.API_KEY
                    else -> null
                },
                baseUrl = o.string("baseUrl"),
                models = o.arr("models").orEmpty().mapNotNull { element ->
                    val m = element as? JsonObject ?: return@mapNotNull null
                    CustomModel(
                        id = m.string("id") ?: return@mapNotNull null,
                        image = m.bool("image"),
                        reasoning = m.bool("reasoning"),
                        context = m.int("context"),
                        maxTokens = m.int("maxTokens"),
                    )
                },
                overrides = o.obj("overrides").orEmpty().mapValues { (_, value) ->
                    val v = value as? JsonObject
                    CustomModelOverride(context = v?.int("context"), maxTokens = v?.int("maxTokens"), reasoning = v?.bool("reasoning"))
                },
                manualModels = o.strings("manualModels"),
            )
        },
        appearance = root.obj("appearance")?.let { o ->
            AppearanceSettings(
                theme = o.string("theme"),
                background = o.string("background"),
                colors = o.obj("colors").orEmpty().mapNotNull { (key, value) ->
                    ColorOverrideKey.fromWire(key)?.let { it to (value as? JsonPrimitive)?.contentOrNull }
                }.toMap(),
                fontFamily = o.string("fontFamily"),
                proseFontSize = o.int("proseFontSize"),
                codeLigatures = o.bool("codeLigatures"),
                sessionNameSerif = o.bool("sessionNameSerif"),
                compactSessionList = o.bool("compactSessionList"),
                transcriptMaxWidth = o.int("transcriptMaxWidth"),
                adaptiveQuestions = o.bool("adaptiveQuestions"),
                mdRendering = o.obj("mdRendering")?.let { m ->
                    MdRenderingSettings(headingWeight = m.int("headingWeight"), boldColor = m.string("boldColor"), italicColor = m.string("italicColor"))
                },
                expandByDefault = o.obj("expandByDefault").orEmpty().mapNotNull { (key, value) ->
                    DisclosureKind.fromWire(key)?.let { kind -> (value as? JsonPrimitive)?.booleanOrNull?.let { kind to it } }
                }.toMap(),
            )
        },
        graph = root.obj("graph")?.let { o ->
            GraphSettings(enabled = o.bool("enabled"), rendering = o.bool("rendering"), extractionChunkTokens = o.int("extractionChunkTokens"))
        },
        compaction = root.obj("compaction")?.let { o ->
            CompactionSettings(thresholdTokens = o.int("thresholdTokens"), includeReasoning = o.bool("includeReasoning"))
        },
        extra = root.filterKeys { it !in SETTINGS_KEYS },
    )

    private fun roleModelOverride(o: JsonObject): RoleModelOverride = RoleModelOverride(
        model = o.obj("model")?.let(::modelRef),
        thinkingLevel = ThinkingLevel.fromWire(o.string("thinkingLevel")),
    )

    private fun RoleModelOverride?.orEmptyOverride(): RoleModelOverride = this ?: RoleModelOverride()

    private fun modelSlot(o: JsonObject): ModelSlot = ModelSlot(
        cacheRetention = CacheRetention.fromWire(o.string("cacheRetention")),
        model = o.obj("model")?.let(::modelRef),
        thinkingLevel = ThinkingLevel.fromWire(o.string("thinkingLevel")),
    )

    private fun modelRef(o: JsonObject): ModelRef =
        ModelRef(provider = o.string("provider").orEmpty(), id = o.string("id").orEmpty())

    // ─── chat records ───────────────────────────────────────────────────

    /** Storage view of a chat document: opaque payloads stay exact JSON text. */
    fun chatRecordFromJson(root: JsonObject): ChatRecord = ChatRecord(
        id = root.string("id") ?: error("chat record is missing id"),
        title = root.string("title").orEmpty(),
        createdAt = root.string("createdAt").orEmpty(),
        updatedAt = root.string("updatedAt").orEmpty(),
        messages = root.arr("messages").orEmpty().map { RawJson(it.toString()) },
        imageSnapshots = root.obj("imageSnapshots").orEmpty().mapValues { (_, value) ->
            val o = value.jsonObject
            ImageSnapshot(
                mimeType = o.string("mimeType").orEmpty(),
                data = o.string("data").orEmpty(),
                width = o.int("width") ?: 0,
                height = o.int("height") ?: 0,
            )
        },
        kind = ChatKind.fromWire(root.string("kind")) ?: ChatKind.TEACH,
        tree = root["tree"]?.takeUnless { it is JsonNull }?.let { RawJson(it.toString()) },
        turns = root.arr("turns").orEmpty().map { element ->
            val o = element.jsonObject
            TurnUsage(id = o.string("id") ?: error("turn is missing id"), json = RawJson(o.toString()))
        },
        extractions = root.arr("extractions").orEmpty().map { element ->
            val o = element.jsonObject
            ExtractionRunUsage(startedAt = o.long("startedAt") ?: error("extraction is missing startedAt"), json = RawJson(o.toString()))
        },
        settings = root.obj("settings")?.let(::chatSettings),
        version = root.int("version") ?: 1,
    )

    /** Typed projection of the storage view into the PR-2 contract record. */
    fun chatRecord(record: ChatRecord): ContractChatRecord = ContractChatRecord(
        id = record.id,
        title = record.title,
        createdAt = record.createdAt,
        updatedAt = record.updatedAt,
        messages = record.messages.map { message(json.parseToJsonElement(it.text)) },
        imageSnapshots = record.imageSnapshots.mapValues { (_, image) ->
            ContractImageSnapshot(
                mimeType = imageMimeType(image.mimeType),
                data = image.data,
                width = image.width,
                height = image.height,
            )
        },
        kind = record.kind,
        tree = record.tree?.let { planTree(json.parseToJsonElement(it.text)) },
        turns = record.turns.map { turnUsage(it.json.text) },
        extractions = record.extractions.map { extractionRunUsage(it.json.text) },
        settings = record.settings,
        version = record.version,
    )

    fun chatSettings(o: JsonObject): ChatSettings = ChatSettings(
        model = o.obj("model")?.let(::modelRef),
        thinkingLevel = ThinkingLevel.fromWire(o.string("thinkingLevel")),
    )

    fun message(element: JsonElement): LhMessage {
        val o = element.jsonObject
        val id = o.string("id").orEmpty()
        val timestamp = o.long("timestamp") ?: 0L
        return when (o.string("role")) {
            "user" -> LhUserMessage(id = id, content = userContent(o["content"]), timestamp = timestamp)
            "assistant" -> LhAssistantMessage(
                id = id,
                content = contentBlocks(o["content"]),
                api = o.string("api").orEmpty(),
                provider = o.string("provider").orEmpty(),
                model = o.string("model").orEmpty(),
                usage = usage(o["usage"]),
                stopReason = o.string("stopReason").orEmpty(),
                timestamp = timestamp,
                responseId = o.string("responseId"),
                rawStopReason = o.string("rawStopReason"),
                thinkingLevel = ThinkingLevel.fromWire(o.string("thinkingLevel")),
                errorMessage = o.string("errorMessage"),
                cliContextWindow = o.long("cliContextWindow"),
                cliContextUsed = o.long("cliContextUsed"),
            )
            "toolResult" -> LhToolResultMessage(
                id = id,
                toolCallId = o.string("toolCallId").orEmpty(),
                toolName = o.string("toolName").orEmpty(),
                content = contentBlocks(o["content"]),
                details = o["details"],
                isError = o.bool("isError") ?: false,
                timestamp = timestamp,
                lhQuestionOccurrence = o["lhQuestionOccurrence"],
            )
            "custom" -> LhMarkerMessage(
                id = id,
                customType = o.string("customType").orEmpty(),
                content = o.string("content").orEmpty(),
                display = o.bool("display") ?: false,
                details = o["details"],
                timestamp = timestamp,
            )
            else -> error("unknown message role: ${o.string("role")}")
        }
    }

    private fun contentBlocks(element: JsonElement?): List<LhContentBlock> = when (element) {
        is JsonArray -> element.mapNotNull(::contentBlock)
        is JsonObject -> listOfNotNull(contentBlock(element))
        else -> emptyList()
    }

    private fun contentBlock(element: JsonElement): LhContentBlock? {
        val o = element as? JsonObject ?: return LhTextBlock(element.toString())
        return when (o.string("type")) {
            "text" -> LhTextBlock(o.string("text").orEmpty())
            "thinking" -> LhThinkingBlock(o.string("thinking").orEmpty(), o.string("thinkingSignature"))
            "toolCall" -> LhToolCallBlock(
                id = o.string("id").orEmpty(),
                name = o.string("name").orEmpty(),
                arguments = o["arguments"],
                argumentsError = o.string("argumentsError"),
            )
            "image" -> LhImageBlock(data = o.string("data").orEmpty(), mimeType = o.string("mimeType").orEmpty())
            // pi's block vocabulary is open; keep the payload as text instead
            // of dropping it when a newer provider sends a block we do not know.
            else -> LhTextBlock(o.toString())
        }
    }

    private fun userContent(element: JsonElement?): LhUserContent = when (element) {
        is JsonPrimitive -> LhUserText(element.contentOrNull ?: element.toString())
        is JsonArray -> LhUserBlocks(contentBlocks(element))
        is JsonObject -> LhUserBlocks(contentBlocks(element))
        else -> LhUserText("")
    }

    private fun usage(element: JsonElement?): LhUsage {
        val o = element as? JsonObject ?: JsonObject(emptyMap())
        val cost = o.obj("cost")
        return LhUsage(
            // The PR-2 contract declares these non-null, so an unreported field
            // can only be zero here; the record itself keeps the original JSON.
            input = o.long("input") ?: 0L,
            output = o.long("output") ?: 0L,
            cacheRead = o.long("cacheRead") ?: 0L,
            cacheWrite = o.long("cacheWrite") ?: 0L,
            totalTokens = o.long("totalTokens") ?: 0L,
            cost = LhCost(
                input = cost?.double("input") ?: 0.0,
                output = cost?.double("output") ?: 0.0,
                cacheRead = cost?.double("cacheRead") ?: 0.0,
                cacheWrite = cost?.double("cacheWrite") ?: 0.0,
                total = cost?.double("total") ?: 0.0,
            ),
            reasoning = o.long("reasoning"),
        )
    }

    fun planTree(element: JsonElement?): PlanTree? = (element as? JsonObject)?.let { o ->
        PlanTree(
            nodes = o.arr("nodes").orEmpty().mapNotNull { node ->
                val n = node as? JsonObject ?: return@mapNotNull null
                PlanNode(
                    id = n.string("id") ?: return@mapNotNull null,
                    title = n.string("title") ?: return@mapNotNull null,
                    summary = n.string("summary"),
                )
            },
            edges = o.arr("edges").orEmpty().mapNotNull { edge ->
                val e = edge as? JsonObject ?: return@mapNotNull null
                val from = e.string("from") ?: return@mapNotNull null
                val to = e.string("to") ?: return@mapNotNull null
                PlanEdge(from = from, to = to)
            },
            version = o.int("version") ?: 0,
        )
    }

    fun turnUsage(text: String): ContractTurnUsage {
        val o = json.parseToJsonElement(text).jsonObject
        return ContractTurnUsage(
            id = o.string("id").orEmpty(),
            messageId = o.string("messageId").orEmpty(),
            at = o.string("at").orEmpty(),
            model = o.string("model").orEmpty(),
            steps = o.arr("steps").orEmpty().mapNotNull { (it as? JsonObject)?.let(::callUsage) },
        )
    }

    private fun callUsage(o: JsonObject): CallUsage = CallUsage(
        inputTokens = o.long("inputTokens"),
        outputTokens = o.long("outputTokens"),
        cacheReadTokens = o.long("cacheReadTokens"),
        cacheWriteTokens = o.long("cacheWriteTokens"),
        cacheWrite1hTokens = o.long("cacheWrite1hTokens"),
        reasoningTokens = o.long("reasoningTokens"),
    )

    fun extractionRunUsage(text: String): ContractExtractionRunUsage {
        val o = json.parseToJsonElement(text).jsonObject
        val stages = o.obj("stages")
        return ContractExtractionRunUsage(
            startedAt = o.long("startedAt") ?: 0L,
            at = o.string("at").orEmpty(),
            durationMs = o.long("durationMs") ?: 0L,
            stages = ExtractionStages(
                extractor = stageUsage(stages?.obj("extractor")),
                auditor = stageUsage(stages?.obj("auditor")),
            ),
            stats = o.obj("stats")?.let { s ->
                EmissionStats(nodes = s.long("nodes") ?: 0L, chains = s.long("chains"), droppedChains = s.long("droppedChains"))
            },
        )
    }

    private fun stageUsage(o: JsonObject?): ExtractionStageUsage = ExtractionStageUsage(
        model = o?.string("model").orEmpty(),
        steps = o?.arr("steps").orEmpty().mapNotNull { (it as? JsonObject)?.let(::callUsage) },
    )

    private fun imageMimeType(wire: String): ImageMimeType = when (wire) {
        "image/png" -> ImageMimeType.PNG
        "image/jpeg" -> ImageMimeType.JPEG
        else -> error("unsupported image mime type: $wire")
    }
}

// ─── JSON field helpers ──────────────────────────────────────────────────

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

private fun JsonObject.strings(key: String): List<String> =
    arr(key).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
