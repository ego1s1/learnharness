package com.learnharness.android.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.theme.LearnharnessTheme

/**
 * The two motion primitives, ported from the desktop:
 * [BrailleSpinner] (`components/braille-spinner.tsx`) and the shimmer label
 * (`components/ai-elements/shimmer.tsx`) it rides with in
 * `TranscriptWorkingLabel`.
 */

/** The classic cli-spinner sequence as dot bitmaps in a 2x4 braille cell. */
private val BRAILLE_FRAMES: List<List<Pair<Int, Int>>> = listOf(
    listOf(1 to 1, 1 to 3, 3 to 1),
    listOf(1 to 1, 3 to 1, 3 to 3),
    listOf(1 to 1, 3 to 1, 3 to 3, 3 to 5),
    listOf(3 to 1, 3 to 3, 3 to 5),
    listOf(1 to 5, 3 to 1, 3 to 3, 3 to 5),
    listOf(1 to 5, 3 to 3, 3 to 5),
    listOf(1 to 3, 1 to 5, 3 to 5),
    listOf(1 to 1, 1 to 3, 1 to 5, 3 to 5),
    listOf(1 to 1, 1 to 3, 1 to 5),
    listOf(1 to 1, 1 to 3, 1 to 5, 3 to 1),
)

/** 80ms per frame: the 800ms cycle both platforms share. */
private const val FRAME_MS = 80

/**
 * The one working-state indicator: ten braille frames, compositor-cheap.
 * The AnimatedFloat drives the frame index; the Canvas draws the dots.
 */
@Composable
fun BrailleSpinner(
    modifier: Modifier = Modifier,
    color: Color = LearnharnessTheme.colors.foreground,
    label: String = "Working",
) {
    val transition = rememberInfiniteTransition(label = "braille-spinner")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = BRAILLE_FRAMES.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = FRAME_MS * BRAILLE_FRAMES.size, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "braille-frame",
    )
    val frame = BRAILLE_FRAMES[progress.toInt().coerceIn(0, BRAILLE_FRAMES.lastIndex)]
    Canvas(
        modifier = modifier
            .size(width = 6.dp, height = 12.dp)
            .semantics { contentDescription = label },
    ) {
        val unit = size.height / 8f
        for ((cx, cy) in frame) {
            drawCircle(
                color = color,
                radius = 0.8f * unit,
                center = Offset(cx * unit, cy * unit),
            )
        }
    }
}

/**
 * The working label: the desktop shimmer's phone form. A gradient sweep needs
 * text measurement and a mask layer; pulsing the ink's alpha gives the same
 * "alive" read with one animated float.
 */
@Composable
fun ShimmerLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LearnharnessTheme.colors.foreground,
    style: TextStyle = uiStyle(
        LhType.xs,
        color,
        letterSpacing = LhTracking.wide,
    ),
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shimmer by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shimmer-alpha",
    )
    LhText(
        text = text,
        modifier = modifier.alpha(shimmer),
        style = style,
        color = color,
    )
}
