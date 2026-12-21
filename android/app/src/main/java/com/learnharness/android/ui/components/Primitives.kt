package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.proseStyle
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.theme.LearnharnessTheme

/**
 * The app's four primitives over Compose foundation: text, a hairline, a
 * pressable surface, and an icon button. There is no Material component in the
 * phone UI; `BasicText` / `BasicTextField` / `Box` / `Row` / `Column` / `Canvas`
 * are the whole toolkit, and every visual decision comes from the design
 * tokens.
 */

/** The one text entry point: theme family, explicit color, no Material Text. */
@Composable
fun LhText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = uiStyle(LhType.base, LearnharnessTheme.colors.foreground),
    color: Color = style.color,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
) {
    val resolvedColor = if (color.isUnspecified) LearnharnessTheme.colors.foreground else color
    val merged = style.copy(
        fontFamily = style.fontFamily ?: LearnharnessTheme.typography.fontFamily,
        color = resolvedColor,
        textAlign = textAlign ?: style.textAlign,
    )
    BasicText(
        text = text,
        modifier = modifier,
        style = merged,
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** Teaching prose: the theme's 16sp / 1.5 style. */
@Composable
fun LhProse(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LearnharnessTheme.colors.foreground,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    LhText(
        text = text,
        modifier = modifier,
        style = proseStyle(color, weight),
        color = color,
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** A 1dp rule in the border ink (the desktop `border-border` hairline). */
@Composable
fun LhDivider(
    modifier: Modifier = Modifier,
    color: Color = LearnharnessTheme.colors.border,
) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

/**
 * A surface with the desktop's "immediate fill" feedback: no ripple, the
 * background snaps to [pressedColor] while the touch is down (the app's
 * hover/active language, translated to touch).
 */
@Composable
fun LhPressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    restColor: Color = Color.Transparent,
    pressedColor: Color = restColor,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (pressed) pressedColor else restColor)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick),
        content = content,
    )
}

/**
 * A square icon affordance: the desktop `Button size="icon"` geometry with a
 * custom Canvas glyph. [description] is the accessible name.
 */
@Composable
fun LhIconButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = LhDimens.composerButton,
    shape: Shape = RoundedCornerShape(LhRadius.sendButton),
    background: Color = Color.Transparent,
    pressedBackground: Color = background,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(if (pressed) pressedBackground else background)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
