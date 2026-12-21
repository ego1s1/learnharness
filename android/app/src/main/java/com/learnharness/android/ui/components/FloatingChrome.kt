package com.learnharness.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle

/**
 * The floating bottom chrome, after Mori's MainNavigator pattern without
 * Material components. A pill carries Home and Settings. The selected
 * destination expands to icon plus label on a spring, filled with the
 * Monet accent. Beside it sits the create button, a rounded square that
 * rotates its plus into a close glyph and springs open a Teaching and
 * Practice menu.
 */
@Composable
fun FloatingChrome(
    settingsSelected: Boolean,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onNewTeaching: () -> Unit,
    onNewPractice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    var menuOpen by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = LhSpacing.x4),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedVisibility(
                visible = menuOpen,
                enter = fadeIn(spring()) + scaleIn(spring(), transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.85f, 1f)),
                exit = fadeOut(spring()) + scaleOut(spring(), transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.85f, 1f)),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
                    modifier = Modifier.padding(bottom = LhSpacing.x3),
                ) {
                    CreateOption(
                        label = "Teaching session",
                        filled = true,
                        onClick = {
                            menuOpen = false
                            onNewTeaching()
                        },
                    ) { tint -> PlusGlyph(tint = tint, dimension = 14.dp) }
                    CreateOption(
                        label = "Practice session",
                        filled = false,
                        onClick = {
                            menuOpen = false
                            onNewPractice()
                        },
                    ) { tint -> DumbbellGlyph(tint = tint, dimension = 14.dp) }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
            ) {
                val pill = RoundedCornerShape(percent = 50)
                // Fixed total width. Destinations share it in equal weighted
                // slots, so the selected label expanding cannot move the
                // pill, the plus button, or anything else on screen.
                Row(
                    modifier = Modifier
                        .width(272.dp)
                        .clip(pill)
                        .background(palette.background)
                        .border(1.dp, palette.border, pill)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(LhSpacing.x1),
                ) {
                    NavDestination(
                        label = "Home",
                        selected = !settingsSelected,
                        onClick = onHome,
                        modifier = Modifier.weight(1f),
                    ) { tint -> HomeGlyph(tint = tint, dimension = 20.dp) }
                    NavDestination(
                        label = "Settings",
                        selected = settingsSelected,
                        onClick = onSettings,
                        modifier = Modifier.weight(1f),
                    ) { tint -> GearGlyph(tint = tint, dimension = 20.dp) }
                    SearchButton(onClick = onSearch)
                }
                val rotation by animateFloatAsState(
                    targetValue = if (menuOpen) 45f else 0f,
                    animationSpec = spring(),
                    label = "fab-rotation",
                )
                val fabShape = RoundedCornerShape(18.dp)
                LhPressable(
                    onClick = { menuOpen = !menuOpen },
                    modifier = Modifier.clip(fabShape),
                    shape = fabShape,
                    restColor = palette.foreground,
                    pressedColor = palette.foreground.copy(alpha = 0.85f),
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(56.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.rotate(rotation)) {
                            PlusGlyph(tint = palette.background, dimension = 20.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchButton(onClick: () -> Unit) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    LhPressable(
        onClick = onClick,
        modifier = Modifier
            .width(52.dp)
            .clip(shape)
            .semantics { contentDescription = "Search sessions" },
        shape = shape,
        pressedColor = palette.accent,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            SearchGlyph(tint = palette.mutedForeground, dimension = 20.dp)
        }
    }
}

@Composable
private fun NavDestination(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    LhPressable(
        onClick = onClick,
        modifier = modifier.clip(shape),
        shape = shape,
        restColor = if (selected) palette.accent else Color.Transparent,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier.height(48.dp).padding(horizontal = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            icon(if (selected) palette.foreground else palette.mutedForeground)
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(spring()) + fadeIn(spring()),
                exit = shrinkHorizontally(spring()) + fadeOut(spring()),
            ) {
                LhText(
                    text = label,
                    style = uiStyle(LhType.base, palette.foreground, FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CreateOption(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val palette = lhPalette()
    val pill = RoundedCornerShape(percent = 50)
    val container = if (filled) palette.foreground else palette.accent
    val ink = if (filled) palette.background else palette.foreground
    LhPressable(
        onClick = onClick,
        modifier = Modifier.clip(pill),
        shape = pill,
        restColor = container,
        pressedColor = container.copy(alpha = 0.85f),
    ) {
        Row(
            modifier = Modifier.height(52.dp).padding(horizontal = LhSpacing.x4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            icon(ink)
            LhText(
                text = label,
                style = uiStyle(LhType.base, ink, FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}
