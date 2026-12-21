package com.learnharness.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.proseStyle
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.theme.ColorSchemePreference
import com.learnharness.android.ui.theme.FontPreference
import com.learnharness.android.ui.theme.NewsreaderFontFamily

private val SampleSentence = "An open cover is a family of open sets."

/** The one setting that exists today. Grows into the full settings screen in PR-6. */
@Composable
fun SettingsScreen(
    fontPreference: FontPreference,
    onFontPreferenceChange: (FontPreference) -> Unit,
    colorPreference: ColorSchemePreference,
    onColorPreferenceChange: (ColorSchemePreference) -> Unit,
    monetAvailable: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    Column(modifier.fillMaxSize().background(palette.background).statusBarsPadding()) {
        LhTopBar(onBack = onBack, title = "Settings")
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x4),
        ) {
            LhText(
                text = "FONT",
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = com.learnharness.android.ui.design.LhTracking.wider,
                ),
            )
            Spacer(Modifier.height(LhSpacing.x2))
            FontPreference.entries.forEach { option ->
                FontRow(
                    option = option,
                    selected = option == fontPreference,
                    onClick = { onFontPreferenceChange(option) },
                )
            }
            Spacer(Modifier.height(LhSpacing.x6))
            LhText(
                text = "Tutor text previews in each font above. The interface stays sans unless you pick Serif everywhere.",
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
            Spacer(Modifier.height(LhSpacing.x6))
            LhText(
                text = "COLOUR",
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = com.learnharness.android.ui.design.LhTracking.wider,
                ),
            )
            Spacer(Modifier.height(LhSpacing.x2))
            ColorSchemePreference.entries.forEach { option ->
                ColorRow(
                    option = option,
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
        }
    }
}

@Composable
private fun FontRow(
    option: FontPreference,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    LhPressable(
        onClick = onClick,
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
                    text = option.label,
                    style = uiStyle(LhType.lg, palette.foreground, FontWeight.SemiBold)
                        .copy(fontFamily = titleFamilyFor(option)),
                )
                Spacer(Modifier.height(LhSpacing.x1))
                LhText(
                    text = option.detail,
                    style = uiStyle(LhType.sm, palette.mutedForeground),
                )
                Spacer(Modifier.height(LhSpacing.x1))
                LhText(
                    text = SampleSentence,
                    style = previewStyleFor(option),
                )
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

@Composable
private fun previewStyleFor(option: FontPreference): TextStyle {
    val palette = lhPalette()
    // The sentence is body text, so it previews the body font for each option.
    // Serif appears in a preview only for Serif everywhere.
    return if (option == FontPreference.SERIF_EVERYWHERE) {
        proseStyle(palette.foreground).copy(fontFamily = NewsreaderFontFamily)
    } else {
        uiStyle(LhType.base, palette.foreground)
    }
}

private fun titleFamilyFor(option: FontPreference): FontFamily = when (option) {
    FontPreference.SANS -> FontFamily.SansSerif
    FontPreference.SYSTEM_SERIF -> FontFamily.Serif
    FontPreference.NEWSREADER, FontPreference.SERIF_EVERYWHERE -> NewsreaderFontFamily
}

@Composable
private fun ColorRow(
    option: ColorSchemePreference,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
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
                    text = option.label,
                    style = uiStyle(LhType.lg, palette.foreground, FontWeight.SemiBold),
                )
                Spacer(Modifier.height(LhSpacing.x1))
                LhText(
                    text = option.detail,
                    style = uiStyle(LhType.sm, palette.mutedForeground),
                )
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
