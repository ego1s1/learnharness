package com.learnharness.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.GraphGlyph
import com.learnharness.android.ui.components.KeyGlyph
import com.learnharness.android.ui.components.KeyboardGlyph
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.components.MicGlyph
import com.learnharness.android.ui.components.PaletteGlyph
import com.learnharness.android.ui.components.PuzzleGlyph
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.theme.BodyFont
import com.learnharness.android.ui.theme.ColorSchemePreference
import com.learnharness.android.ui.theme.FontChoices
import com.learnharness.android.ui.theme.MonoFont
import com.learnharness.android.ui.theme.TitleSerifFont
import dev.learnharness.android.session.ExtraSettingsUiState
import dev.learnharness.android.session.SettingsUiState
import learnharness.contracts.BackgroundModelRole
import learnharness.contracts.ThinkingLevel

private const val PREVIEW = "An open cover is a family of open sets."

private enum class SettingsSection(val label: String, val detail: String) {
    APPEARANCE("Appearance", "Fonts and colour"),
    MODELS("Models and keys", "Providers, keys, and worker roles"),
    GRAPH("Graph", "Extraction and rendering"),
    DICTATION("Dictation", "Engine and language"),
    KEYBOARD("Keyboard", "Shortcuts on this device"),
    PLUGINS("Plugins", "Installed plugins"),
}

/**
 * Settings as a category list with animated submenus. The list carries one
 * row per area with an icon tile and a serif title. Opening a row springs
 * to its detail page, back returns to the list, and system back from a
 * detail page is handled by the caller returning to the list screen.
 */
