package com.learnharness.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.learnharness.android.R

/**
 * Desktop design tokens mirrored from app/globals.css.
 *
 * This is the single theme entry point: user JSON themes from
 * src/core/themes.ts map onto [LearnharnessColors] in a later PR, so every
 * screen must read colors and type from here rather than from Material.
 *
 * Contrast, WCAG 2.2 relative luminance on sRGB (normal text needs 4.5:1):
 *
 * | pair                              | ratio |
 * |-----------------------------------|-------|
 * | foreground on background          | 14.76 |
 * | mutedForeground on background     |  5.55 |
 * | mutedForeground on muted (card)   |  5.13 |
 * | mutedForeground on accent (hover) |  4.33 |
 * | lhError on background             |  4.90 |
 * | lhError on muted                  |  4.53 |
 * | lhSuccess on background           |  8.08 |
 * | lhWarning on background           |  8.58 |
 *
 * The accent row misses 4.5:1. Raising [mutedForeground] to #919191 would fix
 * it (4.55:1) but changes the desktop Default preset, so it has to move with
 * the default-token map in ThemeImport.kt and its pinned test, not here.
 * [border] is a non-text hairline (1.86:1 on background), never glyphs or copy.
 *
 * Alpha reductions of a text colour are decorative only: 80% mutedForeground
 * on background is 4.00:1, 60% is 2.80:1, 50% is 2.28:1. Anything that must be
 * read uses the token at full strength.
 */
@Immutable
data class LearnharnessColors(
    val background: Color = Color(0xFF141414),
    val foreground: Color = Color(0xFFE6E6E6),
    val muted: Color = Color(0xFF1C1C1C),
    val mutedForeground: Color = Color(0xFF8D8D8D),
    val accent: Color = Color(0xFF2A2A2A),
    val border: Color = Color(0xFF434343),
    val lhAccent: Color = Color(0xFF8D8D8D),
    val lhError: Color = Color(0xFFEF4444),
    val lhSuccess: Color = Color(0xFF22C55E),
    val lhWarning: Color = Color(0xFFF59E0B),
)

/**
 * Three independent axes (see Fonts.kt). Serif is titles only by default,
 * body type carries everything else, and code payloads use the mono pick.
 */
@Immutable
data class LearnharnessTypography(
    val fonts: FontChoices = FontChoices(),
    val proseSize: TextUnit = 16.sp,
    val proseLineHeight: TextUnit = 24.sp,
    val headingWeight: FontWeight = FontWeight.Bold,
) {
    /** Legacy alias. Chrome reads [uiFontFamily] through uiStyle now. */
    val fontFamily: FontFamily get() = uiFontFamily

    val uiFontFamily: FontFamily get() = fonts.body.family

    /** Body text, tutor prose included. */
    val proseFontFamily: FontFamily get() = fonts.body.family

    /** Titles and headings only. */
    val titleFontFamily: FontFamily get() = fonts.title.family

    /** Code payloads and inline code. */
    val monoFontFamily: FontFamily get() = fonts.mono.family
}

val LocalLearnharnessColors = staticCompositionLocalOf { LearnharnessColors() }
val LocalLearnharnessTypography = staticCompositionLocalOf { LearnharnessTypography() }

object LearnharnessTheme {
    val colors: LearnharnessColors
        @Composable @ReadOnlyComposable get() = LocalLearnharnessColors.current

    val typography: LearnharnessTypography
        @Composable @ReadOnlyComposable get() = LocalLearnharnessTypography.current
}

@Composable
fun LearnharnessTheme(
    colors: LearnharnessColors = LearnharnessColors(),
    typography: LearnharnessTypography = LearnharnessTypography(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalLearnharnessColors provides colors,
        LocalLearnharnessTypography provides typography,
        content = content,
    )
}
