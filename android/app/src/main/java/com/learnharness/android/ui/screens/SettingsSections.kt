package com.learnharness.android.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.LhDivider
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.monoStyle
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.AgentSectionView
import dev.learnharness.android.session.DictationSectionView
import dev.learnharness.android.session.GraphSectionView
import dev.learnharness.android.session.ProviderKeyView
import dev.learnharness.android.session.RoleOverrideView
import dev.learnharness.android.session.SettingsUiState
import learnharness.contracts.BackgroundModelRole
import learnharness.contracts.DictationEngineId
import learnharness.contracts.ThinkingLevel
import java.util.Locale

/**
 * The settings sections this slice ports from `components/settings/`, in the
 * app's own design system: [LhText], [LhPressable], [LhDivider] and the
 * desktop tokens. There is no Material component, every row is at least a
 * 48dp touch target, and the composables own no settings state - they render
 * the [SettingsUiState] views and report intent through callbacks.
 *
 * Four sections, one composable each:
 *
 * - [AgentSettingsSection] - the concurrency budget and the background-role
 *   model/thinking overrides (`agent-section.tsx`),
 * - [ModelsAndKeysSection] - provider key presence, set and remove
 *   (`keys-section.tsx`); the row only ever shows a masked line, and the
 *   pasted draft never leaves the field's local state,
 * - [GraphSettingsSection] - the extraction master switch and the display-only
 *   rendering switch (`appearance-section.tsx` GraphSection),
 * - [DictationSettingsSection] - the engine choice and language hint
 *   (`dictation-settings.tsx`).
 *
 * [SettingsSections] stacks all four for a settings screen body.
 */
@Composable
fun SettingsSections(
    state: SettingsUiState,
    onConcurrencyCommit: (String) -> Unit,
    onRoleModelCommit: (BackgroundModelRole, String, String) -> Unit,
    onRoleThinkingPick: (BackgroundModelRole, ThinkingLevel?) -> Unit,
    onProviderKeySave: (String, String) -> Unit,
    onProviderKeyRemove: (String) -> Unit,
    onGraphEnabledChange: (Boolean) -> Unit,
    onGraphRenderingChange: (Boolean) -> Unit,
    onDictationEnginePick: (String) -> Unit,
    onDictationLanguageCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        state.error?.let { message ->
            val palette = lhPalette()
            LhText(
                text = message,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
                style = uiStyle(LhType.sm, palette.error),
            )
        }
        AgentSettingsSection(
            agent = state.agent,
            onConcurrencyCommit = onConcurrencyCommit,
            onRoleModelCommit = onRoleModelCommit,
            onRoleThinkingPick = onRoleThinkingPick,
        )
        LhDivider()
        ModelsAndKeysSection(
            keys = state.providerKeys,
            onSaveKey = onProviderKeySave,
            onRemoveKey = onProviderKeyRemove,
        )
        LhDivider()
        GraphSettingsSection(
            graph = state.graph,
            onEnabledChange = onGraphEnabledChange,
            onRenderingChange = onGraphRenderingChange,
        )
        LhDivider()
        DictationSettingsSection(
            dictation = state.dictation,
            onEnginePick = onDictationEnginePick,
            onLanguageCommit = onDictationLanguageCommit,
        )
        Spacer(Modifier.height(110.dp))
    }
}

// ─── agent ────────────────────────────────────────────────────────────────

/** Concurrency plus one editor per background role. */
@Composable
fun AgentSettingsSection(
    agent: AgentSectionView,
    onConcurrencyCommit: (String) -> Unit,
    onRoleModelCommit: (BackgroundModelRole, String, String) -> Unit,
    onRoleThinkingPick: (BackgroundModelRole, ThinkingLevel?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionHeader("Agent")
        var concurrency by remember(agent.workerRequestConcurrency) {
            mutableStateOf(agent.workerRequestConcurrency.toString())
        }
        SettingsRow(
            label = "Concurrent worker requests",
            hint = "Maximum simultaneous background-worker requests. Direct conversations are not limited.",
        ) {
            SettingsTextField(
                value = concurrency,
                onValueChange = { concurrency = it },
                placeholder = agent.workerRequestConcurrency.toString(),
                modifier = Modifier.width(96.dp),
                keyboardType = KeyboardType.Number,
                onCommit = { onConcurrencyCommit(concurrency) },
            )
        }
        BackgroundModelRole.entries.forEach { role ->
            RoleEditor(
                role = role,
                override = agent.role(role),
                onModelCommit = onRoleModelCommit,
                onThinkingPick = onRoleThinkingPick,
            )
        }
    }
}

