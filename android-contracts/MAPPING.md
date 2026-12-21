# TS → Kotlin contract mapping (PR-2)

Base SHA: `0f4252e283bce5b37b1f91fe8e6f505287e307d5`
Plan: `docs/android-port-plan.md`, PR-2 "Core contracts port".
Scope of this slice: create `android-contracts/` only. Web sources are read-only reference.

Kotlin package: `learnharness.contracts`. This is a placeholder until PR-1 pins the
Android `applicationId`/namespace; renaming a package is mechanical and safe.

No Gradle module or test sources are added in this slice. PR-2 depends on PR-1's
Android scaffold, which is a separate slice; the Kotlin sources here are library
code intended to be wired into that build, and the fixture test plan below is
what the real tests must implement. The sources do compile: see Verification.

## What was ported

| Kotlin file | Mirrors | Contents |
|---|---|---|
| `src/Common.kt` | shared vocabulary | `ModelRef`, `ThinkingLevel`, `CacheRetention`, `Phase3` |
| `src/Plan.kt` | `src/core/contracts/plan.ts` | `PlanNode`, `PlanEdge`, `PlanTree`, `PlanNodeStatus` |
| `src/Graph.kt` | `src/core/contracts/graph.ts` | `EmissionStats` only (carried by `ExtractionRunUsage.stats`) |
| `src/ChatRecords.kt` | `src/core/contracts/chat.ts`, `src/core/native-messages.ts` | chat record, usage logs, side chats, summaries, plan block, the `LhMessage` union |
| `src/Settings.kt` | `src/core/settings.ts`, appearance/theme/search/dictation/file-access types | the settings delta record, its sections, enums and factory defaults |
| `src/Events.kt` | `src/core/events.ts` | the SSE vocabulary as an enum + sealed event hierarchy + listener bus |
| `src/Platform.kt` | `src/core/keyboard.ts`, `src/core/coverage.ts` | Kotlin substitutes for the two known impurities |

Statuses: **PORTED** (exists in this slice), **DEFERRED** (owned by a later PR;
reason names it), **DROPPED** (not part of the Android port).

## `src/core/contracts/plan.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `PlanNode` | `PlanNode` | PORTED | stored in `ChatRecord.tree` |
| `PlanEdge` | `PlanEdge` | PORTED | stored in `ChatRecord.tree` |
| `PlanTree` | `PlanTree` | PORTED | stored in `ChatRecord.tree` |
| `PlanNodeStatus` | `PlanNodeStatus` (enum) | PORTED | wire values `current` / `visited` / `upcoming` preserved |
| `DerivedPlanStatuses` | — | DEFERRED | PR-5: transcript projection over view parts and plugin-question annotations |
| `PlanToolResult` | — | DEFERRED | PR-5: tool-execution layer |

Functions `derivedNodeStatus`, `derivePlanStatuses`, `derivePlanStatusesLh`: DEFERRED to PR-5 with the types above.

## `src/core/contracts/graph.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `GraphEdge` | — | DEFERRED | PR-7 (graph basics): derived canvas arrows |
| `GraphChain` | — | DEFERRED | PR-3 (persistence): ledger record |
| `EmissionStats` | `EmissionStats` | PORTED | referenced by `ExtractionRunUsage.stats` in the chat record |
| `ProvenancePoint` | — | DEFERRED | PR-3: ledger record |
| `NotesSource` | — | DEFERRED | PR-3: source record |
| `NamingRunStats` | — | DEFERRED | PR-7: cluster naming |
| `GraphNode` | — | DEFERRED | PR-3: ledger record |
| `SessionCheckpoint` | — | DEFERRED | PR-3: ledger record |
| `CoverageEntry` | — | DEFERRED | PR-3: coverage ledger |
| `ExtractedProposition` | — | DEFERRED | PR-7: extraction pipeline |
| `ExtractedChain` | — | DEFERRED | PR-7: extraction pipeline |
| `SessionFindings` | — | DEFERRED | PR-7: extraction pipeline |
| `IdentityLink` | — | DEFERRED | PR-7: auditor output |
| `AuditVerdicts` | — | DEFERRED | PR-7: auditor output |
| `Cluster` | — | DEFERRED | PR-7: derived snapshot |
| `GraphSnapshot` | — | DEFERRED | PR-7: derived snapshot |
| `Position` | — | DEFERRED | PR-3: positions ledger |