@Composable
fun SettingsScreen(
    fonts: FontChoices,
    onFontsChange: (FontChoices) -> Unit,
    colorPreference: ColorSchemePreference,
    onColorPreferenceChange: (ColorSchemePreference) -> Unit,
    monetAvailable: Boolean,
    sectionsState: SettingsUiState? = null,
    onConcurrencyCommit: (String) -> Unit = {},
    onRoleModelCommit: (BackgroundModelRole, String, String) -> Unit = { _, _, _ -> },
    onRoleThinkingPick: (BackgroundModelRole, ThinkingLevel?) -> Unit = { _, _ -> },
    onProviderKeySave: (String, String) -> Unit = { _, _ -> },
    onProviderKeyRemove: (String) -> Unit = {},
    onGraphEnabledChange: (Boolean) -> Unit = {},
    onGraphRenderingChange: (Boolean) -> Unit = {},
    onDictationEnginePick: (String) -> Unit = {},
    onDictationLanguageCommit: (String) -> Unit = {},
    extraState: ExtraSettingsUiState? = null,
    onShortcutEnabledChange: (String, Boolean) -> Unit = { _, _ -> },
    onPluginEnabledChange: (String, Boolean) -> Unit = { _, _ -> },
    onOpenPlugin: (String, String) -> Unit = { _, _ -> },
    importedThemeName: String? = null,
    themeImportError: String? = null,
    onImportTheme: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    var section by remember { mutableStateOf<SettingsSection?>(null) }
    Column(
        modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        LhTopBar(
            onBack = { if (section != null) section = null else onBack() },
            title = section?.label ?: "Settings",
        )
        AnimatedContent(
            targetState = section,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val forward = targetState != null
                val enter = fadeIn(spring()) + slideInHorizontally(spring()) { offset ->
                    if (forward) offset / 3 else -offset / 3
                }
                val exit = fadeOut(spring()) + slideOutHorizontally(spring()) { offset ->
                    if (forward) -offset / 3 else offset / 3
                }
                enter togetherWith exit using SizeTransform(clip = true)
            },
            label = "settings-section",
        ) { current ->
            when (current) {
                null -> SettingsCategoryList(
                    sectionsState = sectionsState,
                    extraState = extraState,
                    onOpen = { section = it },
                )
                SettingsSection.APPEARANCE -> AppearanceSettings(
                    importedThemeName = importedThemeName,
                    themeImportError = themeImportError,
                    onImportTheme = onImportTheme,
                    fonts = fonts,
                    onFontsChange = onFontsChange,
                    colorPreference = colorPreference,
                    onColorPreferenceChange = onColorPreferenceChange,
                    monetAvailable = monetAvailable,
                )
                SettingsSection.MODELS -> {
                    val state = sectionsState
                    if (state == null) {
                        SettingsLoading("Models and keys load with your settings.")
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = LhSpacing.x6),
                        ) {
                            state.error?.let { message ->
                                LhText(
                                    text = message,
                                    modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
                                    style = uiStyle(LhType.sm, palette.error),
                                )
                            }
                            AgentSettingsSection(
                                agent = state.agent,
                                onConcurrencyCommit = onConcurrencyCommit,
                                onRoleModelCommit = onRoleModelCommit,
                                onRoleThinkingPick = onRoleThinkingPick,
                            )
                            Spacer(Modifier.height(LhSpacing.x6))
                            ModelsAndKeysSection(
                                keys = state.providerKeys,
                                onSaveKey = onProviderKeySave,
                                onRemoveKey = onProviderKeyRemove,
                            )
                            Spacer(Modifier.height(110.dp))
                        }
                    }
                }
                SettingsSection.GRAPH -> {
                    val state = sectionsState
                    if (state == null) {
                        SettingsLoading("Graph settings load with your settings.")
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = LhSpacing.x6),
                        ) {
                            GraphSettingsSection(
                                graph = state.graph,
                                onEnabledChange = onGraphEnabledChange,
                                onRenderingChange = onGraphRenderingChange,
                            )
                            Spacer(Modifier.height(110.dp))
                        }
                    }
                }
                SettingsSection.DICTATION -> {
                    val state = sectionsState
                    if (state == null) {
                        SettingsLoading("Dictation settings load with your settings.")
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = LhSpacing.x6),
                        ) {
                            DictationSettingsSection(
                                dictation = state.dictation,
                                onEnginePick = onDictationEnginePick,
                                onLanguageCommit = onDictationLanguageCommit,
                            )
                            Spacer(Modifier.height(110.dp))
                        }
                    }
                }
                SettingsSection.KEYBOARD -> {
                    val extra = extraState
                    if (extra == null) {
                        SettingsLoading("Keyboard settings load with your settings.")
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = LhSpacing.x6),
                        ) {
                            KeyboardSettingsSection(
                                shortcuts = extra.shortcuts,
                                onEnabledChange = onShortcutEnabledChange,
                            )
                            Spacer(Modifier.height(110.dp))
                        }
                    }
                }
                SettingsSection.PLUGINS -> {
                    val extra = extraState
                    if (extra == null) {
                        SettingsLoading("Plugins load with your settings.")
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = LhSpacing.x6),
                        ) {
                            PluginsSettingsSection(
                                plugins = extra.plugins,
                                onEnabledChange = onPluginEnabledChange,
                                onOpenPlugin = onOpenPlugin,
                            )
                            Spacer(Modifier.height(110.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsLoading(text: String) {
    val palette = lhPalette()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LhText(text = text, style = uiStyle(LhType.sm, palette.mutedForeground))
    }
}

@Composable
private fun SettingsCategoryList(
    sectionsState: SettingsUiState?,
    extraState: ExtraSettingsUiState?,
    onOpen: (SettingsSection) -> Unit,
) {
    val palette = lhPalette()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x4),
    ) {
        sectionsState?.error?.let { message ->
            LhText(
                text = message,
                modifier = Modifier.padding(bottom = LhSpacing.x3),
                style = uiStyle(LhType.sm, palette.error),
            )
        }
        SettingsSection.entries.forEach { section ->
            CategoryRow(section = section, onClick = { onOpen(section) })
            Spacer(Modifier.height(LhSpacing.x2))
        }
        extraState?.error?.let { message ->
            LhText(
                text = message,
                style = uiStyle(LhType.sm, palette.error),
            )
        }
        Spacer(Modifier.height(110.dp))
    }
}

@Composable
private fun CategoryRow(
    section: SettingsSection,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.xl)
    val tileShape = RoundedCornerShape(LhRadius.lg)
    LhPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border.copy(alpha = 0.6f), shape),
        shape = shape,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .padding(horizontal = LhSpacing.x4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(tileShape)
                    .background(palette.accent)
                    .border(1.dp, palette.border.copy(alpha = 0.8f), tileShape),
                contentAlignment = Alignment.Center,
            ) {
                CategoryIcon(section = section, tint = palette.foreground)
            }
            Spacer(Modifier.width(LhSpacing.x4))
            Column(Modifier.weight(1f)) {
                LhText(
                    text = section.label,
                    style = headingStyle(LhType.lg, palette.foreground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(LhSpacing.x1))
                LhText(
                    text = section.detail,
                    style = uiStyle(LhType.sm, palette.mutedForeground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(LhSpacing.x2))
            LhText(
                text = "›",
                style = uiStyle(LhType.lg, palette.mutedForeground),
            )
        }
    }
}