/** One role: provider/model fields and the thinking chips. */
@Composable
private fun RoleEditor(
    role: BackgroundModelRole,
    override: RoleOverrideView,
    onModelCommit: (BackgroundModelRole, String, String) -> Unit,
    onThinkingPick: (BackgroundModelRole, ThinkingLevel?) -> Unit,
) {
    val palette = lhPalette()
    var provider by remember(override.provider) { mutableStateOf(override.provider) }
    var modelId by remember(override.modelId) { mutableStateOf(override.modelId) }
    Column(Modifier.fillMaxWidth().padding(top = LhSpacing.x2)) {
        LhText(
            text = roleLabel(role).uppercase(Locale.ROOT),
            modifier = Modifier.padding(horizontal = LhSpacing.x4),
            style = uiStyle(
                LhType.xs,
                palette.mutedForeground,
                FontWeight.Medium,
                letterSpacing = LhTracking.wide,
            ),
        )
        Spacer(Modifier.height(LhSpacing.x1))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x4),
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsTextField(
                value = provider,
                onValueChange = { provider = it },
                placeholder = "Provider",
                modifier = Modifier.weight(1f),
                onCommit = { onModelCommit(role, provider, modelId) },
            )
            SettingsTextField(
                value = modelId,
                onValueChange = { modelId = it },
                placeholder = "Model",
                modifier = Modifier.weight(1f),
                onCommit = { onModelCommit(role, provider, modelId) },
            )
        }
        Spacer(Modifier.height(LhSpacing.x2))
        SettingsChoiceRow(
            choices = THINKING_CHOICES,
            selected = override.thinkingLevel?.wire ?: DEFAULT_CHOICE,
            onPick = { wire -> onThinkingPick(role, ThinkingLevel.fromWire(wire)) },
        )
        Spacer(Modifier.height(LhSpacing.x3))
    }
}

// ─── models and keys ─────────────────────────────────────────────────────

/** One expandable row per provider key; the masked status is all that shows. */
@Composable
fun ModelsAndKeysSection(
    keys: List<ProviderKeyView>,
    onSaveKey: (String, String) -> Unit,
    onRemoveKey: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionHeader("Models and keys")
        LhText(
            text = "Keys stay on this device. A saved key is never shown again.",
            modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x1),
            style = uiStyle(LhType.xs, lhPalette().mutedForeground),
        )
        var openRow by remember { mutableStateOf<String?>(null) }
        keys.forEach { key ->
            val expanded = openRow == key.info.envVar
            ProviderKeyRow(
                key = key,
                expanded = expanded,
                onToggle = { openRow = if (expanded) null else key.info.envVar },
                onSave = { value -> onSaveKey(key.info.envVar, value) },
                onRemove = { onRemoveKey(key.info.envVar) },
            )
        }
    }
}

@Composable
private fun ProviderKeyRow(
    key: ProviderKeyView,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val palette = lhPalette()
    var draft by remember(key.info.envVar, expanded) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        LhPressable(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LhDimens.chromeButton)
                    .padding(horizontal = LhSpacing.x4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                LhText(
                    text = key.info.label,
                    modifier = Modifier.weight(1f),
                    style = uiStyle(LhType.base, palette.foreground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LhText(
                    text = key.statusLine,
                    style = monoStyle(
                        if (key.present) palette.foreground else palette.mutedForeground,
                        LhType.xs,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                SettingsTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = if (key.present) "Paste a new key…" else "Paste key…",
                    onCommit = {
                        if (draft.isNotBlank()) {
                            onSave(draft)
                            draft = ""
                        }
                    },
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsTextAction(label = "Save", enabled = draft.isNotBlank()) {
                        onSave(draft)
                        draft = ""
                    }
                    if (key.present) {
                        SettingsTextAction(label = "Remove", tone = palette.error) { onRemove() }
                    }
                }
            }
        }
    }
}

// ─── graph ────────────────────────────────────────────────────────────────

/** The extraction master switch and the display-only rendering switch. */
@Composable
fun GraphSettingsSection(
    graph: GraphSectionView,
    onEnabledChange: (Boolean) -> Unit,
    onRenderingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionHeader("Graph")
        SettingsToggleRow(
            label = "Extraction",
            hint = "Off = the graph stops growing.",
            checked = graph.enabled,
            onCheckedChange = onEnabledChange,
        )
        SettingsToggleRow(
            label = "Graph rendering",
            hint = "Off = home shows the chains view.",
            checked = graph.rendering,
            onCheckedChange = onRenderingChange,
        )
    }
}

