package com.learnharness.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhPalette
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.GraphChainSummary
import dev.learnharness.android.session.GraphLayout
import dev.learnharness.android.session.GraphNodeSummary
import dev.learnharness.android.session.graphForceLayout
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The knowledge graph as a canvas (parity row 19, after the chain list).
 *
 * The desktop's renderer (`components/graph-canvas.ts`) is a hand-rolled
 * Canvas 2D over d3-force world positions. The phone keeps the same
 * division of labor at its basic level:
 *
 * - layout is pure and deterministic ([graphLayout]): layered by longest
 *   premise depth, normalized to `0..1`, isolated propositions in a final
 *   row;
 * - this composable only draws that data and reports touch intents: premise
 *   to conclusion arrows, node discs with clamped labels, pan by drag, and a
 *   tap that selects the nearest node through [onNodeSelected];
 * - colors are the live theme tokens ([lhPalette]), so a Monet wallpaper
 *   palette and the fixed desktop skin both flow through unchanged.
 *
 * Compose foundation primitives only ([Canvas] and pointer input) - no
 * Material component is involved.
 */
@Composable
fun GraphCanvas(
    nodes: List<GraphNodeSummary>,
    chains: List<GraphChainSummary>,
    onNodeSelected: (GraphNodeSummary) -> Unit,
    modifier: Modifier = Modifier,
    selectedNodeId: String? = null,
) {
    val palette = lhPalette()
    val layout = remember(nodes, chains) { graphForceLayout(nodes, chains) }
    val members = remember(nodes, chains) {
        val byId = LinkedHashMap<String, GraphNodeSummary>()
        for (node in nodes) byId.putIfAbsent(node.id, node)
        for (chain in chains) for (member in chain.members) byId.putIfAbsent(member.id, member)
        byId
    }
    // The pointer coroutines outlive recomposition: always report through the
    // newest callback, and read the pan offset from its state (never a stale
    // value captured at first composition).
    val currentOnNodeSelected by rememberUpdatedState(onNodeSelected)
    var pan by remember { mutableStateOf(Offset.Zero) }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = uiStyle(LhType.xs, palette.mutedForeground)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .semantics { contentDescription = "Knowledge graph canvas" }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    pan += dragAmount
                }
            }
            .pointerInput(layout) {
                detectTapGestures { tap ->
                    val hit = nearestNode(layout, tap, size.width.toFloat(), size.height.toFloat(), pan, 24.dp.toPx())
                    if (hit != null) members[hit]?.let(currentOnNodeSelected)
                }
            },
    ) {
        drawGraph(palette, layout, chains, selectedNodeId, pan, textMeasurer, labelStyle)
    }
}

/** The nearest node center within [radius] of [tap], or null (a miss). */
private fun nearestNode(
    layout: GraphLayout,
    tap: Offset,
    width: Float,
    height: Float,
    pan: Offset,
    radius: Float,
): String? {
    var nearest: String? = null
    var nearestDistance = radius
    for (node in layout.nodes) {
        val center = Offset(node.x * width + pan.x, node.y * height + pan.y)
        val distance = (center - tap).getDistance()
        if (distance <= nearestDistance) {
            nearestDistance = distance
            nearest = node.id
        }
    }
    return nearest
}

/** Draws the stage, the arrows, then the discs and labels (back to front). */
private fun DrawScope.drawGraph(
    palette: LhPalette,
    layout: GraphLayout,
    chains: List<GraphChainSummary>,
    selectedNodeId: String?,
    pan: Offset,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
) {
    drawRect(palette.background)
    if (layout.nodes.isEmpty()) return

    val radius = 6.dp.toPx()
    val positions = layout.nodes.associate { node ->
        node.id to Offset(node.x * size.width + pan.x, node.y * size.height + pan.y)
    }

    // Edges first, under every disc: each premise points at its conclusion.
    val edgeColor = palette.mutedForeground.copy(alpha = 0.4f)
    val edgeWidth = 1.dp.toPx()
    val arrowLength = 4.dp.toPx()
    for (chain in chains) {
        val conclusion = positions[chain.conclusion.id] ?: continue
        for (premise in chain.premises) {
            val premiseCenter = positions[premise.id] ?: continue
            drawArrow(premiseCenter, conclusion, edgeColor, edgeWidth, radius, arrowLength)
        }
    }

    for (node in layout.nodes) {
        val center = positions[node.id] ?: continue
        val selected = node.id == selectedNodeId
        drawCircle(palette.card, radius = radius, center = center)
        drawCircle(
            color = if (selected) palette.foreground else palette.border,
            radius = radius,
            center = center,
            style = Stroke(width = if (selected) 2.dp.toPx() else 1.dp.toPx()),
        )

        // Labels clamp to the stage: centered under the disc, then pulled in
        // from either edge (and measured against the stage width) so a long
        // name ellipsizes instead of running off.
        val label = node.name.ifBlank { node.id }
        val margin = 8.dp.toPx()
        val measured = textMeasurer.measure(
            text = label,
            style = labelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(
                maxWidth = (size.width - margin * 2).coerceAtLeast(1f).roundToInt(),
            ),
        )
        val left = (center.x - measured.size.width / 2f)
            .coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
        val top = (center.y + radius + 3.dp.toPx())
            .coerceIn(0f, (size.height - measured.size.height).coerceAtLeast(0f))
        drawText(
            textLayoutResult = measured,
            color = if (selected) palette.foreground else palette.mutedForeground,
            topLeft = Offset(left, top),
        )
    }
}

/** One arrowed edge, shortened to the disc rims, arrowhead at [to]. */
private fun DrawScope.drawArrow(
    from: Offset,
    to: Offset,
    color: Color,
    width: Float,
    radius: Float,
    arrowLength: Float,
) {
    val delta = to - from
    val distance = delta.getDistance()
    if (distance <= radius * 2f) return
    val direction = delta / distance
    val start = from + direction * radius
    val tip = to - direction * radius
    drawLine(color, start, tip, width, cap = StrokeCap.Round)

    val angle = atan2(direction.y, direction.x)
    val spread = 0.5f
    val left = Offset(tip.x - cos(angle - spread) * arrowLength, tip.y - sin(angle - spread) * arrowLength)
    val right = Offset(tip.x - cos(angle + spread) * arrowLength, tip.y - sin(angle + spread) * arrowLength)
    drawLine(color, tip, left, width, cap = StrokeCap.Round)
    drawLine(color, tip, right, width, cap = StrokeCap.Round)
}
