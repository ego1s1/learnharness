package com.learnharness.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.ConcludedPracticeProblem
import dev.learnharness.android.session.PendingPracticeProblem
import dev.learnharness.android.session.PracticeTail

/**
 * The practice dock, ported from `components/practice-dock.tsx` (and the pause
 * morph in `components/composer.tsx`) as a phone-sized slice.
 *
 * One surface, two states, read off [PracticeTail]:
 *
 * - A problem is pending: the statement (the agent's half) and the learner's
 *   half - "YOUR THINKING", one field, one Submit thinking button. There is no
 *   lane choice; whether a submission claims an answer is read from the text.
 * - The problem concluded: the reveal in the conclude card's register
 *   (outcome + verdict + the committed model solution) and the wide Next
 *   problem button - the desktop's empty-composer morph.
 *
 * It is built from the app's own primitives and desktop tokens only
 * ([LhText], [LhProse], [LhDivider], [LhPressable], [ForwardGlyph],
 * [lhPalette]) - no Material component is involved. Every touch target is at
 * least 48dp.
 *
 * The commitment never renders while a problem is active: [PendingPracticeProblem]
 * carries no `modelSolution`, and the reveal joins it only from the concluded
 * state. [streaming] disables every action - one turn at a time.
 */
@Composable
fun PracticeDock(
    tail: PracticeTail,
    streaming: Boolean,
    onSubmitThinking: (String) -> Unit,
    onNextProblem: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = tail.pending
    val concluded = tail.concluded
    if (pending == null && concluded == null && !tail.posed) return
    val palette = lhPalette()
    val shell = RoundedCornerShape(LhRadius.xl)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shell)
            .background(palette.card)
            .border(1.dp, palette.border, shell),
    ) {
        if (pending != null) {
            ActiveProblem(
                problem = pending,
                streaming = streaming,
                onSubmitThinking = onSubmitThinking,
            )
        } else {
            if (concluded != null) ConcludedReveal(concluded)
            if (tail.nextProblemReady) {
                NextProblemRow(streaming = streaming, onNextProblem = onNextProblem)
            }
        }
    }
}

/** The agent's half plus the learner's half of an active problem. */
@Composable
private fun ActiveProblem(
    problem: PendingPracticeProblem,
    streaming: Boolean,
    onSubmitThinking: (String) -> Unit,
) {
    val palette = lhPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = LhSpacing.x4, end = LhSpacing.x4, top = LhSpacing.x3, bottom = LhSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        // The agent's half: the 'Problem' eyebrow + the statement, never the
        // commitment. A settled record may keep the statement only in the
        // pose arguments, so a blank projection shows the eyebrow alone.
        Eyebrow("Problem")
        if (problem.statement.isNotBlank()) {
            LhProse(problem.statement)
        }
        ThinkingField(
            problemId = problem.problemId,
            streaming = streaming,
            onSubmit = onSubmitThinking,
        )
    }
}

/**
 * The learner's thinking field: label, growing input, and one submit row
 * (hint left, button right) in the desktop dock's register. Enter submits,
 * Shift+Enter is a newline; the IME Send action shares the submit lane.
 */
// The String overload is deprecated in favor of TextFieldState; this slice's
// contract is a dock-local plain-string draft, the same shape Composer.kt and
// QuestionDock.kt keep until the integration owns a state holder.
@Suppress("DEPRECATION")
@Composable
private fun ThinkingField(
    problemId: String,
    streaming: Boolean,
    onSubmit: (String) -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.md)
    val enabled = !streaming
    var text by remember(problemId) { mutableStateOf("") }
    val submit: () -> Unit = {
        val message = text.trim()
        if (enabled && message.isNotEmpty()) {
            onSubmit(message)
            text = ""
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .padding(start = LhSpacing.x3, end = LhSpacing.x1, top = LhSpacing.x2, bottom = LhSpacing.x1),
    ) {
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = enabled,
            textStyle = uiStyle(LhType.base, palette.foreground),
            cursorBrush = SolidColor(palette.foreground),
            maxLines = 6,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            decorationBox = { innerTextField ->
                Column {
                    Eyebrow("Your thinking")
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = LhSpacing.x1, end = LhSpacing.x2),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        if (text.isEmpty()) {
                            LhText(
                                text = "Work here, think out loud.",
                                style = uiStyle(LhType.base, palette.mutedForeground),
                            )
                        }
                        innerTextField()
                    }
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            LhText(
                text = if (streaming) "Waiting for the turn to finish…" else "↵ submits · ⇧↵ newline",
                modifier = Modifier.weight(1f).padding(start = LhSpacing.x2),
                style = uiStyle(LhType.xs, palette.mutedForeground),
            )
            DockButton(
                label = "Submit thinking",
                enabled = enabled && text.isNotBlank(),
                onClick = submit,
                background = palette.foreground,
                foreground = palette.background,
            )
        }
    }
}

