package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.GraphChainSummary
import dev.learnharness.android.session.GraphNodeDetailState

/**
 * The proposition detail card on the phone (parity row 19, after the chain
 * list and the canvas).
 *
 * The desktop anchors a floating card under the clicked node
 * (`components/graph-view.tsx`: `NodeCardText` + the Sessions list). On a
 * phone column the same surface is a full-width card:
 *
 * - the serif title is the node's name, with a 48dp close affordance,
 * - the statement as teaching prose (falling back to the name when the
 *   ledger has none, [GraphNodeDetailState.statement]),
 * - alias chips for the phrasings the sessions used,
 * - two chain groups - "Premise of" and "Conclusion of" - with 48dp rows
 *   showing the formatted chain line and its meta, each row reporting the
 *   whole summary through [onOpenChain],
 * - the quiet states: a standalone proposition, and an id no longer in the
 *   snapshot.
 *
 * Every visual decision comes from the design tokens ([lhPalette],
 * [LhType], [LhSpacing]); the card is built from the app's own primitives
 * ([LhText], [LhProse], [LhPressable], [LhIconButton]) - no Material
 * component is involved.
 */
@Composable
fun GraphNodeDetail(
    state: GraphNodeDetailState,
    onOpenChain: (GraphChainSummary) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.xl)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border, shape)
            .padding(LhSpacing.x4),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            LhText(
                text = if (state.isMissing) "Proposition not found" else state.title,
                modifier = Modifier.weight(1f),
                style = headingStyle(LhType.xl, palette.foreground),
            )
            LhIconButton(
                description = "Close proposition detail",
                onClick = onClose,
                pressedBackground = palette.accent,
            ) {
                CloseGlyph(tint = palette.mutedForeground, dimension = 12.dp)
            }
        }

        if (state.isMissing) {
            LhText(
                text = "It is not part of the current graph snapshot.",
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
            return@Column
        }

        LhProse(text = state.statement, color = palette.mutedForeground)

        if (state.aliases.isNotEmpty()) {
            Spacer(Modifier.height(LhSpacing.x3))
            SectionLabel(text = "Also phrased as")
            Spacer(Modifier.height(LhSpacing.x2))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                state.aliases.forEach { alias -> AliasChip(alias) }
            }
        }

        if (state.premiseOf.isNotEmpty()) {
            Spacer(Modifier.height(LhSpacing.x3))
            ChainGroup(title = "Premise of", chains = state.premiseOf, onOpenChain = onOpenChain)
        }
        if (state.conclusionOf.isNotEmpty()) {
            Spacer(Modifier.height(LhSpacing.x3))
            ChainGroup(title = "Conclusion of", chains = state.conclusionOf, onOpenChain = onOpenChain)
        }
        if (state.chainCount == 0) {
            Spacer(Modifier.height(LhSpacing.x3))
            LhText(
                text = "No chains touch this proposition yet.",
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
        }
    }
}

/** One uppercase group heading with its chain count, then its rows. */
@Composable
private fun ChainGroup(
    title: String,
    chains: List<GraphChainSummary>,
    onOpenChain: (GraphChainSummary) -> Unit,
) {
    val palette = lhPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        LhText(
            text = title.uppercase(),
            modifier = Modifier.weight(1f),
            style = uiStyle(
                LhType.xs,
                palette.mutedForeground,
                FontWeight.Medium,
                letterSpacing = LhTracking.wider,
            ),
        )
        LhText(
            text = countLabel(chains.size, "chain"),
            style = uiStyle(LhType.xs, palette.mutedForeground.copy(alpha = 0.8f)),
        )
    }
    chains.forEach { chain ->
        ChainRow(chain = chain, onClick = { onOpenChain(chain) })
    }
}

/**
 * One chain at the list row's readings - the formatted argument line and the
 * proposition/date meta - at the phone's 48dp touch floor.
 */
@Composable
private fun ChainRow(chain: GraphChainSummary, onClick: () -> Unit) {
    val palette = lhPalette()
    LhPressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = LhSpacing.x2, vertical = LhSpacing.x1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            Column(Modifier.weight(1f)) {
                LhText(
                    text = chain.line,
                    style = uiStyle(LhType.base, palette.foreground, FontWeight.Medium),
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

/** A quiet uppercase section heading. */
@Composable
private fun SectionLabel(text: String) {
    LhText(
        text = text.uppercase(),
        modifier = Modifier.padding(horizontal = LhSpacing.x2),
        style = uiStyle(
            LhType.xs,
            lhPalette().mutedForeground,
            FontWeight.Medium,
            letterSpacing = LhTracking.wider,
        ),
    )
}

/** One recorded phrasing: an outlined pill, never a button. */
@Composable
private fun AliasChip(alias: String) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x1),
    ) {
        LhText(text = alias, style = uiStyle(LhType.xs, palette.mutedForeground))
    }
}

/** "1 chain" / "3 chains". */
private fun countLabel(count: Int, noun: String): String =
    "$count $noun${if (count == 1) "" else "s"}"

/** The table's date column: the ISO day, or an honest blank. */
private fun chainDate(createdAt: String): String =
    createdAt.take(10).ifBlank { "no date" }