// ─── dictation ────────────────────────────────────────────────────────────

/** The engine choice (the desktop catalog) and the language hint. */
@Composable
fun DictationSettingsSection(
    dictation: DictationSectionView,
    onEnginePick: (String) -> Unit,
    onLanguageCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionHeader("Dictation")
        SettingsRow(
            label = "Engine",
            hint = "The transcription service the composer uses.",
        ) {}
        SettingsChoiceRow(
            choices = DICTATION_ENGINE_CHOICES,
            selected = dictation.engine.wire,
            onPick = onEnginePick,
        )
        var language by remember(dictation.language) { mutableStateOf(dictation.language) }
        SettingsRow(
            label = "Language",
            hint = "Language hint for the selected engine.",
        ) {
            SettingsTextField(
                value = language,
                onValueChange = { language = it },
                placeholder = "en",
                modifier = Modifier.width(120.dp),
                onCommit = { onLanguageCommit(language) },
            )
        }
    }
}

// ─── shared building blocks ───────────────────────────────────────────────

/** A quiet uppercase group label, the app's section language. */
@Composable
private fun SectionHeader(label: String) {
    val palette = lhPalette()
    LhText(
        text = label.uppercase(Locale.ROOT),
        modifier = Modifier.padding(
            start = LhSpacing.x4,
            end = LhSpacing.x4,
            top = LhSpacing.x6,
            bottom = LhSpacing.x2,
        ),
        style = uiStyle(
            LhType.xs,
            palette.mutedForeground,
            FontWeight.Medium,
            letterSpacing = LhTracking.widest,
        ),
    )
}

/** A 48dp-minimum label row with optional hint and trailing content. */
@Composable
private fun SettingsRow(
    label: String,
    hint: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = lhPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LhDimens.chromeButton)
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        Column(Modifier.weight(1f)) {
            LhText(
                text = label,
                style = uiStyle(LhType.base, palette.foreground),
            )
            if (hint != null) {
                Spacer(Modifier.height(LhSpacing.x1))
                LhText(
                    text = hint,
                    style = uiStyle(LhType.xs, palette.mutedForeground),
                )
            }
        }
        content()
    }
}

/** A whole-row toggle: the 48dp row is the target, the mark is the state. */
@Composable
private fun SettingsToggleRow(
    label: String,
    hint: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = lhPalette()
    LhPressable(
        onClick = { onCheckedChange(!checked) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            Column(Modifier.weight(1f)) {
                LhText(text = label, style = uiStyle(LhType.base, palette.foreground))
                if (hint != null) {
                    LhText(
                        text = hint,
                        style = uiStyle(LhType.xs, palette.mutedForeground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            ToggleMark(checked)
        }
    }
}

/** The switch graphic: a pill track with the knob on the active side. */
@Composable
private fun ToggleMark(checked: Boolean) {
    val palette = lhPalette()
    val pill = RoundedCornerShape(percent = 50)
    Row(
        modifier = Modifier
            .width(40.dp)
            .height(24.dp)
            .clip(pill)
            .background(if (checked) palette.foreground else palette.border)
            .padding(2.dp),
        horizontalArrangement = if (checked) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(pill)
                .background(if (checked) palette.background else palette.mutedForeground),
        )
    }
}

/** A bordered 48dp text field with a placeholder; commit fires on IME Done. */
@Suppress("DEPRECATION")
@Composable
private fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboardType: KeyboardType = KeyboardType.Text,
    onCommit: (() -> Unit)? = null,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        interactionSource = interactionSource,
        singleLine = true,
        textStyle = uiStyle(LhType.base, palette.foreground),
        cursorBrush = SolidColor(palette.foreground),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onCommit?.invoke() }),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(palette.background)
                    .border(
                        1.dp,
                        if (focused) palette.foreground.copy(alpha = 0.6f) else palette.border,
                        shape,
                    )
                    .heightIn(min = LhDimens.chromeButton)
                    .padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x2),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    LhText(
                        text = placeholder,
                        style = uiStyle(LhType.sm, palette.mutedForeground.copy(alpha = 0.7f)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                innerTextField()
            }
        },
    )
}

