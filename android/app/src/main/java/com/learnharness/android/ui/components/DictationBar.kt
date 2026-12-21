package com.learnharness.android.ui.components

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.theme.LearnharnessTheme
import dev.learnharness.android.session.DictationFailure
import dev.learnharness.android.session.DictationStatus

/**
 * The dictation strip for the composer, ported from `components/dictation.tsx`
 * (`DictationBar`): the idle mic, the listening state with its live interim
 * text and stop affordance, the finishing cue, the error line with retry, and
 * the "no recognizer" line.
 *
 * Built only from the app's primitives and desktop tokens ([LhText],
 * [LhPressable], [LhIconButton], [StopGlyph], [BrailleSpinner], [lhPalette]) -
 * no Material component. Every touch target is at least 48dp. The desktop's
 * recording meter has no phone counterpart in this slice: the platform
 * recognizer's live text is the feedback.
 *
 * Stateless like the other phone components: [status] and [transcript] are the
 * snapshot, every interaction a callback.
 *
 * [reducedMotion] quiets the listening pulse and the finishing spinner; by
 * default it reads the system animator duration scale, the same signal
 * `MainActivity` uses for its screen transitions.
 */
@Composable
fun DictationBar(
    status: DictationStatus,
    transcript: String,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = systemReducedMotion(),
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border, shape),
    ) {
        when (status) {
            DictationStatus.Idle -> IdleRow(onStart)
            DictationStatus.Listening -> ListeningRow(transcript, reducedMotion, onStop)
            DictationStatus.Processing -> ProcessingRow(reducedMotion)
            is DictationStatus.Error -> ErrorRow(status, onRetry)
            DictationStatus.Unavailable -> UnavailableRow()
        }
    }
}

/** The idle affordance: 48dp tall, the whole row tappable like the desktop button. */
@Composable
private fun IdleRow(onStart: () -> Unit) {
    val palette = lhPalette()
    LhPressable(
        onClick = onStart,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics {
                role = Role.Button
                contentDescription = "Dictate"
            },
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The mic button's 48dp touch box; the row itself is the target.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                DictationMicGlyph(tint = palette.mutedForeground)
            }
            LhText(
                text = "Dictate",
                modifier = Modifier.padding(end = LhSpacing.x3),
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
        }
    }
}

/** Live listening: pulsing dot, newest hypothesis, 48dp stop button. */
@Composable
private fun ListeningRow(transcript: String, reducedMotion: Boolean, onStop: () -> Unit) {
    val palette = lhPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = LhSpacing.x3, end = LhSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        ListeningDot(reducedMotion)
        Column(Modifier.weight(1f)) {
            LhText(
                text = "Listening",
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
            LhText(
                text = transcript.ifBlank { "Speak now…" },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = uiStyle(
                    LhType.sm,
                    if (transcript.isBlank()) palette.mutedForeground else palette.foreground,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LhIconButton(
            description = "Stop dictation",
            onClick = onStop,
            size = 48.dp,
            pressedBackground = palette.accent,
        ) {
            StopGlyph(tint = palette.foreground)
        }
    }
}

/**
 * The desktop recording dot (`animate-pulse rounded-full bg-destructive`).
 * Under reduced motion it stays a static dot instead of a pulsing one.
 */
@Composable
private fun ListeningDot(reducedMotion: Boolean) {
    val alpha = if (reducedMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "dictation-pulse")
        val pulse by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dictation-pulse-alpha",
        )
        pulse
    }
    Box(
        Modifier
            .size(8.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(lhPalette().error),
    )
}

/** Stop was tapped: the final result is owed. */
@Composable
private fun ProcessingRow(reducedMotion: Boolean) {
    val palette = lhPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = LhSpacing.x3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        if (reducedMotion) {
            LhText(text = "…", style = uiStyle(LhType.sm, palette.mutedForeground))
        } else {
            BrailleSpinner(label = "Finishing dictation")
        }
        LhText(text = "Finishing…", style = uiStyle(LhType.sm, palette.mutedForeground))
    }
}

/** The failure line plus its retry, the desktop idle button's error form. */
@Composable
private fun ErrorRow(status: DictationStatus.Error, onRetry: () -> Unit) {
    val palette = lhPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = LhSpacing.x3, top = LhSpacing.x2, bottom = LhSpacing.x2, end = LhSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        Column(Modifier.weight(1f)) {
            LhText(
                text = if (status.permissionDenied) "Permission needed" else "Dictation failed",
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
            LhText(
                text = status.message,
                style = uiStyle(LhType.sm, palette.error),
            )
        }
        RetryButton(onRetry)
    }
}

/** The retry affordance: 48dp tall text button in the dock's register. */
@Composable
private fun RetryButton(onRetry: () -> Unit) {
    val palette = lhPalette()
    LhPressable(
        onClick = onRetry,
        modifier = Modifier.heightIn(min = 48.dp).semantics { role = Role.Button },
        shape = RoundedCornerShape(LhRadius.md),
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = LhSpacing.x3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LhText(
                text = "Retry",
                style = uiStyle(
                    LhType.xs,
                    palette.foreground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
        }
    }
}

/** No recognition service: one quiet line, no retry (nothing would change). */
@Composable
private fun UnavailableRow() {
    val palette = lhPalette()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = LhSpacing.x3),
        contentAlignment = Alignment.CenterStart,
    ) {
        LhText(
            text = "Speech recognition is not available on this device.",
            style = uiStyle(LhType.sm, palette.mutedForeground),
        )
    }
}

