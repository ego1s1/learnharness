package com.learnharness.android.ui.screens

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.ChevronGlyph
import com.learnharness.android.ui.components.FolderCreateDialog
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.components.PlusGlyph
import com.learnharness.android.ui.components.SearchGlyph
import com.learnharness.android.ui.components.SessionActionMenu
import com.learnharness.android.ui.components.SessionRow
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.SessionListItem
import com.learnharness.android.ui.model.SessionListState
import dev.learnharness.android.session.FolderState
import dev.learnharness.android.session.SessionSection
import dev.learnharness.android.session.groupSessionsByFolder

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
 * The phone drops the desktop's close toggle, hover fill, right-click menu,
 * activity dock, and keyboard walk; a tap opens a session. Folders render as
 * collapsible sections (name, count, tap to toggle) once [folderState] has any;
 * without folders the rows keep the plain Today / Earlier grouping. State is a
 * plain snapshot; every user move is a callback.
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
    /** Increment to focus the search field from the floating navbar. */
    searchFocusSignal: Int = 0,
    /** The folder tree over the rows; empty keeps the recency grouping. */
    folderState: FolderState = FolderState(),
    /** A folder header was tapped: collapse or expand it. */
    onToggleFolder: (String) -> Unit = {},
    onCreateFolder: (String) -> Boolean = { false },
    onRenameSession: (String, String) -> Unit = { _, _ -> },
    onDeleteSession: (String) -> Unit = {},
) {
    val palette = lhPalette()
    val focusManager = LocalFocusManager.current
    var showCreateFolder by remember { mutableStateOf(false) }
    var actionSession by remember { mutableStateOf<SessionListItem?>(null) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        LhTopBar(title = "Learnharness")

        Spacer(Modifier.height(LhSpacing.x4))
        SearchField(
            value = state.query,
            onValueChange = onQueryChange,
            focusSignal = searchFocusSignal,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x4),
        )

        Spacer(Modifier.height(LhSpacing.x2))
        KindFilter(
            selected = state.kindFilter,
            onSelect = onKindFilterChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x3),
        )

        LhPressable(
            onClick = { showCreateFolder = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x3),
            pressedColor = palette.accent,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                PlusGlyph(tint = palette.mutedForeground, dimension = 14.dp)
                LhText(
                    text = "New folder",
                    style = uiStyle(
                        LhType.xs,
                        palette.mutedForeground,
                        letterSpacing = LhTracking.wider,
                    ),
                    maxLines = 1,
                )
            }
        }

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
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = LhSpacing.x4),
        ) {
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
                folderState.folders.isNotEmpty() -> folderSections(
                    rows = rows,
                    folderState = folderState,
                    activeSessionId = state.activeSessionId,
                    nowMillis = nowMillis,
                    onOpenSession = { id -> focusManager.clearFocus(); onOpenSession(id) },
                    onToggleFolder = onToggleFolder,
                    onMenuSession = { actionSession = it },
                )
                else -> {
                    val zone = java.time.ZoneId.systemDefault()
                    val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
                    val todayRows = rows.filter { item ->
                        runCatching {
                            java.time.Instant.parse(item.updatedAt).atZone(zone).toLocalDate() == today
                        }.getOrDefault(false)
                    }
                    val earlierRows = rows - todayRows.toSet()
                    if (todayRows.isNotEmpty()) {
                        item("group-today") { GroupHeader("Today") }
                        items(todayRows, key = { it.id }) { item ->
                            SessionRowWithMenu(
                                item = item,
                                active = item.id == state.activeSessionId,
                                nowMillis = nowMillis,
                                onClick = { focusManager.clearFocus(); onOpenSession(item.id) },
                                onMenu = { actionSession = item },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (earlierRows.isNotEmpty()) {
                        item("group-earlier") { GroupHeader("Earlier") }
                        items(earlierRows, key = { it.id }) { item ->
                            SessionRowWithMenu(
                                item = item,
                                active = item.id == state.activeSessionId,
                                nowMillis = nowMillis,
                                onClick = { focusManager.clearFocus(); onOpenSession(item.id) },
                                onMenu = { actionSession = item },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }

        // Creation lives in the floating chrome's plus button now. This
        // spacer keeps the last row clear of it.
        Spacer(Modifier.height(92.dp))
        actionSession?.let { session ->
            SessionActionMenu(
                session = session,
                onDismiss = { actionSession = null },
                onRename = { title ->
                    onRenameSession(session.id, title)
                    actionSession = null
                },
                onDelete = {
                    onDeleteSession(session.id)
                    actionSession = null
                },
            )
        }
        if (showCreateFolder) {
            FolderCreateDialog(
                onCreate = onCreateFolder,
                onDismiss = { showCreateFolder = false },
                existingNames = folderState.folders.map { it.name },
            )
        }
    }
}

/**
 * Folder sections over the visible rows: each folder's header (name and row
 * count) then its rows, or only the header while collapsed; the unfiled rows
 * come last under a plain "Sessions" header.
 */
private fun LazyListScope.folderSections(
    rows: List<SessionListItem>,
    folderState: FolderState,
    activeSessionId: String?,
    nowMillis: Long,
    onOpenSession: (String) -> Unit,
    onToggleFolder: (String) -> Unit,
    onMenuSession: (SessionListItem) -> Unit,
) {
    for (section in groupSessionsByFolder(rows, folderState)) {
        when (section) {
            is SessionSection.Folder -> {
                val folder = section.folder
                item("folder-${folder.id}") {
                    FolderHeader(
                        name = folder.name,
                        // Counted from the rows, not the section: a collapsed
                        // section draws no rows but still shows its total.
                        count = rows.count { folderState.folderOf(it.id)?.id == folder.id },
                        collapsed = section.collapsed,
                        onClick = { onToggleFolder(folder.id) },
                    )
                }
                items(section.sessions, key = { it.id }) { item ->
                    SessionRowWithMenu(
                        item = item,
                        active = item.id == activeSessionId,
                        nowMillis = nowMillis,
                        onClick = { onOpenSession(item.id) },
                        onMenu = { onMenuSession(item) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            is SessionSection.Unfiled -> {
                item("group-unfiled") { GroupHeader("Sessions") }
                items(section.sessions, key = { it.id }) { item ->
                    SessionRowWithMenu(
                        item = item,
                        active = item.id == activeSessionId,
                        nowMillis = nowMillis,
                        onClick = { onOpenSession(item.id) },
                        onMenu = { onMenuSession(item) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

/** A folder header: disclosure chevron, name and row count; the row toggles. */
@Composable
private fun FolderHeader(
    name: String,
    count: Int,
    collapsed: Boolean,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    LhPressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = LhSpacing.x3,
                    end = LhSpacing.x3,
                    top = LhSpacing.x3,
                    bottom = LhSpacing.x1,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            ChevronGlyph(
                expanded = !collapsed,
                tint = palette.mutedForeground.copy(alpha = 0.8f),
                dimension = 10.dp,
            )
            LhText(
                text = name,
                modifier = Modifier.weight(1f),
                style = uiStyle(
                    LhType.xs,
                    palette.mutedForeground.copy(alpha = 0.8f),
                    letterSpacing = LhTracking.wider,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LhText(
                text = count.toString(),
                style = uiStyle(LhType.xs, palette.mutedForeground.copy(alpha = 0.5f)),
            )
        }
    }
}

/** A recency group header over the rows it introduces. */
@Composable
private fun GroupHeader(label: String) {
    val palette = lhPalette()
    LhText(
        text = label,
        modifier = Modifier.padding(
            start = LhSpacing.x4,
            end = LhSpacing.x4,
            top = LhSpacing.x4,
            bottom = LhSpacing.x1,
        ),
        style = uiStyle(
            LhType.xs,
            palette.mutedForeground.copy(alpha = 0.8f),
            letterSpacing = LhTracking.widest,
        ),
    )
}

/** The search pill. Icon, field, and clear share one row with even padding. */
// String-based BasicTextField: the query is hoisted in SessionListState, so
// the field owns no duplicate TextFieldState (same call as the composer).
@Suppress("DEPRECATION")
@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    focusSignal: Int,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    val focusRequester = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    // Only a signal increment while this screen is composed may focus the
    // field. Initialising handled to the current signal stops a fresh entry
    // to Home (back from chat or settings) from refocusing search.
    var handledSignal by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(focusSignal)
    }
    androidx.compose.runtime.LaunchedEffect(focusSignal) {
        if (focusSignal > handledSignal) {
            handledSignal = focusSignal
            runCatching { focusRequester.requestFocus() }
        }
    }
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
            modifier = Modifier.weight(1f).focusRequester(focusRequester),
            textStyle = uiStyle(LhType.lg, palette.foreground),
            cursorBrush = SolidColor(palette.foreground),
            singleLine = true,
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        LhText(
                            text = "Search sessions",
                            style = uiStyle(LhType.lg, palette.mutedForeground.copy(alpha = 0.6f)),
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotBlank()) {
            LhPressable(
                onClick = { onValueChange("") },
                modifier = Modifier.clip(RoundedCornerShape(percent = 50)),
                shape = RoundedCornerShape(percent = 50),
                pressedColor = palette.accent,
            ) {
                Box(
                    Modifier.height(48.dp).padding(horizontal = LhSpacing.x2),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.rotate(45f)) {
                        PlusGlyph(tint = palette.mutedForeground, dimension = 16.dp)
                    }
                }
            }
        }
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
    val bandShape = RoundedCornerShape(percent = 50)
    val segmentShape = RoundedCornerShape(percent = 50)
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
                    modifier = Modifier.fillMaxWidth().height(44.dp),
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


@Composable
private fun SessionRowWithMenu(
    item: SessionListItem,
    active: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SessionRow(
            item = item,
            active = active,
            nowMillis = nowMillis,
            onClick = onClick,
            modifier = Modifier.weight(1f),
        )
        LhPressable(
            onClick = onMenu,
            modifier = Modifier.clip(RoundedCornerShape(percent = 50)),
            shape = RoundedCornerShape(percent = 50),
            pressedColor = palette.accent,
        ) {
            Box(
                Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                LhText(
                    text = "\u2022\u2022\u2022",
                    style = uiStyle(LhType.sm, palette.mutedForeground),
                )
            }
        }
    }
}
