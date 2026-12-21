package com.learnharness.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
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

@Immutable
data class LearnharnessTypography(
    // The desktop bundles only the CMU Serif bold cut (public/fonts/cmunbx.ttf).
    val fontFamily: FontFamily = FontFamily(Font(R.font.lh_cmu, FontWeight.Bold)),
    val proseSize: TextUnit = 16.sp,
    val proseLineHeight: TextUnit = 24.sp,
    val headingWeight: FontWeight = FontWeight.Black,
)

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
