package com.learnharness.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.theme.BodyFont
import com.learnharness.android.ui.theme.ColorSchemePreference
import com.learnharness.android.ui.theme.FontChoices
import com.learnharness.android.ui.theme.MonoFont
import com.learnharness.android.ui.theme.TitleSerifFont
import learnharness.contracts.ThinkingLevel
import learnharness.contracts.BackgroundModelRole
import dev.learnharness.android.session.SettingsUiState

private const val PREVIEW = "An open cover is a family of open sets."

/** Font axes and colour scheme. Every row previews its own family. */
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
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    Column(
        modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        LhTopBar(onBack = onBack, title = "Settings")
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x4),
        ) {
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
            if (sectionsState != null) {
                Spacer(Modifier.height(LhSpacing.x6))
                SettingsSections(
                    state = sectionsState,
                    onConcurrencyCommit = onConcurrencyCommit,
                    onRoleModelCommit = onRoleModelCommit,
                    onRoleThinkingPick = onRoleThinkingPick,
                    onProviderKeySave = onProviderKeySave,
                    onProviderKeyRemove = onProviderKeyRemove,
                    onGraphEnabledChange = onGraphEnabledChange,
                    onGraphRenderingChange = onGraphRenderingChange,
                    onDictationEnginePick = onDictationEnginePick,
                    onDictationLanguageCommit = onDictationLanguageCommit,
                )
            }
            Spacer(Modifier.height(110.dp))
        }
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
            letterSpacing = LhTracking.wider,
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
    LhPressable(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LhSpacing.x1)
            .clip(shape)
            .background(if (selected) palette.accent else palette.background)
            .border(1.dp, if (selected) palette.border else palette.border.copy(alpha = 0.5f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(LhDimens.sessionRowMin)
                .padding(horizontal = LhSpacing.x4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                LhText(
                    text = label,
                    style = uiStyle(LhType.lg, palette.foreground, FontWeight.SemiBold)
                        .copy(fontFamily = family ?: uiStyle(LhType.lg, palette.foreground).fontFamily),
                )
                if (detail != null) {
                    Spacer(Modifier.height(LhSpacing.x1))
                    LhText(
                        text = detail,
                        style = uiStyle(LhType.sm, palette.mutedForeground),
                    )
                } else {
                    Spacer(Modifier.height(LhSpacing.x1))
                    LhText(
                        text = preview,
                        style = uiStyle(LhType.base, palette.foreground)
                            .copy(fontFamily = family ?: FontFamily.SansSerif),
                    )
                }
            }
            if (selected) {
                LhText(
                    text = "✓",
                    style = uiStyle(LhType.lg, palette.foreground, FontWeight.Bold),
                )
            }
        }
    }
}
