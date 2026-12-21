package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.monoStyle
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.SessionListItem
import dev.learnharness.android.session.DeleteConfirmation
import dev.learnharness.android.session.TitleCheck
import dev.learnharness.android.session.cancelDelete
import dev.learnharness.android.session.checkSessionTitle
import dev.learnharness.android.session.requestDelete
import dev.learnharness.android.session.settleDelete

/**
 * The session row's action card: the phone's version of the desktop
 * right-click menu plus its rename field and delete dialog
 * (`components/sidebar.tsx`, `components/delete-session-dialog.tsx`).
 *
 * Built only from the app's own primitives ([LhPressable], [LhText],
 * [lhPalette]) and desktop tokens - no Material component. It is an anchored
 * [Popup]: the provider below places the card under its anchor (the row that
 * composes it), aligned to the row's start, flipping above when the window
 * has no room below and clamping to an 8dp margin.
 *
 * The card owns its small flow state:
 *
 * - actions: Rename and Delete…, each a 48dp row;
 * - rename: a 48dp inline field with the desktop's trim rules
 *   ([checkSessionTitle]), then Cancel and Save (Save only when the draft is
 *   valid);
 * - delete: the destructive confirm ([DeleteConfirmation]), heading in the
 *   palette's error ink, the session name in mono, then Cancel and Delete;
 *   pressing Delete reports through [onDelete] and settles to done.
 *
 * [onRename] and [onDelete] are the integration seam: the caller runs the
 * store (see `SessionActions.kt`) and dismisses the menu. [errorMessage] is
 * the caller's failure line, shown under the step; [busy] disables the
 * buttons while a write is in flight.
 */
@Composable
fun SessionActionMenu(
    session: SessionListItem,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    errorMessage: String? = null,
) {
    val palette = lhPalette()
    val density = LocalDensity.current
    val shell = RoundedCornerShape(LhRadius.xl)

    var renaming by remember(session.id) { mutableStateOf(false) }
    var draft by remember(session.id) { mutableStateOf(session.title) }
    var deletion by remember(session.id) { mutableStateOf<DeleteConfirmation>(DeleteConfirmation.Idle) }

    val positionProvider = remember(density) {
        AnchorBelowPositionProvider(
            gapPx = with(density) { LhSpacing.x1.roundToPx() },
            marginPx = with(density) { LhSpacing.x2.roundToPx() },
        )
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = modifier
                .widthIn(min = 208.dp, max = 280.dp)
                .shadow(elevation = 12.dp, shape = shell)
                .clip(shell)
                .background(palette.card)
                .border(1.dp, palette.border, shell)
                .padding(LhSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(LhSpacing.x1),
        ) {
            when {
                renaming -> RenameStep(
                    draft = draft,
                    busy = busy,
                    onDraft = { draft = it },
                    onSave = {
                        val check = checkSessionTitle(draft)
                        if (check is TitleCheck.Ok && !busy) {
                            renaming = false
                            onRename(check.title)
                        }
                    },
                    onCancel = {
                        renaming = false
                        draft = session.title
                    },
                )

                deletion is DeleteConfirmation.Confirming -> DeleteStep(
                    title = (deletion as DeleteConfirmation.Confirming).session.title,
                    busy = busy,
                    onConfirm = {
                        deletion = deletion.settleDelete()
                        onDelete()
                    },
                    onCancel = { deletion = deletion.cancelDelete() },
                )

                deletion is DeleteConfirmation.Done -> DoneStep(
                    busy = busy,
                    failed = errorMessage != null,
                    onClose = onDismiss,
                )

                else -> Column(verticalArrangement = Arrangement.spacedBy(LhSpacing.x1)) {
                    MenuAction(
                        label = "Rename",
                        onClick = {
                            draft = session.title
                            renaming = true
                        },
                    )
                    MenuAction(
                        label = "Delete…",
                        danger = true,
                        onClick = { deletion = requestDelete(session) },
                    )
                }
            }

            if (errorMessage != null) {
                LhText(
                    text = errorMessage,
                    modifier = Modifier.padding(horizontal = LhSpacing.x2, vertical = LhSpacing.x1),
                    style = uiStyle(LhType.xs, palette.error),
                )
            }
        }
    }
}

/** Places the card under the anchor, start-aligned, clamped to the window. */
private class AnchorBelowPositionProvider(
    private val gapPx: Int,
    private val marginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = (if (layoutDirection == LayoutDirection.Rtl) {
            anchorBounds.right - popupContentSize.width
        } else {
            anchorBounds.left
        }).coerceIn(marginPx, maxX)

        val below = anchorBounds.bottom + gapPx
        val above = anchorBounds.top - popupContentSize.height - gapPx
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = (if (below <= maxY || above < marginPx) below else above).coerceIn(marginPx, maxY)
        return IntOffset(x, y)
    }
}

