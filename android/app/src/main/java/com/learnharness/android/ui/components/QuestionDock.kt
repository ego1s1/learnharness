package com.learnharness.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.PendingQuestion
import dev.learnharness.android.session.QuestionOption
import dev.learnharness.android.session.formatAnswer

/**
 * The pending-question dock, ported from `components/question-dock.tsx` as a
 * phone-sized slice: the question card (label, question, context, quick
 * options) and the learner's answer field with the send affordance.
 *
 * It is built from the app's own primitives and desktop tokens only
 * ([LhPressable], [LhText], [LhProse], [LhIconButton], [lhPalette]) - no
 * Material component is involved. Every touch target is at least 48dp.
 *
 * The draft is local to the dock: tapping an option picks it (multi-select
 * questions toggle; typing free text clears the picks so what is shown is
 * exactly what is sent). While [streaming] every input and the send button are
 * disabled - one turn at a time. The caller owns submission through
 * [onAnswer], which receives the formatted learner message.
 */
@Composable
fun QuestionDock(
    question: PendingQuestion,
    streaming: Boolean,
    onAnswer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shell = RoundedCornerShape(LhRadius.xl)
    var picked by remember(question.toolCallId) { mutableStateOf(emptySet<Int>()) }
    var text by remember(question.toolCallId) { mutableStateOf("") }
    val chosen = question.options.filterIndexed { index, _ -> index in picked }
    val answer = formatAnswer(chosen, text)
    val canSend = !streaming && answer != null
    val submit: () -> Unit = {
        val message = answer
        if (!streaming && message != null) {
            onAnswer(message)
            picked = emptySet()
            text = ""
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shell)
            .background(palette.card)
            .border(1.dp, palette.border, shell)
            .padding(LhSpacing.x3),
        verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        LhText(
            text = when {
                question.multiSelect -> "${question.label.uppercase()} · SELECT ALL THAT APPLY"
                else -> question.label.uppercase()
            },
            style = uiStyle(
                LhType.xs,
                palette.mutedForeground,
                FontWeight.Medium,
                letterSpacing = LhTracking.wide,
            ),
        )
        LhProse(question.question)
        question.details?.let { details ->
            LhText(
                text = details,
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
        }
        if (question.options.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                question.options.forEachIndexed { index, option ->
                    QuestionOptionChoice(
                        option = option,
                        multiple = question.multiSelect,
                        checked = index in picked,
                        enabled = !streaming,
                        onClick = {
                            picked = when {
                                question.multiSelect && index in picked -> picked - index
                                question.multiSelect -> picked + index
                                else -> setOf(index)
                            }
                        },
                    )
                }
            }
        }
        AnswerInput(
            value = text,
            enabled = !streaming,
            onValueChange = { value ->
                text = value
                // One answer channel: typing wins over a stale option pick.
                if (value.isNotBlank() && picked.isNotEmpty()) picked = emptySet()
            },
            onSubmit = submit,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            LhText(
                text = when {
                    streaming -> "Waiting for the turn to finish…"
                    question.options.isNotEmpty() -> "Pick an option or type your own."
                    else -> "Type your answer."
                },
                modifier = Modifier.weight(1f),
                style = uiStyle(LhType.xs, palette.mutedForeground),
            )
            LhIconButton(
                description = "Send answer",
                onClick = submit,
                enabled = canSend,
                background = palette.foreground,
                pressedBackground = palette.foreground,
                size = LhDimens.composerButton,
            ) {
                SendGlyph(tint = palette.background)
            }
        }
    }
}

/** One quick-answer row: 48dp tall, radio for single-select, checkbox for
 *  multi-select, the desktop's circle/square mark drawn by hand. */
@Composable
private fun QuestionOptionChoice(
    option: QuestionOption,
    multiple: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    LhPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics {
                role = if (multiple) Role.Checkbox else Role.RadioButton
                selected = checked
            },
        enabled = enabled,
        shape = shape,
        restColor = if (checked) palette.accent else Color.Transparent,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, if (checked) palette.foreground else palette.border, shape)
                .padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x3),
        ) {
            SelectionMark(multiple = multiple, checked = checked, enabled = enabled)
            Column(Modifier.weight(1f)) {
                LhText(
                    text = option.label,
                    style = uiStyle(
                        LhType.base,
                        if (enabled || checked) palette.foreground else palette.mutedForeground,
                    ),
                )
                option.description?.let { description ->
                    LhText(
                        text = description,
                        style = uiStyle(LhType.xs, palette.mutedForeground),
                    )
                }
            }
        }
    }
}

/** The desktop option mark: a ring (radio) or rounded square (checkbox), with
 *  the picked dot / check inside. */
@Composable
private fun SelectionMark(multiple: Boolean, checked: Boolean, enabled: Boolean) {
    val palette = lhPalette()
    val tint = if (checked) palette.foreground else palette.mutedForeground
    Canvas(Modifier.size(16.dp).alpha(if (enabled) 1f else 0.4f)) {
        val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
        if (multiple) {
            drawRoundRect(
                color = tint,
                cornerRadius = CornerRadius(size.minDimension * 0.18f),
                style = stroke,
            )
            if (checked) {
                drawLine(
                    tint,
                    Offset(size.width * 0.24f, size.height * 0.52f),
                    Offset(size.width * 0.43f, size.height * 0.72f),
                    stroke.width,
                    StrokeCap.Round,
                )
                drawLine(
                    tint,
                    Offset(size.width * 0.43f, size.height * 0.72f),
                    Offset(size.width * 0.77f, size.height * 0.3f),
                    stroke.width,
                    StrokeCap.Round,
                )
            }
        } else {
            drawCircle(color = tint, radius = size.minDimension / 2f - stroke.width, style = stroke)
            if (checked) drawCircle(color = tint, radius = size.minDimension * 0.26f)
        }
    }
}

/** The free-text answer field: a bordered 48dp-minimum input, the app's prose
 *  type, the IME's Send action wired to the same submit seam as the button. */
// The String overload is deprecated in favor of TextFieldState; this slice's
// contract is a dock-local plain-string draft, the same shape Composer.kt
// keeps until the integration owns a state holder.
@Suppress("DEPRECATION")
@Composable
private fun AnswerInput(
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
        textStyle = uiStyle(LhType.base, palette.foreground),
        cursorBrush = SolidColor(palette.foreground),
        maxLines = 4,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSubmit() }),
        decorationBox = { innerTextField ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(shape)
                    .border(1.dp, palette.border, shape)
                    .padding(horizontal = LhSpacing.x3, vertical = LhSpacing.x2),
            ) {
                LhText(
                    text = "YOUR ANSWER",
                    style = uiStyle(
                        LhType.xs,
                        palette.mutedForeground,
                        FontWeight.Medium,
                        letterSpacing = LhTracking.wide,
                    ),
                )
                Box(
                    modifier = Modifier.fillMaxWidth().padding(top = LhSpacing.x1),
                    contentAlignment = Alignment.TopStart,
                ) {
                    if (value.isEmpty()) {
                        LhText(
                            text = "Type your answer…",
                            style = uiStyle(LhType.base, palette.mutedForeground),
                        )
                    }
                    innerTextField()
                }
            }
        },
    )
}
