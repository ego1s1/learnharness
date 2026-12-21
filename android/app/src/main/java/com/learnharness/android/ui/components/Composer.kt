package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.ComposerAction
import com.learnharness.android.ui.model.ComposerAttachment
import com.learnharness.android.ui.model.ComposerState

/**
 * The chat composer, ported from `components/composer.tsx`:
 * `rounded-2xl border bg-card` shell, an 8dp content row with the field and
 * the 48dp icon buttons (concentric 8dp radius: 16 - 8).
 *
 * Phone behavior: the trailing button keeps the desktop's precedence - a
 * running turn with an empty draft is Stop, typed text turns it back into
 * Send (steer) - and the IME action is Send. There is no dictation,
 * model picker, or "next problem" morph in this slice.
 */
@Composable
fun ChatComposer(
    state: ComposerState,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onDictate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.xl)
    // Concentric insets: shell 16 = row inset 8 + button radius 8.
    val buttonShape = RoundedCornerShape(LhRadius.md)
    // The desktop `enterAction` fold: the button and the IME action share one lane.
    val act: () -> Unit = {
        when (state.action) {
            ComposerAction.STOP -> onStop()
            ComposerAction.SEND -> onSend()
            ComposerAction.NONE -> Unit
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border, shape),
    ) {
        if (state.attachments.isNotEmpty()) {
            AttachmentStrip(state.attachments, onRemoveAttachment)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(LhSpacing.x2),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x1),
        ) {
            ComposerInput(state, onValueChange, act, Modifier.weight(1f))
            if (onDictate != null) {
                LhIconButton(
                    description = "Dictate",
                    onClick = onDictate,
                    enabled = !state.starting,
                    shape = buttonShape,
                    pressedBackground = palette.accent,
                ) {
                    MicGlyph(tint = palette.mutedForeground)
                }
            }
            LhIconButton(
                description = "Attach files",
                onClick = onAttach,
                enabled = !state.starting,
                shape = buttonShape,
                pressedBackground = palette.accent,
            ) {
                PaperclipGlyph(tint = palette.mutedForeground)
            }
            val action = state.action
            val stop = action == ComposerAction.STOP
            val sendEnabled = !state.starting && (stop || action == ComposerAction.SEND)
            // A disabled send drops to the border fill instead of a 40% white
            // disc, so a waiting turn cannot be mistaken for a live action.
            LhIconButton(
                description = if (stop) "Stop" else "Send",
                onClick = act,
                enabled = sendEnabled,
                shape = buttonShape,
                background = when {
                    stop -> palette.card
                    sendEnabled -> palette.foreground
                    else -> palette.border
                },
                pressedBackground = if (stop) palette.accent else palette.foreground,
            ) {
                if (stop) {
                    StopGlyph(tint = palette.foreground)
                } else {
                    SendGlyph(tint = if (sendEnabled) palette.background else palette.mutedForeground)
                }
            }
        }
    }
}

/** The field: 48dp minimum, growing to six lines. */
// The String overload is deprecated in favor of TextFieldState. This slice's
// contract is a hoisted plain-string draft (one source of truth in
// ComposerState); owning a TextFieldState inside the field would duplicate it.
// The integration migrates when it owns the state holder.
@Suppress("DEPRECATION")
@Composable
private fun ComposerInput(
    state: ComposerState,
    onValueChange: (String) -> Unit,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    BasicTextField(
        value = state.value,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = LhDimens.composerInputMin),
        enabled = !state.starting,
        textStyle = uiStyle(LhType.lg, palette.foreground),
        cursorBrush = SolidColor(palette.foreground),
        maxLines = 6,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onAction() }),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // 12dp vertical centers one line in the 48dp field and still
                    // grows cleanly to six lines.
                    .padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x3),
                contentAlignment = Alignment.TopStart,
            ) {
                if (state.value.isEmpty()) {
                    LhText(
                        text = state.placeholder,
                        style = uiStyle(LhType.lg, palette.mutedForeground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                innerTextField()
            }
        },
    )
}

/** Pending attachment chips: the desktop image/path strip above the field. */
@Composable
private fun AttachmentStrip(
    attachments: List<ComposerAttachment>,
    onRemove: (String) -> Unit,
) {
    val palette = lhPalette()
    val chipShape = RoundedCornerShape(LhRadius.md)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = LhSpacing.x2, top = LhSpacing.x2, end = LhSpacing.x2),
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        attachments.forEach { attachment ->
            Row(
                modifier = Modifier
                    .clip(chipShape)
                    .background(palette.background)
                    .border(1.dp, palette.border, chipShape)
                    .padding(start = LhSpacing.x2, end = 2.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x1),
            ) {
                LhText(
                    text = attachment.label,
                    style = uiStyle(LhType.xs, palette.mutedForeground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LhIconButton(
                    description = "Remove ${attachment.label}",
                    onClick = { onRemove(attachment.id) },
                    size = 24.dp,
                    shape = CircleShape,
                    pressedBackground = palette.accent,
                ) {
                    CloseGlyph(tint = palette.mutedForeground)
                }
            }
        }
    }
}