Constants/functions `CURRENT_GRAPH_FORMAT_VERSION`, `TITLE_MAX_CHARS`, `titleFromPrompt`: DEFERRED to PR-3/PR-7 with their owning shapes.

## `src/core/contracts/chat.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ChatKind` | `ChatKind` (enum) | PORTED | absent record field still reads as teach via `ChatRecord.effectiveKind()` |
| `ChatRecord` | `ChatRecord` | PORTED | core chat record |
| `ChatSettings` | `ChatSettings` | PORTED | per-chat model/thinking override |
| `ExtractionStageUsage` | `ExtractionStageUsage` | PORTED | usage log |
| `ExtractionRunUsage` | `ExtractionRunUsage` | PORTED | usage log |
| `SideChatAnchor` | `SideChatAnchor` | PORTED | side threads |
| `SideChatMessage` | `SideChatMessage` | PORTED | side threads |
| `SideChatThread` | `SideChatThread` | PORTED | side threads |
| `CallUsage` | `CallUsage` | PORTED | money channel |
| `TurnUsage` | `TurnUsage` | PORTED | money channel |
| `PlanBlockData` | `PlanBlockData` (+ `PlanBlockNode`, `PlanBlockKind`) | PORTED | plan block UI history |
| `ChatSummary` | `ChatSummary` | PORTED | session list shape |
| `ChatListItem` | `ChatListItem` | PORTED | modeled by composition (`summary` + live flags): Kotlin data classes cannot extend |
| `ImageSnapshot` | `ImageSnapshot` (+ `ImageMimeType`) | PORTED | learner images |
| `ShowImageDetails` | `ShowImageDetails` | PORTED | learner images |
| `ArtifactPartProps` | — | DROPPED | React/DOM renderer prop; Android renderers are Compose primitives defined in PR-5 |

Constants: `CURRENT_CHAT_VERSION` is PORTED (`CURRENT_CHAT_VERSION = 2`, plus `LEGACY_CHAT_VERSION = 1` for the unstamped read path). `HANDOFF_TEXT`, `THINKING_LABEL`, `CONCLUDE_ACK_TEXT`, `NEXT_PROBLEM_TEXT`, `COMPACTED_HISTORY_HEADER` are DEFERRED to the PR-0-chosen agent runtime / PR-5: they are model-facing prompt text, not record shape.

## `src/core/contracts/jobs.ts`

All job contracts are DEFERRED to PR-5 (job cards, runner, continuation) except plugin-owned pieces, which are DEFERRED to PR-9.

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `BuiltinJobKind` | — | DEFERRED | PR-5 |
| `JobKind` | — | DEFERRED | PR-5 |
| `PluginJobMetadata` | — | DEFERRED | PR-9 (plugin workers) |
| `JobResult` | — | DEFERRED | PR-5 (plugin member: PR-9) |
| `JobStatus` | — | DEFERRED | PR-5 |
| `JobRecord` | — | DEFERRED | PR-5; persistence adapter in PR-3 |
| `DispatchJobStatus` | — | DEFERRED | PR-5 |
| `JobUsage` | — | DEFERRED | PR-5 |
| `UsageStepLike` | — | DEFERRED | PR-5 |
| `ResearchToolInput` | — | DEFERRED | PR-5 |
| `ResearchResult` | — | DEFERRED | PR-5 |
| `DemoToolInput` | — | DEFERRED | PR-5 |
| `DemoResult` | — | DEFERRED | PR-5 |
| `VisualToolInput` | — | DEFERRED | PR-5 |
| `VisualResult` | — | DEFERRED | PR-5 |
| `PdfToolInput` | — | DEFERRED | PR-5 |
| `PdfResult` | — | DEFERRED | PR-5 |
| `SubagentResultMeta` | — | DEFERRED | PR-5 |
| `SubagentArtifactData` | — | DEFERRED | PR-5 |
| `SteerDetails` | — | DEFERRED | PR-5 |
| `SteerMessage` | — | DEFERRED | PR-5 (it is `LhMarkerMessage`, already ported) |