/** The conclusion's record, in the conclude card's register: eyebrow + outcome
 *  chip, the verdict low-key, then the committed solution as the hero. A
 *  dismissal is one muted line, exactly like the desktop. */
@Composable
private fun ConcludedReveal(problem: ConcludedPracticeProblem) {
    val palette = lhPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x3),
        verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        if (problem.outcome == "dismissed") {
            LhText(
                text = "Problem dismissed.",
                style = uiStyle(LhType.sm, palette.mutedForeground),
            )
            return@Column
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            Eyebrow("Concluded")
            problem.outcome?.takeIf { it.isNotBlank() }?.let { OutcomeBadge(it) }
        }
        problem.verdict?.takeIf { it.isNotBlank() }?.let { verdict ->
            LhProse(verdict, color = palette.foreground.copy(alpha = 0.5f))
        }
        problem.modelSolution?.takeIf { it.isNotBlank() }?.let { solution ->
            LhDivider()
            Eyebrow("Model solution")
            LhProse(solution)
        }
    }
}

/** The pause affordance: the desktop's wide green Next problem morph, 48dp,
 *  disabled while a turn streams. */
@Composable
private fun NextProblemRow(streaming: Boolean, onNextProblem: () -> Unit) {
    val palette = lhPalette()
    Box(Modifier.fillMaxWidth().padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x3)) {
        DockButton(
            label = "Next problem",
            enabled = !streaming,
            onClick = onNextProblem,
            background = palette.success,
            foreground = palette.background,
            modifier = Modifier.fillMaxWidth(),
            trailing = { ForwardGlyph(tint = palette.background, dimension = 14.dp) },
        )
    }
}

/** One 48dp text button: the desktop Button geometry on the phone's touch floor. */
@Composable
private fun DockButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(LhRadius.md)
    LhPressable(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { role = Role.Button },
        shape = shape,
        restColor = if (enabled) background else background.copy(alpha = 0.4f),
        pressedColor = background.copy(alpha = 0.8f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .alpha(if (enabled) 1f else 0.4f)
                .padding(horizontal = LhSpacing.x4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            LhText(
                text = label.uppercase(),
                style = uiStyle(
                    LhType.xs,
                    foreground,
                    FontWeight.Medium,
                    letterSpacing = LhTracking.wide,
                ),
            )
            if (trailing != null) {
                Box(Modifier.padding(start = LhSpacing.x2)) { trailing() }
            }
        }
    }
}

/** The desktop card eyebrow: xs, medium, uppercase, wide tracking, muted. */
@Composable
private fun Eyebrow(text: String) {
    LhText(
        text = text.uppercase(),
        style = uiStyle(
            LhType.xs,
            lhPalette().mutedForeground,
            FontWeight.Medium,
            letterSpacing = LhTracking.wide,
        ),
    )
}

/** The outcome chip in the quiz cards' register (`StatusBadge`): solved reads
 *  green, solved-with-hints amber, surrendered red, the rest muted. */
@Composable
private fun OutcomeBadge(outcome: String) {
    val palette = lhPalette()
    val color = when (outcome) {
        "solved" -> palette.success
        "solvedWithHints" -> palette.warning
        "surrendered" -> palette.error
        else -> palette.mutedForeground
    }
    val label = when (outcome) {
        "solved" -> "Solved"
        "solvedWithHints" -> "Solved with hints"
        "movedOn" -> "Moved on"
        "surrendered" -> "Surrendered"
        "dismissed" -> "Dismissed"
        else -> outcome
    }
    val pill = RoundedCornerShape(percent = 50)
    Box(
        modifier = Modifier
            .clip(pill)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.4f), pill)
            .padding(horizontal = LhSpacing.x2, vertical = 2.dp),
    ) {
        LhText(
            text = label,
            style = uiStyle(LhType.xs, color, FontWeight.Medium),
        )
    }
}
