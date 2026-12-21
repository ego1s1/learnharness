package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette

/**
 * The phone top bar, the one header both screens use
 * (`components/top-bar.tsx`: `h-15`, `border-b border-border px-3`, `gap-3`).
 *
 * The desktop bar is a window drag band with a sidebar toggle and native
 * traffic-light clearance. On a phone none of that exists: an optional back
 * affordance leads, the serif title owns the flexible middle, and the
 * caller's trailing content (the phase chip) sits at the end. The title law
 * still holds: a chrome-less creation surface passes no title.
 */
@Composable
fun LhTopBar(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    title: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val palette = lhPalette()
    Column(modifier.fillMaxWidth().background(palette.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(LhDimens.topBar)
                .padding(horizontal = LhSpacing.x3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
        ) {
            if (onBack != null) {
                LhIconButton(
                    description = "Back",
                    onClick = onBack,
                    size = LhDimens.chromeButton,
                    shape = RoundedCornerShape(LhRadius.md),
                    pressedBackground = palette.accent,
                ) {
                    BackGlyph(tint = palette.foreground, dimension = 18.dp)
                }
            }
            if (!title.isNullOrBlank()) {
                // Weight (not a fixed width) keeps the title the only thing
                // that shrinks: the trailing controls stay pinned to the end
                // and the single line ellipsizes instead of wrapping.
                LhText(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = headingStyle(LhType.xl, palette.foreground).copy(letterSpacing = LhTracking.tight),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
                content = trailing,
            )
        }
        LhDivider(color = palette.border)
    }
}