## `src/core/contracts/probe.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ProbeStrand` | — | DEFERRED | PR-5: probe phase |
| `ProbeAssessment` | — | DEFERRED | PR-5: probe phase |
| `ProbeDoneInput` | — | DEFERRED | PR-5: probe phase |
| `ProbeDoneResult` | — | DEFERRED | PR-5: probe phase |

## `src/core/contracts/models.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ModelCatalogEntry` | — | DEFERRED | PR-4: model catalog and picker |
| `CatalogDefaults` | — | DEFERRED | PR-4 |
| `RolePins` | — | DEFERRED | PR-4 |
| `SlotPins` | — | DEFERRED | PR-4 |
| `ModelCatalogResponse` | — | DEFERRED | PR-4 |
| `ModelCatalogRefreshOutcome` | — | DEFERRED | PR-4 |
| `ModelCatalogRefreshResponse` | — | DEFERRED | PR-4 |
| `CatalogProvider` | — | DEFERRED | PR-4 |

## `src/core/contracts/model-catalog-http.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ModelCatalogHttpResponse` | — | DEFERRED | PR-4 |
| `ModelCatalogHttpRefreshResponse` | — | DEFERRED | PR-4 |

## `src/core/contracts/claude-code.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ClaudeCodeStatus` | — | DROPPED | Claude Code is a local CLI and does not port; the plan excludes CLI providers permanently |

## `src/core/contracts/antigravity.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `AntigravityStatus` | — | DROPPED | Antigravity is a local CLI/ACP binary and does not port |

## `src/core/contracts/chatgpt.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ChatGPTStatus` | — | DROPPED | Subscription OAuth lives in Electron main; PR-4 declares it out of scope for Android |
| `ChatGPTControlBridge` | — | DROPPED | same |

## `src/core/contracts/subscriptions.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `NativeSubscriptionProviderId` | — | DROPPED | Native subscription OAuth is out of scope for this port |
| `NativeSubscriptionLogicalId` | — | DROPPED | same |
| `SubscriptionPrompt` | — | DROPPED | same |
| `SubscriptionInteraction` | — | DROPPED | same |
| `NativeSubscriptionStatus` | — | DROPPED | same |
| `NativeSubscriptionSnapshot` | — | DROPPED | same |
| `NativeSubscriptionScope` | — | DROPPED | same |
| `NativeSubscriptionControlBridge` | — | DROPPED | same |

## `src/core/ports.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `PluginAgentRecordStore` | — | DEFERRED | PR-9: plugin-owned storage |
| `PluginTaskRecordStore` | — | DEFERRED | PR-9: plugin-owned storage |
| `ChatWriteOptions` | — | DEFERRED | PR-3: persistence adapters |
| `ChatStore` | — | DEFERRED | PR-3 |
| `GraphStore` | — | DEFERRED | PR-3 |
| `SourceOrganizationStore` | — | DEFERRED | PR-3 |
| `CreateJobInit` | — | DEFERRED | PR-3 |
| `JobPatch` | — | DEFERRED | PR-3 |
| `JobStore` | — | DEFERRED | PR-3 |
| `SettingsStore` | — | DEFERRED | PR-3 |
| `ThemeStore` | — | DEFERRED | PR-3 |
| `PromptOverrideStore` | — | DEFERRED | PR-3 |
| `AuthStore` | — | DEFERRED | PR-3 (Keystore-backed implementation) |