/** The mic, drawn like the glyph set: a normalized lucide path, no icon dependency. */
@Composable
private fun DictationMicGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 16.dp) {
    Canvas(modifier.size(dimension)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // The capsule (lucide rect x=9 y=2 w=6 h=13 rx=3).
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * (9f / 24f), h * (2f / 24f)),
            size = Size(w * (6f / 24f), h * (13f / 24f)),
            cornerRadius = CornerRadius(w * (3f / 24f)),
            style = stroke,
        )
        // The cradle: the bottom half of the r=7 circle centered at (12, 12).
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * (5f / 24f), h * (5f / 24f)),
            size = Size(w * (14f / 24f), h * (14f / 24f)),
            style = stroke,
        )
        drawLine(
            tint,
            Offset(w * (19f / 24f), h * (10f / 24f)),
            Offset(w * (19f / 24f), h * (12f / 24f)),
            stroke.width,
            StrokeCap.Round,
        )
        drawLine(
            tint,
            Offset(w * (5f / 24f), h * (10f / 24f)),
            Offset(w * (5f / 24f), h * (12f / 24f)),
            stroke.width,
            StrokeCap.Round,
        )
        // The stem.
        drawLine(
            tint,
            Offset(w * (12f / 24f), h * (19f / 24f)),
            Offset(w * (12f / 24f), h * (22f / 24f)),
            stroke.width,
            StrokeCap.Round,
        )
    }
}

/**
 * The system's reduced-motion signal, read once: the animator duration scale is
 * zero when animations are turned off (the same read `MainActivity` makes).
 */
@Composable
private fun systemReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Settings.SettingNotFoundException) {
            false
        }
    }
}

// ─── previews ─────────────────────────────────────────────────────────────

@Preview(name = "Dictation - listening", widthDp = 360, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun DictationListeningPreview() {
    LearnharnessTheme {
        Box(Modifier.padding(LhSpacing.x4)) {
            DictationBar(
                status = DictationStatus.Listening,
                transcript = "The derivative of sine is cosine",
                onStart = {},
                onStop = {},
                onRetry = {},
                reducedMotion = true,
            )
        }
    }
}

@Preview(name = "Dictation - error", widthDp = 360, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun DictationErrorPreview() {
    LearnharnessTheme {
        Box(Modifier.padding(LhSpacing.x4)) {
            DictationBar(
                status = DictationStatus.Error(DictationFailure.NETWORK),
                transcript = "",
                onStart = {},
                onStop = {},
                onRetry = {},
                reducedMotion = true,
            )
        }
    }
}
