package com.learnharness.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.monoStyle
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.AssistantBlock
import com.learnharness.android.ui.model.MarkerPresentation
import com.learnharness.android.ui.model.TranscriptRow
import com.learnharness.android.ui.model.TranscriptSeam

/**
 * The transcript rows, ported from `components/chat.tsx` (the learner entry and
 * the assistant flow), `components/ai-elements/message.tsx` (prose),
 * `components/artifacts/tool-call-card.tsx` (tool traces),
 * `components/compaction-divider.tsx` and `components/phase-divider.tsx`
 * (markers), and `components/transcript-entry.tsx` (cut/note geometry).
 *
 * Every row is a plain function of its data; expansion is the only local UI
 * state and survives scrolling through `rememberSaveable`.
 */

@Composable
fun TranscriptRowView(row: TranscriptRow, modifier: Modifier = Modifier) {
    when (row) {
        is TranscriptRow.User -> UserRow(row, modifier)
        is TranscriptRow.Assistant -> AssistantRow(row, modifier)
        is TranscriptRow.ToolResult -> ToolResultRow(row, modifier)
        is TranscriptRow.Marker -> MarkerRow(row, modifier)
    }
}

/**
 * The learner passage: `border-l border-muted-foreground/30 bg-card py-1
 * pl-[14px] pr-4`, the "You" label, then prose.
 */
@Composable
private fun UserRow(row: TranscriptRow.User, modifier: Modifier) {
    val palette = lhPalette()
    // The desktop's 1px `border-l-muted-foreground/30` reads as a faint edge on
    // a phone, so the bar is thicker and brighter, and a hairline ring lifts
    // the card off the page (card and background are one step apart).
    val bar = palette.mutedForeground.copy(alpha = 0.5f)
    val shape = RoundedCornerShape(LhRadius.md)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border.copy(alpha = 0.5f), shape)
            .drawBehind {
                drawRect(color = bar, size = Size(3.dp.toPx(), size.height))
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = LhSpacing.x4,
                    end = LhSpacing.x4,
                    top = LhSpacing.x2,
                    bottom = LhSpacing.x2,
                ),
        ) {
            LhText(
                text = "You",
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
            Spacer(Modifier.height(LhSpacing.x1))
            // Learner text is typed UI text, so sans. Serif is tutor prose only.
            LhText(
                text = row.text,
                style = uiStyle(LhType.lg, palette.foreground),
            )
            if (row.images.isNotEmpty() || row.imageCount > 0) {
                Spacer(Modifier.height(LhSpacing.x1))
                SubmittedImages(images = row.images, imageCount = row.imageCount)
            }
        }
    }
}

/** Tutor prose and its reasoning disclosures (`MessageResponse` + `Reasoning`). */
@Composable
private fun AssistantRow(row: TranscriptRow.Assistant, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        row.blocks.forEachIndexed { index, block ->
            when (block) {
                is AssistantBlock.Text -> LhProse(block.text)
                is AssistantBlock.Thinking -> ThinkingBlockView("${row.id}:$index", block)
            }
        }
    }
}

/** The desktop Reasoning disclosure: chevron + shimmer while live, text on open. */
@Composable
private fun ThinkingBlockView(key: String, block: AssistantBlock.Thinking) {
    val palette = lhPalette()
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        // The whole 48dp line is the target; the rounded pressed fill makes the
        // hit area visible on touch.
        LhPressable(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LhRadius.md),
            pressedColor = palette.accent.copy(alpha = 0.5f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                ChevronGlyph(expanded = expanded, tint = palette.mutedForeground, dimension = 10.dp)
                if (block.streaming) {
                    ShimmerLabel(
                        text = "THINKING…",
                        color = palette.mutedForeground,
                        style = uiStyle(
                            LhType.xs,
                            palette.mutedForeground,
                            FontWeight.Medium,
                            letterSpacing = LhTracking.wide,
                        ),
                    )
                } else {
                    LhText(
                        text = "THINKING",
                        style = uiStyle(
                            LhType.xs,
                            palette.mutedForeground,
                            FontWeight.Medium,
                            letterSpacing = LhTracking.wide,
                        ),
                    )
                }
            }
        }
        if (expanded) {
            LhText(
                text = block.text,
                modifier = Modifier.padding(
                    start = 18.dp,
                    top = LhSpacing.x1,
                    bottom = LhSpacing.x1,
                ),
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
        }
    }
}

/**
 * The generic tool trace: one collapsed line (tool name + headline argument +
 * chevron), the input/output/error payloads on expand. Errors keep the
 * desktop's red name and red payload ink.
 */