## `src/core/settings.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `BackgroundModelRole` | `BackgroundModelRole` (enum) | PORTED | wire names preserved (`demoBuilder`, `sideQuestion`, …) |
| `RoleModelOverride` | `RoleModelOverride` | PORTED | delta shape |
| `ModelSlotName` | `ModelSlotName` (enum) | PORTED | |
| `ModelsNotConfigured` | — | DEFERRED | PR-4: provider refusal envelope |
| `ProviderKeyMissing` | — | DEFERRED | PR-4: provider refusal envelope |
| `ModelSlot` | `ModelSlot` | PORTED | delta shape |
| `ModelsSettings` | `ModelsSettings` | PORTED | includes `configured` (the `slotsConfigured` fold) and `get(slot)` |
| `CustomModel` | `CustomModel` | PORTED | delta shape |
| `CustomModelOverride` | `CustomModelOverride` | PORTED | delta shape |
| `CustomProviderSettings` | `CustomProviderSettings` | PORTED | delta shape |
| `GeneralSettings` | `GeneralSettings` | PORTED | delta shape |
| `DictationSettings` | `DictationSettings` | PORTED | `language` is `String` here; the language catalog is PR-8 |
| `AgentSettings` | `AgentSettings` | PORTED | delta shape |
| `MdRenderingSettings` | `MdRenderingSettings` | PORTED | delta shape |
| `DisclosureKind` | `DisclosureKind` (enum) | PORTED | |
| `AppearanceSettings` | `AppearanceSettings` | PORTED | desktop token names preserved (see Theme tokens) |
| `GraphSettings` | `GraphSettings` | PORTED | delta shape |
| `CompactionSettings` | `CompactionSettings` | PORTED | delta shape |
| `UserSettings` | `UserSettings` | PORTED | unknown top-level keys ride in `extra` |
| `FactorySettings` | `FactorySettings` (+ `ResolvedAppearance`, `ResolvedMdRendering`, `ResolvedGraph`, `ResolvedCompaction`) | PORTED | `FACTORY_SETTINGS` value included |

Constants: `CURRENT_SETTINGS_VERSION`, `DEFAULT_THINKING_ORDER`, `FACTORY_SETTINGS`, `EXTRACTION_CHUNK_TOKENS_FLOOR`, `COMPACTION_THRESHOLD_FLOOR`, `TRANSCRIPT_WIDTH_MIN_REM` / `MAX` / `STEP` are PORTED. `BACKGROUND_MODEL_ROLES`, `MODEL_SLOTS`, `CACHE_RETENTIONS`, `DISCLOSURE_KINDS` are represented by the enums' `values()`. `DISCLOSURES` (carries keyboard `KeyAction` bindings) is DEFERRED to PR-6. `MODELS_NOT_CONFIGURED_CODE` and `PROVIDER_KEY_MISSING_CODE` are DEFERRED to PR-4.

Functions: `sanitizeUserSettings` and every section sanitizer (`sanitizeGeneral`, `sanitizeAgent`, `sanitizeAppearance`, `sanitizeGraph`, `sanitizeCompaction`, `sanitizeModels`, `sanitizeCustomProvider`, `sanitizeCustomModelOverrides`, `sanitizeDictationSettings`, `sanitizeHexOrNull`, `isHexColor`, `isTranscriptMaxWidth`), `normalizeBaseUrl`, `parseModelIds`, `customProviderUsable`, `modelsNotConfigured`, `isModelsRefusal`, `providerKeyMissing`, `isProviderKeyRefusal`, `ModelsNotConfiguredError`, `ProviderKeyMissingError` are DEFERRED to PR-6 (PR-4 for the refusal envelopes). `slotsConfigured` is folded into `ModelsSettings.configured`.

## `src/core/settings-resolution.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `EffectiveSlot` | — | DEFERRED | PR-6: resolved settings view (PR-4 consumes model resolution first) |
| `EffectiveModelSpec` | — | DEFERRED | PR-6 |
| `EffectiveAppearance` | — | DEFERRED | PR-6; equals `ResolvedAppearance`, already declared for the factory shape |
| `EffectiveSettings` | — | DEFERRED | PR-6 |

Functions `resolveExpandByDefault`, `resolveConversationSpec`, `resolveSideQuestionSpec`, `resolveRoleSpec`, `resolveSlot`, `resolveModelSpec`, `resolveSettings`, `extractionEnabled`, `renderingEnabled`, `graphToolsEnabled`: DEFERRED to PR-6 (the conversation/side-question/model chain to PR-4).

## `src/core/view.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `LhViewPart` | — | DEFERRED | PR-5: session projection |
| `LhViewMessage` | — | DEFERRED | PR-5 |
| `LiveExecution` | — | DEFERRED | PR-5 |
| `LiveTurnState` | — | DEFERRED | PR-5 |

`projectView` and the marker projections: DEFERRED to PR-5.

## `src/core/events.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ServerEvents` (payload map) | `ServerEvent` (sealed interface with one subtype per event) | PORTED | the TS mapped type is distributed into a sealed hierarchy so subtype narrowing narrows the payload |
| `ServerEventType` | `ServerEventType` (enum) | PORTED | all 12 wire names preserved, `ALL` keeps the runtime list |
| `ServerEvent` | `ServerEvent` | PORTED | |
| `ServerEventListener` | `ServerEventListener` (fun interface) | PORTED | |

