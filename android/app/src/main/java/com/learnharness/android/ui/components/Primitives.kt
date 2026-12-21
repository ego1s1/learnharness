package com.learnharness.android.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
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
    softWrap: Boolean = true,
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
        softWrap = softWrap,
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
 * The system's reduced-motion signal, read once per process: the animator
 * duration scale is zero when animations are turned off (the same read
 * MainActivity makes). Cached so a screenful of pressables does not repeat
 * the provider query.
 */
private var reducedMotionCache: Boolean? = null

@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val cached = reducedMotionCache
        if (cached != null) return@remember cached
        val value = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: Exception) {
            false
        }
        reducedMotionCache = value
        value
    }
}

/**
 * The shared press surface behind [LhPressable] and [LhIconButton].
 *
 * Feedback is layered so it stays visible whatever colors a caller supplies:
 * the caller's pressed fill, then a subtle wash (theme ink on a dark fill, the
 * page tone on a light one), and an optional spring scale for compact targets.
 * Keyboard / D-pad focus draws an inset ring whose tone flips against the fill
 * so it never disappears on the light selected chip.
 */
@Composable
private fun PressSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    restColor: Color = Color.Transparent,
    pressedColor: Color = restColor,
    pressScale: Float = 1f,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) pressScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "press-scale",
    )
    val fill = if (pressed) pressedColor else restColor
    // A wash on top of the caller's fill: lighten dark surfaces, darken light
    // ones, so a press reads even when pressedColor == restColor.
    val wash = if (fill.luminance() > 0.2f) {
        LearnharnessTheme.colors.background.copy(alpha = 0.12f)
    } else {
        LearnharnessTheme.colors.foreground.copy(alpha = 0.06f)
    }
    val focusRing = if (fill.luminance() > 0.2f) {
        LearnharnessTheme.colors.background
    } else {
        LearnharnessTheme.colors.foreground
    }
    Box(
        modifier = modifier
            .then(
                if (pressScale < 1f) {
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(fill)
            .then(if (pressed) Modifier.background(wash) else Modifier)
            .then(if (focused) Modifier.border(2.dp, focusRing, shape) else Modifier)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/**
 * A surface with the desktop's "immediate fill" feedback: no ripple, the
 * background snaps to [pressedColor] while the touch is down (the app's
 * hover/active language, translated to touch), plus a shared subtle wash so
 * every call site gets a visible press even without explicit colors.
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
    PressSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        restColor = restColor,
        pressedColor = pressedColor,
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
    PressSurface(
        onClick = onClick,
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .semantics {
                contentDescription = description
                role = Role.Button
            },
        enabled = enabled,
        shape = shape,
        restColor = background,
        pressedColor = pressedBackground,
        pressScale = 0.96f,
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
