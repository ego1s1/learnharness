package com.learnharness.android.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle

/**
 * The theme import row from the desktop appearance settings: the active
 * theme's name, an Import affordance, and the refusal line underneath.
 *
 * A 48dp touch target built from [LhText], [LhPressable] and the desktop
 * tokens - no Material. The row owns no state: [onImport] opens the picker in
 * the caller, and [error] is the message of a typed import failure.
 */
@Composable
fun ThemeImportRow(
    themeName: String,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    val palette = lhPalette()
    val buttonShape = RoundedCornerShape(LhRadius.md)
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
        ) {
            Column(Modifier.weight(1f)) {
                LhText(
                    text = "Theme",
                    style = uiStyle(
                        LhType.xs,
                        palette.mutedForeground,
                        letterSpacing = LhTracking.wide,
                    ),
                )
                LhText(
                    text = themeName,
                    style = uiStyle(LhType.base, palette.foreground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LhPressable(
                onClick = onImport,
                shape = buttonShape,
                pressedColor = palette.accent,
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = LhDimens.chromeButton)
                        .border(1.dp, palette.border, buttonShape)
                        .padding(horizontal = LhSpacing.x3),
                    contentAlignment = Alignment.Center,
                ) {
                    LhText("Import", style = uiStyle(LhType.sm, palette.foreground))
                }
            }
        }
        if (error != null) {
            LhText(
                text = error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = LhSpacing.x4, end = LhSpacing.x4, bottom = LhSpacing.x2),
                style = uiStyle(LhType.xs, palette.error),
            )
        }
    }
}
