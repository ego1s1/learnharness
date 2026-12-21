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
 * Serif is for titles only. NEWSREADER is the default: Newsreader headings
 * and session titles, sans body everywhere else. SANS drops the serif
 * entirely. SYSTEM_SERIF uses the platform serif for titles. SERIF_EVERYWHERE
 * is the old desktop look, serif titles and body alike.
 */
enum class FontPreference(val label: String, val detail: String) {
    NEWSREADER("Serif titles", "Newsreader headings, sans body"),
    SANS("Sans everywhere", "No serif anywhere"),
    SYSTEM_SERIF("System serif titles", "Platform serif headings, sans body"),
    SERIF_EVERYWHERE("Serif everywhere", "The old desktop look"),
}

/** Bundled Newsreader cuts (OFL, see res/font/newsreader_license.txt). */
val NewsreaderFontFamily = FontFamily(
    Font(R.font.newsreader_regular, FontWeight.Normal),
    Font(R.font.newsreader_medium, FontWeight.Medium),
    Font(R.font.newsreader_semibold, FontWeight.SemiBold),
    Font(R.font.newsreader_bold, FontWeight.Bold),
    Font(R.font.newsreader_italic, FontWeight.Normal, FontStyle.Italic),
)

@Immutable
data class LearnharnessTypography(
    val fontPreference: FontPreference = FontPreference.NEWSREADER,
    val proseSize: TextUnit = 16.sp,
    val proseLineHeight: TextUnit = 24.sp,
    val headingWeight: FontWeight = FontWeight.Bold,
) {
    /** Legacy alias. Chrome reads [uiFontFamily] through uiStyle now. */
    val fontFamily: FontFamily get() = uiFontFamily

    val uiFontFamily: FontFamily
        get() = if (fontPreference == FontPreference.SERIF_EVERYWHERE) {
            NewsreaderFontFamily
        } else {
            FontFamily.SansSerif
        }

    /** Body text. Sans unless the user explicitly picks serif everywhere. */
    val proseFontFamily: FontFamily
        get() = if (fontPreference == FontPreference.SERIF_EVERYWHERE) {
            NewsreaderFontFamily
        } else {
            FontFamily.SansSerif
        }

    /** Titles and headings. Serif by default, sans only on request. */
    val titleFontFamily: FontFamily
        get() = when (fontPreference) {
            FontPreference.SANS -> FontFamily.SansSerif
            FontPreference.SYSTEM_SERIF -> FontFamily.Serif
            FontPreference.NEWSREADER, FontPreference.SERIF_EVERYWHERE -> NewsreaderFontFamily
        }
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