/** One 48dp action row, after the desktop menu's `px-2.5 py-1.5` entries. */
@Composable
private fun MenuAction(
    label: String,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    LhPressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = LhSpacing.x3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LhText(
                text = label,
                style = uiStyle(LhType.base, if (danger) palette.error else palette.foreground),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The inline rename: label, 48dp field, then Cancel and Save. */
@Composable
private fun RenameStep(
    draft: String,
    busy: Boolean,
    onDraft: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val palette = lhPalette()
    val check = checkSessionTitle(draft)
    val error = (check as? TitleCheck.Rejected)?.message
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    Column(verticalArrangement = Arrangement.spacedBy(LhSpacing.x2)) {
        LhText(
            text = "Rename session",
            modifier = Modifier.padding(horizontal = LhSpacing.x1),
            style = uiStyle(
                LhType.xs,
                palette.mutedForeground,
                letterSpacing = LhTracking.wider,
            ),
        )
        RenameField(
            value = draft,
            invalid = error != null,
            focusRequester = focusRequester,
            onValueChange = onDraft,
            onSubmit = onSave,
        )
        if (error != null) {
            LhText(
                text = error,
                modifier = Modifier.padding(horizontal = LhSpacing.x1),
                style = uiStyle(LhType.xs, palette.error),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            MenuButton(label = "Cancel", onClick = onCancel, enabled = !busy)
            MenuButton(
                label = "Save",
                onClick = onSave,
                primary = true,
                enabled = !busy && check is TitleCheck.Ok,
            )
        }
    }
}

/**
 * The rename input: a bordered 48dp box, the app's UI type, Done submits.
 * String-based BasicTextField, the same dialog-local shape as
 * `FolderCreateDialog`'s name field.
 */
@Suppress("DEPRECATION")
@Composable
private fun RenameField(
    value: String,
    invalid: Boolean,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .focusRequester(focusRequester)
            .semantics { contentDescription = "Rename session" },
        singleLine = true,
        textStyle = uiStyle(LhType.base, palette.foreground),
        cursorBrush = SolidColor(palette.foreground),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(shape)
                    .border(1.dp, if (invalid) palette.error else palette.border, shape)
                    .padding(horizontal = LhSpacing.x3),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    LhText(
                        text = "Session name",
                        style = uiStyle(LhType.base, palette.mutedForeground),
                    )
                }
                innerTextField()
            }
        },
    )
}

/** The destructive confirm, after the desktop delete dialog. */
@Composable
private fun DeleteStep(
    title: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val palette = lhPalette()
    Column(verticalArrangement = Arrangement.spacedBy(LhSpacing.x2)) {
        LhText(
            text = "Delete session?",
            modifier = Modifier.padding(horizontal = LhSpacing.x1),
            style = uiStyle(LhType.base, palette.error, FontWeight.SemiBold),
        )
        LhText(
            text = title,
            modifier = Modifier.padding(horizontal = LhSpacing.x1),
            style = monoStyle(palette.foreground, LhType.sm),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        LhText(
            text = DELETE_BODY,
            modifier = Modifier.padding(horizontal = LhSpacing.x1),
            style = uiStyle(LhType.xs, palette.mutedForeground),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            MenuButton(label = "Cancel", onClick = onCancel, enabled = !busy)
            MenuButton(
                label = if (busy) "Deleting…" else "Delete",
                onClick = onConfirm,
                destructive = true,
                enabled = !busy,
            )
        }
    }
}

/** The settled confirm: one quiet line and a way out while the caller finishes. */
@Composable
private fun DoneStep(
    busy: Boolean,
    failed: Boolean,
    onClose: () -> Unit,
) {
    val palette = lhPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = LhSpacing.x2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        LhText(
            text = when {
                busy -> "Deleting…"
                failed -> "Delete failed."
                else -> "Session deleted."
            },
            modifier = Modifier.weight(1f),
            style = uiStyle(LhType.xs, if (failed) palette.error else palette.mutedForeground),
        )
        if (!busy) MenuButton(label = "Close", onClick = onClose)
    }
}

/** One card action: a 48dp pill, filled for the primary, outlined otherwise. */
@Composable
private fun MenuButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    val restColor = when {
        destructive -> palette.error.copy(alpha = 0.10f)
        primary -> palette.foreground
        else -> Color.Transparent
    }
    val pressedColor = when {
        destructive -> palette.error.copy(alpha = 0.20f)
        primary -> palette.foreground.copy(alpha = 0.85f)
        else -> palette.accent
    }
    val ink = when {
        destructive -> palette.error
        primary -> palette.background
        else -> palette.foreground
    }
    val outline = when {
        destructive -> palette.error.copy(alpha = 0.5f)
        primary -> null
        else -> palette.border
    }
    LhPressable(
        onClick = onClick,
        modifier = Modifier.alpha(if (enabled) 1f else 0.4f),
        enabled = enabled,
        shape = shape,
        restColor = restColor,
        pressedColor = pressedColor,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .then(if (outline != null) Modifier.border(1.dp, outline, shape) else Modifier)
                .padding(horizontal = LhSpacing.x4),
            contentAlignment = Alignment.Center,
        ) {
            LhText(
                text = label,
                style = uiStyle(LhType.base, ink, FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

/** The desktop dialog's body, minus the graph-traces option Android has no graph for. */
private const val DELETE_BODY: String =
    "This permanently removes the session — its messages, background jobs, and extraction records. This cannot be undone."