Functions `subscribe` / `emit`: PORTED as `ServerEventBus` methods. The TS `globalThis` listener set exists to defeat duplicate JS module instances; on Android one bus lives in the app container (PR-5 wiring), so no global is needed. Plugin-scoped payloads stay opaque (`Any?`) until PR-9.

## `src/core/native-messages.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `LhMarkerMessage` | `LhMarkerMessage` (+ `MarkerType` lookup enum) | PORTED | `customType` stays a raw String so an older build never loses a newer marker; `markerType` gives the known set |
| `LhMessage` | `LhMessage` (sealed interface: `LhUserMessage`, `LhAssistantMessage`, `LhToolResultMessage`, `LhMarkerMessage`) | PORTED | the record's message union |
| `QuestionCall` | — | DEFERRED | PR-5: question dock |
| `PluginQuestionCall` | — | DEFERRED | PR-9: plugin questions |
| `GraphContextPick` | — | DEFERRED | PR-5: practice graph-context marker |
| `RequestCause` | — | DEFERRED | PR-5: turn cause reconstruction |
| `ReconstructedCause` | — | DEFERRED | PR-5 |
| `NativeInputCause` | — | DEFERRED | PR-5 |

Native pi message members (`UserMessage`, `AssistantMessage`, `ToolResultMessage`, their content blocks and `Usage`) are modeled by the `Lh*` message/block/usage classes. Provider-owned discriminators (`stopReason`, block kind, marker name) stay raw strings; app-owned closed vocabularies are enums. Scan/fold helpers (`toLlmMessages`, `needsContinuation`, `pendingQuestionOf`, …): DEFERRED to PR-5.

## `src/core/phases.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `Phase3` | `Phase3` (enum) | PORTED | used by `ChatSummary.phase` |
| `PhaseMessage` | — | DEFERRED | PR-5: the phase scan runs over the projected view |

Functions `phaseAt3`, `teachStepIndex`, `phaseTimeline`, `phaseAt3Lh`: DEFERRED to PR-5.

## `src/core/pending.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `PendingToolCall` | — | DEFERRED | PR-5: question dock |
| `PendingQuestion` | — | DEFERRED | PR-5 |
| `EnabledTools` | — | DEFERRED | PR-5: tool registry |

`QUESTION_TOOLS`, `JOB_TOOLS`, `TOGGLEABLE_TOOLS`, `WRITABLE_TOOL_KEYS`, `QUERY_SESSIONS_TOOL`, `toolQuestionKind`, `filterEnabledTools`, `findPendingToolCall`, `toolActivityLabel`, `streamingToolActivity`: DEFERRED to PR-5.

## `src/core/themes.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `ThemeMode` | — | DEFERRED | PR-6: theme import and rendering |
| `RenderedMode` | — | DEFERRED | PR-6 |
| `ThemeColorKey` | `ThemeColorKey` (enum) | PORTED | all 12 desktop token names in `THEME_COLOR_KEYS` order |
| `ThemeColors` | `ThemeColors` (typealias) | PORTED | `Map<ThemeColorKey, String>` |
| `ColorOverrideKey` | `ColorOverrideKey` (enum) | PORTED | all 9 desktop `COLOR_OVERRIDE_KEYS` names |
| `AppearanceColorOverrides` | `AppearanceColorOverrides` (typealias) | PORTED | `Map<ColorOverrideKey, String?>`; explicit null preserved per key |
| `ThemeFile` | — | DEFERRED | PR-6 |
| `Theme` | — | DEFERRED | PR-6 |

`parseThemeFile`, `sanitizeThemeFile`, `themeIdFromName`, `isThemeId`, `BUILTIN_THEMES`, `DEFAULT_THEME`, `isBuiltinThemeId`, `resolveTheme`, `effectiveColors`, `shiftHex`, `themeVars`, `exportThemeFile`: DEFERRED to PR-6.

## `src/core/search.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `SearchHit` | — | DEFERRED | PR-5: research/search tool |
| `SearchEngineId` | `SearchEngineId` (enum) | PORTED | needed by `AgentSettings.search`; all 6 wire ids |
| `SearchProvider` | — | DEFERRED | PR-5 |
| `SearchStatus` | — | DEFERRED | PR-5 |

