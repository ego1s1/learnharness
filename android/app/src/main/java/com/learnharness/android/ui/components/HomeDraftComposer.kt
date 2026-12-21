package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.HomeDraftState
import learnharness.contracts.ChatKind

/**
 * The new-session draft dock on home (parity row 18), ported from the desktop
 * graph composer (`components/home.tsx:219-305`) and the sessionless draft
 * view (`components/new-session.tsx`):
 *
 * - the rounded dock card (`rounded-2xl border bg-card shadow-lg` -> the
 *   card fill and hairline, [LhRadius.xl]),
 * - the topic field, 56dp tall on the phone's touch floor,
 * - the teach | practice segmented pills (teach selected by default),
 * - the 48dp send button, disabled exactly when [HomeDraftState.canSubmit]
 *   is false.
 *
 * It is built from the app's own primitives and desktop tokens only
 * ([LhText], [LhPressable], [LhIconButton], [SendGlyph], [DumbbellGlyph],
 * [lhPalette]) - no Material component is involved. State is a plain snapshot;
 * every user move is a callback, and the caller owns what a send does.
 */
@Composable
fun HomeDraftComposer(
    state: HomeDraftState,
    onTopicChange: (String) -> Unit,
    onKindChange: (ChatKind) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shell = RoundedCornerShape(LhRadius.xl)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shell)
            .background(palette.card)
            .border(1.dp, palette.border, shell)
            .padding(LhSpacing.x3),
        verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        TopicField(
            topic = state.topic,
            kind = state.kind,
            canSubmit = state.canSubmit,
            onTopicChange = onTopicChange,
            onSubmit = onSubmit,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            KindSwitch(
                selected = state.kind,
                onSelect = onKindChange,
                modifier = Modifier.weight(1f),
            )
            LhIconButton(
                description = "Start session",
                onClick = onSubmit,
                enabled = state.canSubmit,
                shape = RoundedCornerShape(LhRadius.sendButton),
                background = palette.foreground,
                pressedBackground = palette.foreground,
            ) {
                SendGlyph(tint = palette.background)
            }
        }
    }
}

/** The field's touch floor on the phone (the desktop `min-h-10`). */
private val TopicFieldMinHeight = 56.dp

/**
 * The topic input: prose-scale text, four lines at most, Send on the IME.
 * The placeholder follows the desktop's mode copy.
 */
// The String overload is deprecated in favor of TextFieldState. This slice's
// contract is a hoisted plain-string draft (HomeDraftState owns the truth);
// the wiring migrates when it owns a state holder, like Composer.kt.
@Suppress("DEPRECATION")
@Composable
private fun TopicField(
    topic: String,
    kind: ChatKind,
    canSubmit: Boolean,
    onTopicChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val palette = lhPalette()
    BasicTextField(
        value = topic,
        onValueChange = onTopicChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TopicFieldMinHeight),
        textStyle = uiStyle(LhType.lg, palette.foreground),
        cursorBrush = SolidColor(palette.foreground),
        maxLines = 4,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { if (canSubmit) onSubmit() }),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = LhSpacing.x2),
                contentAlignment = Alignment.TopStart,
            ) {
                if (topic.isEmpty()) {
                    LhText(
                        text = if (kind == ChatKind.PRACTICE) {
                            "What do you want to practice?"
                        } else {
                            "What do you want to learn?"
                        },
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

/**
 * The teach | practice switch: the desktop's bordered pill group
 * (`rounded-md border bg-background p-0.5`) with one selected pill in the
 * accent fill. Each pill is a 48dp touch target.
 */
@Composable
private fun KindSwitch(
    selected: ChatKind,
    onSelect: (ChatKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.background)
            .border(1.dp, palette.border, shape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        KindPill(
            label = "Teach",
            isSelected = selected == ChatKind.TEACH,
            onClick = { onSelect(ChatKind.TEACH) },
        )
        KindPill(
            label = "Practice",
            isSelected = selected == ChatKind.PRACTICE,
            onClick = { onSelect(ChatKind.PRACTICE) },
            glyph = { tint -> DumbbellGlyph(tint = tint, dimension = 12.dp) },
        )
    }
}

/** One pill of [KindSwitch]: uppercase label (plus the practice mark), accent
 *  fill when selected, 48dp tall. */
@Composable
private fun RowScope.KindPill(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    glyph: (@Composable (Color) -> Unit)? = null,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.sm)
    val tint = if (isSelected) palette.foreground else palette.mutedForeground
    LhPressable(
        onClick = onClick,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            },
        shape = shape,
        restColor = if (isSelected) palette.accent else Color.Transparent,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (glyph != null) {
                glyph(tint)
                Spacer(Modifier.width(LhSpacing.x1))
            }
            LhText(
                text = label.uppercase(),
                style = uiStyle(
                    LhType.xs,
                    tint,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wider,
                ),
            )
        }
    }
}
