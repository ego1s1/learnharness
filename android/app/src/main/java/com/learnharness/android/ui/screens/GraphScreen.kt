package com.learnharness.android.ui.screens

import com.learnharness.android.ui.design.LhTracking
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.GraphCanvas
import com.learnharness.android.ui.components.HomeDraftComposer
import com.learnharness.android.ui.components.GraphNodeDetail
import com.learnharness.android.ui.components.ChevronGlyph
import com.learnharness.android.ui.components.CloseGlyph
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.components.SearchGlyph
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.GraphChainSummary
import dev.learnharness.android.session.GraphListStatus
import dev.learnharness.android.session.GraphListUiState

/**
 * The knowledge graph's chain list, the phone's first graph surface
 * (parity row 19; plan PR-7: chain list first, the canvas later).
 *
 * It parallels the desktop chain table (`components/chain-table.tsx`) in one
 * column:
 *
 * - the serif "Graph" title in the shared top bar,
 * - a search pill over the chains (the holder fuzzy-filters by member name,
 *   statement and aliases),
 * - a "Chains" heading with the snapshot count (`N chains · M nodes`, the
 *   desktop top bar's line),
 * - 64dp chain rows: the conclusion label, the formatted chain line, and a
 *   meta line with the proposition count and date,
 * - the quiet states: loading, an empty graph, no search match, and a
 *   failed read with retry.
 *
 * The opened chain carries the fill (the desktop selection), and every tap
 * reports the whole summary through [onOpenChain] so the host can open the
 * conclusion's session or node. Rows are pure: the screen owns no state and
 * reads only the design tokens ([lhPalette], [LhType], [LhSpacing]); there is
 * no Material component.
 */
@Composable
fun GraphScreen(
    state: GraphListUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onOpenChain: (GraphChainSummary) -> Unit,
    onRetry: () -> Unit,
    onSubmitDraft: (dev.learnharness.android.session.HomeDraftSubmission) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    var showCanvas by remember { mutableStateOf(false) }
    var detailNodeId by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        LhTopBar(onBack = onBack, title = "Graph")
        Spacer(Modifier.height(LhSpacing.x3))
        GraphSearchField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x4),
        )
        Spacer(Modifier.height(LhSpacing.x2))

        var draft by remember { mutableStateOf(dev.learnharness.android.session.HomeDraftState()) }
        when (val status = state.status) {
            is GraphListStatus.Loading -> GraphNotice(
                text = "Loading graph…",
                color = palette.mutedForeground,
            )

            is GraphListStatus.Failed -> GraphFailure(
                message = status.message,
                onRetry = onRetry,
            )

            is GraphListStatus.Ready -> {
                GraphViewToggle(
                    showCanvas = showCanvas,
                    onShowCanvasChange = { showCanvas = it },
                    modifier = Modifier.padding(horizontal = LhSpacing.x4),
                )
                Spacer(Modifier.height(LhSpacing.x2))
                if (detailNodeId != null) {
                    GraphNodeDetail(
                        state = dev.learnharness.android.session.GraphNodeDetailState.from(state, detailNodeId!!),
                        onOpenChain = { chain ->
                            detailNodeId = null
                            onOpenChain(chain)
                        },
                        onClose = { detailNodeId = null },
                        modifier = Modifier.weight(1f),
                    )
                } else if (showCanvas) {
                    GraphCanvas(
                        nodes = state.nodes,
                        chains = state.visibleChains,
                        onNodeSelected = { node -> detailNodeId = node.id },
                        selectedNodeId = state.chains
                            .firstOrNull { it.id == state.selectedChainId }?.conclusion?.id,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    GraphChainList(
                        state = state,
                        onOpenChain = onOpenChain,
                        modifier = Modifier.weight(1f),
                    )
                }
                HomeDraftComposer(
                    state = draft,
                    onTopicChange = { draft = draft.copy(topic = it) },
                    onKindChange = { draft = draft.copy(kind = it) },
                    onSubmit = { draft.submission()?.let(onSubmitDraft) },
                    modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
                )
                Spacer(Modifier.height(92.dp))
            }
        }
    }
}

/** The search pill: magnifier, field, clear. Mirrors the other list screens. */
@Suppress("DEPRECATION")
@Composable
private fun GraphSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(palette.background)
            .border(1.dp, palette.border, shape)
            .padding(horizontal = LhSpacing.x4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        SearchGlyph(
            tint = palette.mutedForeground.copy(alpha = 0.8f),
            dimension = 18.dp,
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            textStyle = uiStyle(LhType.lg, palette.foreground),
            cursorBrush = SolidColor(palette.foreground),
            singleLine = true,
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        LhText(
                            text = "Search chains",
                            style = uiStyle(LhType.lg, palette.mutedForeground.copy(alpha = 0.6f)),
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotEmpty()) {
            LhPressable(
                onClick = { onValueChange("") },
                modifier = Modifier.clip(RoundedCornerShape(percent = 50)),
                shape = RoundedCornerShape(percent = 50),
                pressedColor = palette.accent,
            ) {
                Box(
                    Modifier.height(LhDimens.chromeButton).padding(horizontal = LhSpacing.x2),
                    contentAlignment = Alignment.Center,
                ) {
                    CloseGlyph(tint = palette.mutedForeground, dimension = 12.dp)
                }
            }
        }
    }
}