## `src/core/dictation.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `DictationEngineId` | `DictationEngineId` (enum) | PORTED | needed by `DictationSettings.engine`; `parakeet` kept readable though it does not port |
| `GroqDictationModel` | `GroqDictationModel` (enum) | PORTED | needed by `DictationSettings.groqModel` |
| `DictationLanguage` | `String` field | DEFERRED | PR-8: the ~150-code catalog and its validation belong to the dictation port |

Engine tables, `isDictationEngineId`, `isGroqDictationModel`, `isDictationLanguage`, `selectedDictationEngine`, `batchDictationLanguageHint`, `deepgramListenUrl`: DEFERRED to PR-8.

## `src/core/file-access.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `FileAccessSettings` | `FileAccessSettings` | PORTED | needed by `AgentSettings.fileAccess` |
| `FileAccessSettingsResult` | — | DEFERRED | PR-6: strict settings parser (security-sensitive) |

`isFileAccessFolder`, `parseFileAccessSettings`: DEFERRED to PR-6.

## `src/core/keyboard.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `KeyAction` | — | DEFERRED | PR-6: keymap settings |
| `KeyScope` | — | DEFERRED | PR-6 |
| `KeyActionDef` | — | DEFERRED | PR-6 |
| `KeymapAction` | — | DEFERRED | PR-6 |
| `KeymapOverrides` | — | DEFERRED | PR-6 |

