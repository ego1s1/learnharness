package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.ChatError
import com.learnharness.android.ui.model.StreamingState

/**
 * The transcript tail, ported from `components/chat.tsx`:
 * `TranscriptWorkingNote` + `PendingTurnIndicator` for the live cue, and the
 * red error block (`rounded-lg border border-destructive/50
 * bg-destructive/10 px-3 py-2 text-sm`) with its Retry.
 */

/** Braille spinner + shimmering "THINKING…" / "EVALUATING…" / "COMPACTING CONTEXT…". */
@Composable
fun StreamingRow(state: StreamingState, modifier: Modifier = Modifier) {
    val palette = lhPalette()
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        BrailleSpinner(color = palette.foreground, label = state.label)
        ShimmerLabel(
            text = "${state.label.uppercase()}…",
            color = palette.mutedForeground,
            style = uiStyle(
                LhType.xs,
                palette.mutedForeground,
                weight = FontWeight.Medium,
                letterSpacing = LhTracking.wide,
            ),
        )
    }
}

/** The failed-turn row: message on the left, Retry on the right when allowed. */
@Composable
fun ErrorRow(error: ChatError, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.error.copy(alpha = 0.1f))
            .border(1.dp, palette.error.copy(alpha = 0.5f), shape)
            .padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
    ) {
        LhText(
            text = error.message,
            modifier = Modifier.weight(1f),
            style = uiStyle(LhType.sm, palette.foreground),
        )
        if (error.retryable) {
            LhPressable(
                onClick = onRetry,
                shape = shape,
                pressedColor = palette.accent,
            ) {
                Box(
                    modifier = Modifier
                        .border(1.dp, palette.border, shape)
                        .padding(horizontal = LhSpacing.x3, vertical = 6.dp),
                ) {
                    LhText("Retry", style = uiStyle(LhType.sm, palette.foreground))
                }
            }
        }
    }
}
