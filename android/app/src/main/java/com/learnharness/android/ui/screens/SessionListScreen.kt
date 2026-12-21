package com.learnharness.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.DumbbellGlyph
import com.learnharness.android.ui.components.GearGlyph
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.components.PlusGlyph
import com.learnharness.android.ui.components.SearchGlyph
import com.learnharness.android.ui.components.SessionQuietRow
import com.learnharness.android.ui.components.SessionRow
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.SessionListState

/**
 * The session list, the phone's home. It parallels the desktop sidebar's
 * sessions surface (`components/sidebar.tsx`, `SessionsSidebar`):
 *
 * - the wordmark band (here the serif wordmark in the top bar),
 * - the Teaching / Practice create rows,
 * - the "Sessions" caption with the search field,
 * - the three-way kind filter,
 * - the rows (spinner while working, title, state-aware meta, practice mark),
 * - the bottom-pinned Settings entry.
 *
 * The phone drops the desktop's close toggle, folder tree, hover fill,
 * right-click menu, activity dock, and keyboard walk; a tap opens a session.
 * State is a plain snapshot; every user move is a callback.
 */
@Composable
fun SessionListScreen(
    state: SessionListState,
    onNewTeachingSession: () -> Unit,
    onNewPracticeSession: () -> Unit,
    onOpenSession: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onKindFilterChange: (SessionKindFilter) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
) {
    val palette = lhPalette()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        LhTopBar(title = "Learnharness")

        SessionQuietRow(label = "Teaching", onClick = onNewTeachingSession) {
            PlusGlyph(tint = palette.mutedForeground)
        }
        SessionQuietRow(label = "Practice", onClick = onNewPracticeSession) {
            DumbbellGlyph(tint = palette.mutedForeground)
        }

        Spacer(Modifier.height(LhSpacing.x2))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            LhText(
                text = "Sessions",
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground.copy(alpha = 0.7f),
                    letterSpacing = LhTracking.widest,
                ),
            )
            SearchField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(LhSpacing.x2))
        KindFilter(
            selected = state.kindFilter,
            onSelect = onKindFilterChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x3),
        )

        if (state.error != null) {
            Spacer(Modifier.height(LhSpacing.x1))
            LhText(
                text = state.error,
                modifier = Modifier.padding(horizontal = LhSpacing.x3),
                style = uiStyle(LhType.xs, palette.error),
            )
        }

        Spacer(Modifier.height(LhSpacing.x1))
        val rows = state.visibleSessions()
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.sessions == null -> item("loading") {
                    LhText(
                        text = "Loading…",
                        modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x4),
                        style = uiStyle(LhType.xs, palette.mutedForeground),
                    )
                }
                rows.isEmpty() -> item("empty") {
                    LhText(
                        text = if (state.query.isBlank()) "No sessions yet." else "No sessions match.",
                        modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x4),
                        style = uiStyle(LhType.xs, palette.mutedForeground),
                    )
                }
                else -> items(rows, key = { it.id }) { item ->
                    SessionRow(
                        item = item,
                        active = item.id == state.activeSessionId,
                        nowMillis = nowMillis,
                        onClick = { onOpenSession(item.id) },
                    )
                }
            }
        }

        Box(Modifier.padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x1)) {
            SessionQuietRow(label = "Settings", onClick = onOpenSettings) {
                GearGlyph(tint = palette.mutedForeground)
            }
        }
    }
}

/** The sidebar search box (`h-6`, border, magnifier) at a phone touch height. */
// String-based BasicTextField: the query is hoisted in SessionListState, so
// the field owns no duplicate TextFieldState (same call as the composer).
@Suppress("DEPRECATION")
@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.sm)
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(palette.background)
            .border(1.dp, palette.border, shape),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = LhSpacing.x2),
            textStyle = uiStyle(LhType.sm, palette.foreground),
            cursorBrush = SolidColor(palette.foreground),
            singleLine = true,
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        LhText(
                            text = "Search…",
                            style = uiStyle(LhType.sm, palette.mutedForeground.copy(alpha = 0.6f)),
                        )
                    }
                    innerTextField()
                }
            },
        )
        SearchGlyph(
            tint = palette.mutedForeground.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** The three-way filter: one bordered band, the selected segment filled. */
@Composable
private fun KindFilter(
    selected: SessionKindFilter,
    onSelect: (SessionKindFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val bandShape = RoundedCornerShape(LhRadius.md)
    val segmentShape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .clip(bandShape)
            .background(palette.background)
            .border(1.dp, palette.border.copy(alpha = 0.6f), bandShape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SessionKindFilter.entries.forEach { filter ->
            val active = filter == selected
            LhPressable(
                onClick = { onSelect(filter) },
                modifier = Modifier.weight(1f),
                shape = segmentShape,
                restColor = if (active) palette.accent else Color.Transparent,
                pressedColor = palette.accent,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LhText(
                        text = filter.label,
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