/** The heading, the snapshot count, and the chain rows (or the quiet state). */
@Composable
private fun GraphChainList(
    state: GraphListUiState,
    onOpenChain: (GraphChainSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val visible = state.visibleChains
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            LhText(
                text = "Chains",
                modifier = Modifier.weight(1f),
                style = headingStyle(LhType.lg, palette.foreground),
            )
            LhText(
                text = "${countLabel(state.chains.size, "chain")} · ${countLabel(state.nodes.size, "node")}",
                style = uiStyle(LhType.xs, palette.mutedForeground),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(bottom = LhSpacing.x8),
        ) {
            if (visible.isEmpty()) {
                item(key = "empty") { GraphEmptyState(searching = state.searching) }
            } else {
                items(visible, key = { it.id }) { chain ->
                    GraphChainRow(
                        chain = chain,
                        selected = chain.id == state.selectedChainId,
                        onClick = { onOpenChain(chain) },
                    )
                }
            }
        }
    }
}

/**
 * One chain at the desktop row's three readings: the conclusion label, the
 * chain line, and the meta line (proposition count + date). 64dp minimum,
 * the app's session-row rhythm; the opened chain keeps the accent fill.
 */
@Composable
private fun GraphChainRow(
    chain: GraphChainSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    LhPressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        restColor = if (selected) palette.accent else Color.Transparent,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.sessionRowMin)
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            Column(Modifier.weight(1f)) {
                LhText(
                    text = chain.label,
                    style = uiStyle(LhType.base, palette.foreground, FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LhText(
                    text = chain.line,
                    style = uiStyle(LhType.xs, palette.mutedForeground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LhText(
                    text = "${countLabel(chain.propositionCount, "proposition")} · ${chainDate(chain.createdAt)}",
                    style = uiStyle(LhType.xs, palette.mutedForeground.copy(alpha = 0.8f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ChevronGlyph(expanded = false, tint = palette.mutedForeground, dimension = 12.dp)
        }
    }
}

/** The empty graph and the no-match search, one centered column each. */
@Composable
private fun GraphEmptyState(searching: Boolean) {
    val palette = lhPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x8, vertical = LhSpacing.x8),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChainGlyph(tint = palette.mutedForeground.copy(alpha = 0.4f), dimension = 40.dp)
        Spacer(Modifier.height(LhSpacing.x3))
        LhText(
            text = if (searching) "No matching chains" else "Knowledge graph",
            style = headingStyle(LhType.xl, palette.foreground),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(LhSpacing.x1))
        LhText(
            text = if (searching) {
                "Try another search."
            } else {
                "Start a session to begin learning."
            },
            style = uiStyle(LhType.sm, palette.mutedForeground),
            textAlign = TextAlign.Center,
        )
    }
}

/** A centered quiet line (loading). */
@Composable
private fun GraphNotice(text: String, color: Color) {
    LhText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x6),
        style = uiStyle(LhType.sm, color),
        textAlign = TextAlign.Center,
    )
}

/** The failed read: the desktop copy, the reason, and a retry. */
@Composable
private fun GraphFailure(message: String, onRetry: () -> Unit) {
    val palette = lhPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LhText(
            text = "Unable to load knowledge graph.",
            style = uiStyle(LhType.sm, palette.foreground),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(LhSpacing.x1))
        LhText(
            text = message,
            style = uiStyle(LhType.xs, palette.mutedForeground),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(LhSpacing.x3))
        GraphAction(label = "Retry", onClick = onRetry)
    }
}

/** A bordered 48dp text action (the retry seam). */
@Composable
private fun GraphAction(label: String, onClick: () -> Unit) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    LhPressable(
        onClick = onClick,
        shape = shape,
        modifier = Modifier
            .clip(shape)
            .border(1.dp, palette.border, shape),
        pressedColor = palette.accent,
    ) {
        Box(
            modifier = Modifier
                .height(LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x4),
            contentAlignment = Alignment.Center,
        ) {
            LhText(
                text = label,
                style = uiStyle(LhType.sm, palette.foreground, FontWeight.Medium),
            )
        }
    }
}

/** Two premises joining a conclusion: the empty state's quiet mark. */
@Composable
private fun ChainGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 40.dp) {
    Canvas(modifier.size(dimension)) {
        val width = size.width
        val height = size.height
        val radius = size.minDimension * 0.075f
        val stroke = size.minDimension * 0.04f
        val leftTop = Offset(width * 0.2f, height * 0.3f)
        val leftBottom = Offset(width * 0.2f, height * 0.7f)
        val right = Offset(width * 0.8f, height * 0.5f)
        drawLine(tint, leftTop, right, stroke, cap = StrokeCap.Round)
        drawLine(tint, leftBottom, right, stroke, cap = StrokeCap.Round)
        for (point in listOf(leftTop, leftBottom, right)) {
            drawCircle(tint, radius = radius, center = point)
        }
    }
}

/** "1 chain" / "3 chains". */
private fun countLabel(count: Int, noun: String): String =
    "$count $noun${if (count == 1) "" else "s"}"

/** The table's date column: the ISO day, or an honest blank. */
private fun chainDate(createdAt: String): String =
    createdAt.take(10).ifBlank { "no date" }


@Composable
private fun GraphViewToggle(
    showCanvas: Boolean,
    onShowCanvasChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val pill = RoundedCornerShape(percent = 50)
    Row(
        modifier = modifier
            .clip(pill)
            .background(palette.background)
            .border(1.dp, palette.border.copy(alpha = 0.6f), pill)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf("Chains" to false, "Canvas" to true).forEach { (label, canvas) ->
            val active = showCanvas == canvas
            LhPressable(
                onClick = { onShowCanvasChange(canvas) },
                modifier = Modifier.weight(1f),
                shape = pill,
                restColor = if (active) palette.accent else Color.Transparent,
                pressedColor = palette.accent,
            ) {
                Box(
                    Modifier.fillMaxWidth().height(44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LhText(
                        text = label,
                        style = uiStyle(
                            LhType.xs,
                            if (active) palette.foreground else palette.mutedForeground,
                            letterSpacing = LhTracking.wider,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