/** A bordered 48dp text action (Save / Remove / Retry). */
@Composable
private fun SettingsTextAction(
    label: String,
    enabled: Boolean = true,
    tone: Color? = null,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.sm)
    LhPressable(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        modifier = Modifier.border(1.dp, palette.border, shape),
        pressedColor = palette.accent,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x3),
            contentAlignment = Alignment.Center,
        ) {
            LhText(
                text = label,
                style = uiStyle(
                    LhType.sm,
                    when {
                        !enabled -> palette.mutedForeground.copy(alpha = 0.4f)
                        tone != null -> tone
                        else -> palette.foreground
                    },
                ),
            )
        }
    }
}

/** One choice in a [SettingsChoiceRow]. */
private data class SettingsChoice(val value: String, val label: String)

/** A horizontally scrolling row of 48dp choice pills; the selected one fills. */
@Composable
private fun SettingsChoiceRow(
    choices: List<SettingsChoice>,
    selected: String?,
    onPick: (String) -> Unit,
) {
    val palette = lhPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x1),
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        choices.forEach { choice ->
            val isSelected = choice.value == selected
            val pill = RoundedCornerShape(percent = 50)
            LhPressable(onClick = { onPick(choice.value) }, shape = pill) {
                Box(
                    modifier = Modifier
                        .clip(pill)
                        .background(if (isSelected) palette.foreground else Color.Transparent)
                        .border(1.dp, if (isSelected) palette.foreground else palette.border, pill)
                        .heightIn(min = LhDimens.chromeButton)
                        .padding(horizontal = LhSpacing.x3),
                    contentAlignment = Alignment.Center,
                ) {
                    LhText(
                        text = choice.label,
                        style = uiStyle(
                            LhType.sm,
                            if (isSelected) palette.background else palette.foreground,
                        ),
                    )
                }
            }
        }
    }
}

// ─── catalogs and labels ─────────────────────────────────────────────────

private const val DEFAULT_CHOICE = "default"

/** The thinking chips: Default (no override) plus every pi level. */
private val THINKING_CHOICES: List<SettingsChoice> =
    listOf(SettingsChoice(DEFAULT_CHOICE, "Default")) +
        ThinkingLevel.entries.map { level ->
            SettingsChoice(level.wire, level.wire.replaceFirstChar { it.uppercase(Locale.ROOT) })
        }

/** The desktop dictation engines (`DICTATION_ENGINES` in `src/core/dictation.ts`). */
private val DICTATION_ENGINE_CHOICES: List<SettingsChoice> = listOf(
    SettingsChoice(DictationEngineId.DEEPGRAM.wire, "Deepgram"),
    SettingsChoice(DictationEngineId.PARAKEET.wire, "Parakeet (on-device)"),
    SettingsChoice(DictationEngineId.CUSTOM.wire, "Custom server"),
    SettingsChoice(DictationEngineId.OPENAI.wire, "OpenAI"),
    SettingsChoice(DictationEngineId.GROQ.wire, "Groq"),
)

/** Human label for a background role (the desktop section's roster). */
private fun roleLabel(role: BackgroundModelRole): String = when (role) {
    BackgroundModelRole.RESEARCHER -> "Researcher"
    BackgroundModelRole.DEMO_BUILDER -> "Demo builder"
    BackgroundModelRole.VISUAL_MAKER -> "Visual maker"
    BackgroundModelRole.EXTRACTOR -> "Extractor"
    BackgroundModelRole.AUDITOR -> "Auditor"
    BackgroundModelRole.SIDE_QUESTION -> "Side question"
}