@Composable
private fun ToolResultRow(row: TranscriptRow.ToolResult, modifier: Modifier) {
    val palette = lhPalette()
    var expanded by rememberSaveable(row.id) { mutableStateOf(false) }
    val failed = row.error != null
    Column(modifier.fillMaxWidth()) {
        LhPressable(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LhRadius.md),
            pressedColor = palette.accent.copy(alpha = 0.6f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(vertical = LhSpacing.x1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                LhText(
                    text = row.toolName.uppercase(),
                    style = uiStyle(
                        LhType.xs,
                        if (failed) palette.error else palette.foreground,
                        FontWeight.Medium,
                        letterSpacing = LhTracking.wide,
                    ),
                )
                LhText(
                    text = row.headline,
                    modifier = Modifier.weight(1f),
                    style = uiStyle(LhType.xs, palette.mutedForeground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ChevronGlyph(expanded = expanded, tint = palette.mutedForeground)
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = LhSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                row.input?.let { ToolPayload("Input", it, maxHeight = 128.dp) }
                when {
                    row.error != null -> ToolPayload("Error", row.error, error = true, maxHeight = 256.dp)
                    row.output != null -> ToolPayload("Output", row.output, maxHeight = 256.dp)
                    row.running -> LhText(
                        text = "running…",
                        style = uiStyle(LhType.xs, palette.mutedForeground).copy(fontStyle = FontStyle.Italic),
                    )
                }
            }
        }
    }
}

/** `.lh-tool-payload`: 12dp radius, border, the code well, capped and scrolling. */
@Composable
private fun ToolPayload(label: String, body: String, error: Boolean = false, maxHeight: Dp) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    Column(verticalArrangement = Arrangement.spacedBy(LhSpacing.x1)) {
        LhText(
            text = label.uppercase(),
            style = uiStyle(
                LhType.xs,
                if (error) palette.error else palette.mutedForeground,
                FontWeight.Medium,
                letterSpacing = LhTracking.wide,
            ),
        )
        // Padding sits outside the scroll so the well's inset stays fixed
        // while the payload scrolls. Mono is the xs rung with xs leading: the
        // 16sp prose leading is too airy for code.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .clip(shape)
                .background(palette.codeWell)
                .border(1.dp, palette.border, shape)
                .padding(LhSpacing.x2)
                .verticalScroll(rememberScrollState()),
        ) {
            LhText(
                text = body,
                style = monoStyle(
                    if (error) palette.error else palette.mutedForeground,
                    size = LhType.xs,
                ).copy(lineHeight = LhType.xsLine),
            )
        }
    }
}

/** A seam or notice: cut (dotted rules + chip), note (centered quiet line), or next. */
@Composable
private fun MarkerRow(row: TranscriptRow.Marker, modifier: Modifier) {
    val palette = lhPalette()
    val label = if (row.meta.isNullOrBlank()) row.label else "${row.label} · ${row.meta}"
    when (row.kind.presentation) {
        MarkerPresentation.CUT -> CutSeam(label, modifier)
        MarkerPresentation.NOTE -> LhText(
            text = label,
            modifier = modifier.fillMaxWidth().padding(vertical = LhSpacing.x1),
            style = uiStyle(LhType.xs, palette.mutedForeground),
            textAlign = TextAlign.Center,
        )
        MarkerPresentation.NEXT -> Row(
            modifier = modifier.fillMaxWidth().padding(vertical = LhSpacing.x1),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ForwardGlyph(tint = palette.mutedForeground)
            Spacer(Modifier.width(6.dp))
            LhText(
                text = label.uppercase(),
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
        }
    }
}

/** The desktop `TranscriptCut`: a 3-line seam, dotted rules flanking a chip. */
@Composable
private fun CutSeam(label: String, modifier: Modifier) {
    val palette = lhPalette()
    Row(
        modifier = modifier.fillMaxWidth().height(LhDimens.transcriptSeam),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
    ) {
        DottedRule(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .border(1.dp, palette.border.copy(alpha = 0.8f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 2.dp),
        ) {
            LhText(
                text = label.uppercase(),
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
        }
        DottedRule(Modifier.weight(1f))
    }
}

/** `border-t-2 border-dotted border-border/50` as a Canvas dash. */
@Composable
private fun DottedRule(modifier: Modifier) {
    val color = lhPalette().border.copy(alpha = 0.5f)
    Canvas(modifier.height(2.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())),
        )
    }
}

/**
 * The seam above a row, exactly the desktop flow's rhythm: half a line inside
 * a run, a full line on a kind change, a 3-line hairline rule when tutor prose
 * ends, and nothing around a cut.
 */
@Composable
fun TranscriptSeamView(seam: TranscriptSeam, modifier: Modifier = Modifier) {
    when (seam) {
        TranscriptSeam.NONE -> Unit
        // The rhythm is measured in transcript lines: half a line inside a run,
        // a full line on a kind change.
        TranscriptSeam.HALF -> Spacer(modifier.height(LhDimens.transcriptLine / 2))
        TranscriptSeam.FULL -> Spacer(modifier.height(LhDimens.transcriptLine))
        TranscriptSeam.RULE -> Box(
            modifier = modifier.fillMaxWidth().height(LhDimens.transcriptSeam),
            contentAlignment = Alignment.Center,
        ) {
            LhDivider()
        }
    }
}