The localStorage impurity is addressed now: `KeyValueStore`, `InMemoryKeyValueStore`, `KeymapStorageKeys` in `Platform.kt`. `KEYBOARD_ACTIONS`, `loadOverrides`, `saveOverrides`, `effectiveKeymap`, and the DOM-event helpers: DEFERRED to PR-6 (the DOM event helpers are DROPPED with the desktop keyboard registry, per PR-5's desktop-only surface list).

## `src/core/coverage.ts`

| TS export | Kotlin | Status | Reason / owner |
|---|---|---|---|
| `CoverageSlot` | — | DEFERRED | PR-5/PR-7: extraction coverage |
| `CoverageEntry` (re-export) | — | DEFERRED | PR-3: coverage ledger |

The `node:crypto` impurity is addressed now: `sha256Hex` in `Platform.kt`. `messageViewLines`, `teacherProseBlocks`, `viewTokens`, `messageFingerprint`, `coverageSlots`, `coveredSet`, `coverageOf`, `batchRuns`, `batchTag`: DEFERRED to the extraction work in PR-5/PR-7.

## Supporting external types

| TS type (source) | Kotlin | Status | Reason |
|---|---|---|---|
| `ThinkingLevel` (pi-agent-core) | `ThinkingLevel` (enum) | PORTED | used across chat and settings |
| `CacheRetention` (pi-ai) | `CacheRetention` (enum) | PORTED | used by `ModelSlot` |
| `UserMessage`, `AssistantMessage`, `ToolResultMessage`, `Usage`, content blocks (pi-ai) | `LhUserMessage`, `LhAssistantMessage`, `LhToolResultMessage`, `LhUsage`, `LhContentBlock` subtypes | PORTED | the chat record stores pi's own shapes |
| `ModelRole` (`config.ts`) | — | DEFERRED | PR-4: the role→slot table belongs to model resolution |
| `Model<Api>`, `Api` (pi-ai) | — | DEFERRED | PR-4: provider layer |
| `PluginQuestionAnnotationRead`, `PluginProblemSnapshot` (`tool-parts.ts`, `plugin-problems.ts`) | — | DEFERRED | PR-9: plugin questions and problems |

## Theme and appearance tokens

The Android UI replicates the desktop look with custom Compose primitives, so the
settings-side token names are preserved exactly, not renamed to Material roles:

- `ThemeColorKey` carries the 12 `THEME_COLOR_KEYS` from `src/core/themes.ts` in
  their original order: `background`, `accent`, `surface`, `bold`, `border`,
  `italic`, `text`, `code`, `textMuted`, `error`, `success`, `warning`.
- `ColorOverrideKey` carries the 9 `COLOR_OVERRIDE_KEYS`: `surface`, `border`,
  `text`, `textMuted`, `accent`, `code`, `error`, `success`, `warning`.
- `AppearanceSettings` keeps the desktop field structure: `theme` (id),
  `background`, `colors`, `fontFamily`, `proseFontSize`, `codeLigatures`,
  `sessionNameSerif`, `compactSessionList`, `transcriptMaxWidth`,
  `adaptiveQuestions`, `mdRendering` (`headingWeight`, `boldColor`,
  `italicColor`), `expandByDefault`.
- The renderer-side CSS custom properties in `app/globals.css` (`--lh-*` and the
  shadcn-style variables) are a PR-5/PR-6 rendering concern; they are not part
  of the contracts slice. `Theme`/`ThemeFile` structure arrives in PR-6 against
  the same names.

## Design decisions and divergences

1. **Delta absence.** TypeScript distinguishes an absent key from an explicit
   `null` (`background?: string | null`). Kotlin `String?` collapses both. The
   record uses that distinction only where resolution treats both identically
   (`?? factory`); per-color overrides keep explicit nulls inside the map. The
   round-trip nuance is documented in `Settings.kt`.
2. **Unknown top-level settings keys** are preserved in `UserSettings.extra`,
   mirroring the sanitizer's forward-compat rule. Section-level unknown keys are
   dropped upstream too (sections are reconstructed).
3. **Opaque JSON** (`details`, tool arguments, plugin payloads) is `Any?` until
   PR-3's JSON adapter supplies `JsonElement`.
4. **Numbers.** Token counts, timestamps and durations are `Long`; costs are
   `Double`; widths/heights/versions are `Int`.
5. **Enums vs raw strings.** Closed app vocabularies are enums with a `wire`
   value. Provider-owned/open discriminators (`stopReason`, `customType`, content
   block kind) stay raw strings so an older build reads a newer record without
   losing it.
6. **Data-class inheritance.** `ChatListItem extends ChatSummary` becomes
   composition (`val summary: ChatSummary`). The TS mapped type `ServerEvents`
   becomes a sealed hierarchy.
7. **No serialization annotations.** The domain stays dependency-free. The JSON
   adapter (kotlinx.serialization or Moshi) and its annotations land with PR-3's
   persistence adapters; tests can mirror these classes with DTOs until then.
8. **Kotlin version target.** Written for Kotlin 1.9+ (`sealed interface`,
   `fun interface`, `enum.values()`; no `data object`).

## Known impurities and Kotlin substitutes

| Source | Impurity | Kotlin substitute | Location |
|---|---|---|---|
| `src/core/keyboard.ts` | `window.localStorage` for keymap overrides (`lh:keymap`) and a `window` change event | `KeyValueStore` seam (`InMemoryKeyValueStore` for tests); the Android implementation is DataStore-backed in PR-6. `KeymapStorageKeys` keeps the exact storage key. | `Platform.kt` |
| `src/core/coverage.ts` | `node:crypto` `createHash("sha256")` | `sha256Hex(text)` using `java.security.MessageDigest("SHA-256")` (a JDK/Android platform API, not an Android framework type) | `Platform.kt` |

Related JS-ism, not listed as an impurity in the plan: `events.ts` `globalThis`
listener set is replaced by an app-scoped `ServerEventBus` (no global needed on
Android). The `window`-event half of the keyboard module is dropped with the
desktop keyboard registry (PR-5/PR-6).

## Golden-fixture test plan

Reference: `tests/fixtures/golden-data/README.md` (the fixtures are verbatim real
records; `tests/golden-fixtures.test.ts` is the web path that reads them through
production stores). The Kotlin tests live in the PR-2 test source set of the
PR-1 module and use a JSON adapter with `ignoreUnknownKeys = true`.

### Required for PR-2

| Fixture | Test | Assertions |
|---|---|---|
| `tests/fixtures/golden-data/settings.json` | `SettingsGoldenTest` | Decodes to `UserSettings`: `version == 1`; `agent?.tools?.get("explain") == false`; all three `ModelsSettings` slots carry `ModelRef("openrouter", …)` and `ThinkingLevel.LOW`; `compaction?.thresholdTokens == 50000`; `extra.isEmpty()`. Sanitizer assertions are PR-6. |
| `tests/fixtures/golden-data/chats/chat_mv27rrra_feff23b6.json` | `ChatRecordGoldenTest.teachMaster` | `id`/`title`/`createdAt`/`updatedAt` match the file; `version == null` (legacy unstamped read path); `kind == null` and `effectiveKind() == ChatKind.TEACH`; `tree != null` with non-empty nodes/edges and a `version`; `turns.size == 25`; `settings?.model == ModelRef("openrouter", "deepseek/deepseek-v4.1-flash")` and `settings?.thinkingLevel == ThinkingLevel.LOW`; marker coverage contains `PROBE_HANDOFF` (1), `PLAN_BLOCK` (2), `COMPACTION` (1), `SUBAGENT_STEER` (4), `SUBAGENT_ABORT` (2); message roles include user, assistant, toolResult, custom; every assistant has `usage.cost`; `extractions.isEmpty()`. |
| `tests/fixtures/golden-data/chats/chat_mv293wv5_10656952.json` | `ChatRecordGoldenTest.practiceLifecycle` | Decodes to `ChatRecord`; `kind == ChatKind.PRACTICE` and `effectiveKind() == ChatKind.PRACTICE`; marker coverage contains `GRAPH_CONTEXT` (1), `PRACTICE_THINKING` (2), `PRACTICE_NEXT` (1), `PROBLEM_DISMISSED` (1); `turns.size == 5`; `tree == null`. |

The SSE vocabulary has no fixture file: `ServerEventTypeTest` asserts
`ServerEventType.ALL.map { it.wire }` equals the 12 names of
`SERVER_EVENT_TYPES` in `src/core/events.ts` (hard-coded expected list), and one
construction test per payload subtype pins the fields.

### Explicitly NOT loaded by PR-2

| Fixture | Why not | Owner |
|---|---|---|
| `graph/nodes.jsonl`, `chains.jsonl`, `sessions.jsonl`, `coverage.jsonl`, `sources.json`, `positions.json`, `render-settings.json` | graph ledger types are deferred | PR-3 (ledger persistence), PR-7 (graph views) |
| `jobs/job_*.json` | job contracts are deferred | PR-5 |

Failing fixtures are listed in the PR, never silently skipped. Per the plan's
perf box: time decode + projection of the three required fixtures on the JVM,
measure the same fixtures through `npm test` on trunk first, and fail if the
per-record projection is more than 5× slower.

## Verification

Recorded on this machine at the base SHA:

- `java -version` (the `java` on PATH, `/usr/bin/java`) →
  `The operation couldn't be completed. Unable to locate a Java Runtime. Please visit http://www.java.com for information on installing Java.` (exit 1; no system JDK registered).
- `kotlinc -version` → `zsh:1: command not found: kotlinc` (exit 127; no `kotlinc` on PATH).
- A Homebrew JDK exists outside PATH: `/opt/homebrew/opt/openjdk@17/bin/java -version` →
  `openjdk version "17.0.21.1" 2026-11-17` / `OpenJDK Runtime Environment Homebrew (build 17.0.21.1+0)` / `OpenJDK 64-Bit Server VM Homebrew (build 17.0.21.1+0, mixed mode, sharing)`.
- A Kotlin 2.1.0 compiler ships inside `kotlin-language-server`; the sources were compiled with it:
  `java -cp "$LIB/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -classpath "$LIB/kotlin-stdlib-2.1.0.jar" -jvm-target 17 -d "$OUT" android-contracts/src`
  where `$LIB=/opt/homebrew/Cellar/kotlin-language-server/1.3.13/libexec/lib` → **compile exit 0, 114 classes emitted**.
- A runtime smoke test over the compiled classes (enum wires, event bus subscribe/emit/unsubscribe, `ChatRecord.effectiveKind`, version refusal, factory defaults, `sha256Hex("abc")`, keymap store) printed `SMOKE OK` (exit 0). It lives in the session temp dir, not the repo.
- Fixture tests were NOT run: no test sources or Gradle module exist in this slice (PR-1 scaffold absent). The plan above is the specification for them.
- Android framework import check: `grep -rnE "^(import )?(android|androidx)\." android-contracts/src` → no matches (exit 1). The only platform import in the slice is `java.security.MessageDigest` in `Platform.kt`.
