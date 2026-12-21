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
 *   that changes them moves the phone with it, capped at the 20sp rung with
 *   leading never below the ladder's line for its size.
 * - Radii are the 4 / 8 / 12 / 16 ladder; the send button is 10dp
 *   (shell 16 - row padding 6, the desktop's concentric math).
 *
 * No Material theme, color scheme or component is involved.
 */

/**
 * 4dp rhythm: Tailwind spacing units 1, 2, 3, 4, 6, 8. The 8dp step ([x2]) is
 * the primary beat; [x1] is the half-step inside one row. Screens name the
 * semantic aliases below instead of raw steps.
 */
object LhSpacing {
    val x1 = 4.dp
    val x2 = 8.dp
    val x3 = 12.dp
    val x4 = 16.dp
    val x6 = 24.dp
    val x8 = 32.dp

    /** Page edge padding: every screen's horizontal gutter. */
    val screenGutter = x4

    /** Between page sections, and above the first section title. */
    val sectionGap = x6

    /** Between list rows, and between a label and its field. */
    val itemGap = x2

    /** Inside one row: icon to label, chip padding. */
    val inlineGap = x1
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

    /**
     * The declared leading for [size], snapped to the nearest rung. Every
     * style shares this, so a custom size can never pair 12sp text with a
     * 40sp line (or the reverse). Within the ladder the ratios stay
     * 1.25-1.45; sizes above the top rung share its 40sp line.
     */
    fun lineFor(size: TextUnit): TextUnit = when {
        size >= xxxl -> xxxlLine
        size >= xxl -> xxlLine
        size >= xl -> xlLine
        size >= lg -> lgLine
        size >= base -> baseLine
        size >= sm -> smLine
        else -> xsLine
    }
}

/**
 * Optical tracking: display sizes tighten, small UI labels open up, and the
 * 16sp reading rung sits at zero. The named Tailwind values stay for labels
 * that opt into extra tracking.
 */
object LhTracking {
    val tight = (-0.4).sp
    val wide = 0.3.sp
    val wider = 0.55.sp
    val widest = 1.1.sp

    /** Default tracking for a ladder [size]. */
    fun forSize(size: TextUnit): TextUnit = when {
        size >= LhType.xxxl -> (-0.8).sp
        size >= LhType.xxl -> (-0.5).sp
        size >= LhType.xl -> (-0.25).sp
        size >= LhType.lg -> 0.sp
        size >= LhType.base -> 0.1.sp
        else -> 0.25.sp
    }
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

/**
 * Teaching prose: the theme's prose size (16sp) and 1.5 leading.
 *
 * Prose is capped at the 20sp rung - past that a heading is the right style -
 * and leading never drops below the ladder's declared line for the size.
 */
@Composable
fun proseStyle(color: Color, weight: FontWeight = FontWeight.Normal): TextStyle {
    val typography = LearnharnessTheme.typography
    val size = if (typography.proseSize > LhType.xl) LhType.xl else typography.proseSize
    val ladderLine = LhType.lineFor(size)
    return TextStyle(
        fontFamily = typography.proseFontFamily,
        fontSize = size,
        lineHeight = if (typography.proseLineHeight < ladderLine) {
            ladderLine
        } else {
            typography.proseLineHeight
        },
        fontWeight = weight,
        letterSpacing = LhTracking.forSize(size),
        color = color,
    )
}

/** A heading: serif by default (titles only), at the theme heading weight. */
@Composable
fun headingStyle(size: TextUnit, color: Color): TextStyle {
    val typography = LearnharnessTheme.typography
    return TextStyle(
        fontFamily = typography.titleFontFamily,
        fontSize = size,
        lineHeight = LhType.lineFor(size),
        fontWeight = typography.headingWeight,
        letterSpacing = LhTracking.forSize(size),
        color = color,
    )
}

/** A screen display: the top rung, for one-line page titles. */
@Composable
fun displayStyle(color: Color): TextStyle = headingStyle(LhType.xxxl, color)

/** A section title: the 20sp rung, for card and sheet headers. */
@Composable
fun titleStyle(color: Color): TextStyle = headingStyle(LhType.xl, color)

/** Code payloads: the mono pick at [size] with that rung's leading. */
@Composable
fun monoStyle(color: Color, size: TextUnit = LhType.sm): TextStyle {
    val typography = LearnharnessTheme.typography
    return TextStyle(
        fontFamily = typography.monoFontFamily,
        fontSize = size,
        lineHeight = LhType.lineFor(size),
        letterSpacing = 0.sp,
        color = color,
    )
}

/** UI chrome (labels, meta, titles): the body pick at [size] by default. */
@Composable
fun uiStyle(
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: TextUnit = LhType.lineFor(size),
    letterSpacing: TextUnit = LhTracking.forSize(size),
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
