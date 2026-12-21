package com.learnharness.android.ui.responsive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material 3 window width size classes, collapsed to what a single-column
 * app needs.
 *
 * Material 3 classifies windows by width (and separately by height):
 *
 * | Class | Width | Typical window |
 * | --- | --- | --- |
 * | Compact | < 600dp | phone in portrait |
 * | Medium | 600dp - 840dp | phone in landscape, foldable, small tablet |
 * | Expanded | > 840dp | tablet, resizable desktop window |
 *
 * The app stays one column at every size, so the class only decides how wide
 * that column may grow ([WindowSize.contentMaxWidth]). The 840dp boundary
 * itself is Medium here (M3 starts Expanded exactly at 840dp); both classes
 * share the same cap, so the boundary has no layout effect.
 */
enum class WindowWidthClass { Compact, Medium, Expanded }

/**
 * The scaffold's window measurement: the available width in dp and the
 * [WindowWidthClass] it falls in.
 *
 * [isWide] is the flag screens should branch on: false on a phone in
 * portrait, true as soon as the window has room for margins around the
 * readable measure. [contentMaxWidth] is `Dp.Unspecified` on Compact, so
 * `Modifier.widthIn(max = ...)` is a no-op there and the content column fills
 * the window exactly as it did before this helper existed.
 */
@Immutable
data class WindowSize(
    val width: Dp,
    val widthClass: WindowWidthClass,
) {
    /** True when the window is wider than a phone in portrait. */
    val isWide: Boolean get() = widthClass != WindowWidthClass.Compact

    /** Cap for the single content column; unspecified on Compact. */
    val contentMaxWidth: Dp
        get() = if (isWide) ReadableMeasure else Dp.Unspecified

    companion object {
        /** Classifies [width] using the breakpoints above. */
        fun fromWidth(width: Dp): WindowSize = WindowSize(width, widthClassFor(width))
    }
}

/**
 * The widest the single content column grows on a wide window.
 *
 * 680dp keeps prose at a readable measure (roughly 75-85 characters at the
 * theme's 16sp prose size) and sits inside the 640-720dp range that reads
 * comfortably on tablets, while list, chat and chrome all share the column.
 */
private val ReadableMeasure = 680.dp

private fun widthClassFor(width: Dp): WindowWidthClass = when {
    width < 600.dp -> WindowWidthClass.Compact
    width <= 840.dp -> WindowWidthClass.Medium
    else -> WindowWidthClass.Expanded
}

/**
 * The current [WindowSize], provided by the scaffold around the screen
 * content so any screen can read the breakpoint without measuring again.
 * Defaults to Compact outside the scaffold.
 */
val LocalWindowSize = compositionLocalOf { WindowSize.fromWidth(0.dp) }

/** Remembers the [WindowSize] for a `BoxWithConstraints` `maxWidth`. */
@Composable
fun rememberWindowSize(maxWidth: Dp): WindowSize = remember(maxWidth) {
    WindowSize.fromWidth(maxWidth)
}
