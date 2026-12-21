package com.learnharness.android.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.SessionListItem
import com.learnharness.android.ui.model.sessionMeta

/**
 * The session-list row, ported from `SessionRow` in `components/sidebar.tsx`:
 * the working spinner (only while a turn runs or compaction holds the gate),
 * then the title and the state-aware meta line, then the practice dumbbell.
 *
 * The desktop row's hover fill and right-click menu have no phone equivalent;
 * [active] is the open session's persistent fill, and a press lights the same
 * accent.
 *
 * Geometry: the fill is an inset rounded pill (the desktop's rounded row)
 * rather than an edge-to-edge band, and its text starts at 16dp, the same
 * line as the group headers. The trailing overflow button lives outside this
 * composable, in the screen.
 */
@Composable
fun SessionRow(
    item: SessionListItem,
    active: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    val activeOutline = if (active) {
        Modifier.border(1.dp, palette.border.copy(alpha = 0.6f), shape)
    } else {
        Modifier
    }
    LhPressable(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x2),
        shape = shape,
        restColor = if (active) palette.accent else Color.Transparent,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.sessionRowMin)
                .then(activeOutline)
                .padding(horizontal = LhSpacing.x2, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            if (item.busy || item.compacting) {
                BrailleSpinner(color = palette.foreground)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(LhSpacing.x1),
            ) {
                LhText(
                    text = item.title,
                    style = headingStyle(LhType.lg, palette.foreground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LhText(
                    text = sessionMeta(item, nowMillis),
                    style = uiStyle(LhType.xs, palette.mutedForeground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.kind == SessionKind.PRACTICE) {
                DumbbellGlyph(tint = palette.mutedForeground.copy(alpha = 0.7f))
            }
        }
    }
}

/**
 * One quiet full-width affordance: the desktop sidebar's "Teaching" /
 * "Practice" create rows and its bottom-pinned Settings entry
 * (`rounded-md px-2 py-1.5 text-xs uppercase tracking-wider`).
 */
@Composable
fun SessionQuietRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: @Composable () -> Unit,
) {
    val palette = lhPalette()
    LhPressable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.sessionRowMin)
                .padding(horizontal = LhSpacing.x2, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            glyph()
            LhText(
                text = label,
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    letterSpacing = LhTracking.wider,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
