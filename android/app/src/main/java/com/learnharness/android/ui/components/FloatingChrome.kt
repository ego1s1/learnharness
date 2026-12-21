package com.learnharness.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle

/**
 * The floating bottom chrome, after Mori's MainNavigator pattern without
 * Material components. A pill carries Home, Graph, Settings and Search. The
 * selected destination sits on a high-contrast chip drawn from the accent-line
 * token (the wallpaper hue under Monet, the grey accent on Desktop). Beside it
 * sits the create button, a rounded square that rotates its plus into a close
 * glyph and springs open a Teaching and Practice menu.
 */
@Composable
fun FloatingChrome(
    settingsSelected: Boolean,
    graphSelected: Boolean = false,
    onHome: () -> Unit,
    onGraph: () -> Unit = {},
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onNewTeaching: () -> Unit,
    onNewPractice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val reducedMotion = rememberReducedMotion()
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
                enter = if (reducedMotion) {
                    fadeIn(tween(durationMillis = 90))
                } else {
                    fadeIn(tween(durationMillis = 140)) +
                        expandVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            expandFrom = Alignment.Bottom,
                        )
                },
                exit = fadeOut(tween(durationMillis = 90)) +
                    if (reducedMotion) {
                        shrinkVertically(animationSpec = snap(), shrinkTowards = Alignment.Bottom)
                    } else {
                        shrinkVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            shrinkTowards = Alignment.Bottom,
                        )
                    },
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
                        modifier = if (reducedMotion) {
                            Modifier
                        } else {
                            Modifier.animateEnterExit(
                                enter = fadeIn(tween(durationMillis = 160, delayMillis = 30)) +
                                    slideInVertically(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    ) { it / 3 },
                                exit = fadeOut(tween(durationMillis = 70)),
                            )
                        },
                    ) { tint -> PlusGlyph(tint = tint, dimension = 14.dp) }
                    CreateOption(
                        label = "Practice session",
                        filled = false,
                        onClick = {
                            menuOpen = false
                            onNewPractice()
                        },
                        modifier = if (reducedMotion) {
                            Modifier
                        } else {
                            Modifier.animateEnterExit(
                                enter = fadeIn(tween(durationMillis = 160, delayMillis = 75)) +
                                    slideInVertically(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessLow,
                                        ),
                                    ) { it / 3 },
                                exit = fadeOut(tween(durationMillis = 70)),
                            )
                        },
                    ) { tint -> DumbbellGlyph(tint = tint, dimension = 13.dp) }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
            ) {
                val pill = RoundedCornerShape(percent = 50)
                // Fixed total width. Destinations share it in equal weighted
                // slots, so the selected chip cannot move the pill, the plus
                // button, or anything else on screen.
                //
                // Elevation is tonal, not shadowed: the pill sits one step
                // above the page (`card`), the border softens its edge, and the
                // selected chip is the brightest layer.
                Row(
                    modifier = Modifier
                        .width(260.dp)
                        .clip(pill)
                        .background(palette.card)
                        .border(1.dp, palette.border.copy(alpha = 0.7f), pill)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(LhSpacing.x1),
                ) {
                    NavDestination(
                        label = "Home",
                        selected = !settingsSelected && !graphSelected,
                        onClick = onHome,
                        modifier = Modifier.weight(1f),
                    ) { tint -> HomeGlyph(tint = tint, dimension = 20.dp) }
                    NavDestination(
                        label = "Graph",
                        selected = graphSelected,
                        onClick = onGraph,
                        modifier = Modifier.weight(1f),
                    ) { tint -> GraphGlyph(tint = tint, dimension = 21.dp) }
                    NavDestination(
                        label = "Settings",
                        selected = settingsSelected,
                        onClick = onSettings,
                        modifier = Modifier.weight(1f),
                    ) { tint -> GearGlyph(tint = tint, dimension = 18.dp) }
                    SearchButton(onClick = onSearch)
                }
                val rotation by animateFloatAsState(
                    targetValue = if (menuOpen) 45f else 0f,
                    animationSpec = if (reducedMotion) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        )
                    },
                    label = "fab-rotation",
                )
                val fabShape = RoundedCornerShape(LhRadius.xl)
                LhPressable(
                    onClick = { menuOpen = !menuOpen },
                    modifier = Modifier
                        .clip(fabShape)
                        .semantics {
                            contentDescription = "Create session"
                            stateDescription = if (menuOpen) "Menu expanded" else "Menu collapsed"
                        },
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
        pressedColor = palette.mutedForeground.copy(alpha = 0.16f),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            SearchGlyph(tint = palette.mutedForeground, dimension = 19.dp)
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
        modifier = modifier
            .clip(shape)
            .semantics { contentDescription = label },
        shape = shape,
        restColor = if (selected) palette.accentLine else Color.Transparent,
        pressedColor = if (selected) {
            palette.accentLine.copy(alpha = 0.85f)
        } else {
            palette.mutedForeground.copy(alpha = 0.16f)
        },
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            icon(if (selected) palette.background else palette.mutedForeground)
        }
    }
}

@Composable
private fun CreateOption(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
) {
    val palette = lhPalette()
    val pill = RoundedCornerShape(percent = 50)
    val container = if (filled) palette.foreground else palette.accent
    val ink = if (filled) palette.background else palette.foreground
    LhPressable(
        onClick = onClick,
        modifier = modifier.clip(pill),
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
