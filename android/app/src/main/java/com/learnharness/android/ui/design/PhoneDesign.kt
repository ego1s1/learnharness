package com.learnharness.android.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.learnharness.android.ui.theme.LearnharnessColors
import com.learnharness.android.ui.theme.LearnharnessTheme

/**
 * The phone design system for the Compose core loop.
 *
 * Every value here is measured from the desktop skin (`app/globals.css`) or
 * from the component that consumes it, so the phone screens read as the same
 * app in one column:
 *
 * - Color comes ONLY from [LearnharnessColors] (the scaffold's single theme
 *   entry point). [LhPalette] renames the tokens to the CSS variable names the
 *   desktop components use; nothing here invents a color except [LhPalette.codeWell],
 *   which is the derived `--lh-code-well` mix.
 * - Spacing is the 4dp base rhythm (Tailwind's 0.25rem scale).
 * - Type is the declared desktop ladder (11 / 12.5 / 14 / 16 / 20 / 25 / 32).
 *   Prose size and leading are read from [LearnharnessTheme] so a user theme
 *   that changes them moves the phone with it.
 * - Radii are the 4 / 8 / 12 / 16 ladder; the send button is 10dp
 *   (shell 16 - row padding 6, the desktop's concentric math).
 *
 * No Material theme, color scheme or component is involved.
 */

/** 4dp rhythm: Tailwind spacing units 1, 2, 3, 4, 6, 8. */
object LhSpacing {
    val x1 = 4.dp
    val x2 = 8.dp
    val x3 = 12.dp
    val x4 = 16.dp
    val x6 = 24.dp
    val x8 = 32.dp
}

/** The desktop radii ladder, plus the composer's concentric button radius. */
object LhRadius {
    val sm = 4.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp

    /** Composer shell (16dp) - content row padding (6dp) = 10dp. */
    val sendButton = 10.dp
}

/** The desktop type ladder in sp (`--text-*` in app/globals.css). */
object LhType {
    val xs = 12.sp
    val xsLine = 16.8.sp
    val sm = 13.sp
    val smLine = 18.2.sp
    val base = 14.sp
    val baseLine = 20.3.sp
    val lg = 16.sp
    val lgLine = 23.2.sp
    val xl = 20.sp
    val xlLine = 28.sp
    val xxl = 25.sp
    val xxlLine = 32.5.sp
    val xxxl = 32.sp
    val xxxlLine = 40.sp
}

/** Tailwind tracking values, scaled to the 11-16sp UI sizes. */
object LhTracking {
    val tight = (-0.4).sp
    val wide = 0.3.sp
    val wider = 0.55.sp
    val widest = 1.1.sp
}

/** Fixed geometry from the desktop components. */
object LhDimens {
    /** Top bar: `h-15` = 60px, the sidebar wordmark band's height. */
    val topBar = 60.dp

    /** Touch targets are 48dp minimum on the phone, whatever desktop did. */
    val chromeButton = 48.dp
    val composerButton = 48.dp

    /** The composer input's `min-h-10`, raised to a thumbable 48dp. */
    val composerInputMin = 48.dp

    /** Session row: two text lines plus padding, comfortable to tap. */
    val sessionRowMin = 64.dp

    /** One transcript line: 16sp * 1.5. */
    val transcriptLine = 24.dp

    /** `.lh-transcript-divider` = 3 lines: the seam owns its whole gap. */
    val transcriptSeam = 72.dp
}

/**
 * The desktop palette by CSS variable name, projected from the scaffold's
 * [LearnharnessColors]. `card`/`secondary` are the same #1c1c1c as `muted` in
 * the desktop skin; `primary` is the foreground ink.
 */
@Immutable
data class LhPalette(
    val background: Color,
    val foreground: Color,
    val card: Color,
    val mutedForeground: Color,
    val accent: Color,
    val border: Color,
    val accentLine: Color,
    val error: Color,
    val success: Color,
    val warning: Color,
    /** `--lh-code-well`: color-mix(background 86%, black) on the dark page. */
    val codeWell: Color,
) {
    companion object {
        fun from(colors: LearnharnessColors): LhPalette = LhPalette(
            background = colors.background,
            foreground = colors.foreground,
            card = colors.muted,
            mutedForeground = colors.mutedForeground,
            accent = colors.accent,
            border = colors.border,
            accentLine = colors.lhAccent,
            error = colors.lhError,
            success = colors.lhSuccess,
            warning = colors.lhWarning,
            codeWell = Color(0xFF111111),
        )
    }
}

/** The active palette. Reads the one theme entry point; remembers per theme. */
@Composable
fun lhPalette(): LhPalette {
    val colors = LearnharnessTheme.colors
    return remember(colors) { LhPalette.from(colors) }
}

/** Teaching prose: the theme's prose size (16sp) and 1.5 leading. */
@Composable
fun proseStyle(color: Color, weight: FontWeight = FontWeight.Normal): TextStyle {
    val typography = LearnharnessTheme.typography
    return TextStyle(
        fontFamily = typography.proseFontFamily,
        fontSize = typography.proseSize,
        lineHeight = typography.proseLineHeight,
        fontWeight = weight,
        color = color,
    )
}

/** A title: serif by default (titles only), at the theme heading weight. */
@Composable
fun headingStyle(size: TextUnit, color: Color): TextStyle {
    val typography = LearnharnessTheme.typography
    return TextStyle(
        fontFamily = typography.titleFontFamily,
        fontSize = size,
        lineHeight = when (size) {
            LhType.xxxl -> LhType.xxxlLine
            LhType.xxl -> LhType.xxlLine
            LhType.xl -> LhType.xlLine
            LhType.lg -> LhType.lgLine
            else -> LhType.baseLine
        },
        fontWeight = typography.headingWeight,
        color = color,
    )
}

/** Code payloads: the mono pick at [size] with the prose leading. */
@Composable
fun monoStyle(color: Color, size: TextUnit = LhType.sm): TextStyle {
    val typography = LearnharnessTheme.typography
    return TextStyle(
        fontFamily = typography.monoFontFamily,
        fontSize = size,
        lineHeight = LhType.lgLine,
        color = color,
    )
}

/** UI chrome (labels, meta, titles): the body pick at [size] by default. */
@Composable
fun uiStyle(
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: TextUnit = when (size) {
        LhType.xs -> LhType.xsLine
        LhType.sm -> LhType.smLine
        LhType.base -> LhType.baseLine
        LhType.lg -> LhType.lgLine
        LhType.xl -> LhType.xlLine
        else -> LhType.baseLine
    },
    letterSpacing: TextUnit = 0.sp,
): TextStyle {
    val typography = LearnharnessTheme.typography
    return TextStyle(
        fontFamily = typography.uiFontFamily,
        fontSize = size,
        lineHeight = lineHeight,
        fontWeight = weight,
        letterSpacing = letterSpacing,
        color = color,
    )
}