@Composable
private fun CategoryIcon(section: SettingsSection, tint: Color) {
    when (section) {
        SettingsSection.APPEARANCE -> PaletteGlyph(tint = tint, dimension = 24.dp)
        SettingsSection.MODELS -> KeyGlyph(tint = tint, dimension = 24.dp)
        SettingsSection.GRAPH -> GraphGlyph(tint = tint, dimension = 24.dp)
        SettingsSection.DICTATION -> MicGlyph(tint = tint, dimension = 24.dp)
        SettingsSection.KEYBOARD -> KeyboardGlyph(tint = tint, dimension = 24.dp)
        SettingsSection.PLUGINS -> PuzzleGlyph(tint = tint, dimension = 24.dp)
    }
}

@Composable
private fun AppearanceSettings(
    importedThemeName: String? = null,
    themeImportError: String? = null,
    onImportTheme: () -> Unit = {},
    fonts: FontChoices,
    onFontsChange: (FontChoices) -> Unit,
    colorPreference: ColorSchemePreference,
    onColorPreferenceChange: (ColorSchemePreference) -> Unit,
    monetAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x4),
    ) {
        Spacer(Modifier.height(LhSpacing.x2))
        SectionLabel("TITLE FONT")
        TitleSerifFont.entries.forEach { option ->
            OptionRow(
                label = option.label,
                family = option.family,
                selected = option == fonts.title,
                onClick = { onFontsChange(fonts.copy(title = option)) },
            )
        }
        Spacer(Modifier.height(LhSpacing.x6))
        SectionLabel("BODY FONT")
        BodyFont.entries.forEach { option ->
            OptionRow(
                label = option.label,
                family = option.family,
                selected = option == fonts.body,
                onClick = { onFontsChange(fonts.copy(body = option)) },
            )
        }
        Spacer(Modifier.height(LhSpacing.x6))
        SectionLabel("CODE FONT")
        MonoFont.entries.forEach { option ->
            OptionRow(
                label = option.label,
                family = option.family,
                selected = option == fonts.mono,
                preview = "val cover = openCover(x)",
                onClick = { onFontsChange(fonts.copy(mono = option)) },
            )
        }
        Spacer(Modifier.height(LhSpacing.x6))
        SectionLabel("COLOUR")
        ColorSchemePreference.entries.forEach { option ->
            OptionRow(
                label = option.label,
                detail = option.detail,
                family = null,
                selected = option == colorPreference,
                enabled = option != ColorSchemePreference.MONET || monetAvailable,
                onClick = { onColorPreferenceChange(option) },
            )
        }
        if (!monetAvailable) {
            Spacer(Modifier.height(LhSpacing.x2))
            LhText(
                text = "Monet needs Android 12 or newer with a live wallpaper colour. This device did not provide one, so Desktop applies.",
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
        }
        Spacer(Modifier.height(LhSpacing.x6))
        SectionLabel("IMPORTED THEME")
        com.learnharness.android.ui.components.ThemeImportRow(
            themeName = importedThemeName ?: "Default",
            onImport = onImportTheme,
            error = themeImportError,
        )
        Spacer(Modifier.height(110.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = lhPalette()
    LhText(
        text = text,
        style = uiStyle(
            LhType.xs,
            palette.mutedForeground,
            FontWeight.Medium,
            letterSpacing = LhTracking.widest,
        ),
    )
    Spacer(Modifier.height(LhSpacing.x2))
}

@Composable
private fun OptionRow(
    label: String,
    family: FontFamily?,
    selected: Boolean,
    onClick: () -> Unit,
    detail: String? = null,
    preview: String = PREVIEW,
    enabled: Boolean = true,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    val labelStyle = uiStyle(LhType.lg, palette.foreground, FontWeight.SemiBold)
    LhPressable(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LhSpacing.x1)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(if (selected) palette.accent else Color.Transparent)
            .border(
                1.dp,
                if (selected) {
                    palette.foreground.copy(alpha = 0.35f)
                } else {
                    palette.border.copy(alpha = 0.45f)
                },
                shape,
            ),
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.sessionRowMin)
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                LhText(
                    text = label,
                    style = labelStyle.copy(fontFamily = family ?: labelStyle.fontFamily),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(LhSpacing.x1))
                if (detail != null) {
                    LhText(
                        text = detail,
                        style = uiStyle(LhType.sm, palette.mutedForeground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    LhText(
                        text = preview,
                        style = uiStyle(
                            LhType.base,
                            if (selected) palette.foreground else palette.mutedForeground,
                        ).copy(fontFamily = family ?: labelStyle.fontFamily),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Spacer(Modifier.width(LhSpacing.x3))
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(palette.foreground),
                    contentAlignment = Alignment.Center,
                ) {
                    LhText(
                        text = "✓",
                        style = uiStyle(LhType.xs, palette.background, FontWeight.Bold),
                    )
                }
            }
        }
    }
}
