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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle

/**
 * The new-folder dialog for the session list, built from the app's own
 * primitives and desktop tokens ([LhText], [LhPressable], [lhPalette]) - no
 * Material component is involved. The window itself is the plain Compose
 * [Dialog], so a back press or a tap on the scrim dismisses it.
 *
 * The draft name lives in the dialog. [existingNames] is the names already
 * taken (the session list's folders): a name that matches one, ignoring case
 * and surrounding space, shows its error while typing. Create runs
 * [onCreate] with the trimmed name; a false answer (the holder refused it,
 * say a folder appeared meanwhile) keeps the dialog open with the error.
 * Create and Cancel are both 48dp touch targets, and the name field is 48dp.
 */
@Composable
fun FolderCreateDialog(
    onCreate: (String) -> Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    existingNames: Collection<String> = emptyList(),
    title: String = "New folder",
    placeholder: String = "Folder name",
) {
    val palette = lhPalette()
    val shell = RoundedCornerShape(LhRadius.xl)
    var name by remember { mutableStateOf("") }
    var refusal by remember { mutableStateOf<String?>(null) }

    val trimmed = name.trim()
    val duplicate = trimmed.isNotEmpty() && existingNames.any { it.equals(trimmed, ignoreCase = true) }
    val error = refusal ?: if (duplicate) "A folder with that name already exists." else null

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    val submit: () -> Unit = {
        when {
            trimmed.isEmpty() -> refusal = "Enter a folder name."
            duplicate -> refusal = "A folder with that name already exists."
            onCreate(trimmed) -> onDismiss()
            else -> refusal = "A folder with that name already exists."
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(shell)
                .background(palette.card)
                .border(1.dp, palette.border, shell)
                .padding(LhSpacing.x4),
            verticalArrangement = Arrangement.spacedBy(LhSpacing.x3),
        ) {
            LhText(
                text = title,
                style = headingStyle(LhType.lg, palette.foreground)
                    .copy(letterSpacing = LhTracking.tight),
            )
            Column(verticalArrangement = Arrangement.spacedBy(LhSpacing.x1)) {
                FolderNameField(
                    value = name,
                    invalid = error != null,
                    placeholder = placeholder,
                    focusRequester = focusRequester,
                    onValueChange = {
                        name = it
                        refusal = null
                    },
                    onSubmit = submit,
                )
                if (error != null) {
                    LhText(text = error, style = uiStyle(LhType.xs, palette.error))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                DialogAction(label = "Cancel", primary = false, onClick = onDismiss)
                DialogAction(label = "Create", primary = true, onClick = submit)
            }
        }
    }
}

/** The name input: a bordered 48dp box, the app's UI type, Done submits. */
// String-based BasicTextField: the draft is dialog-local plain state, the same
// shape Composer.kt and QuestionDock.kt keep until the caller owns a holder.
@Suppress("DEPRECATION")
@Composable
private fun FolderNameField(
    value: String,
    invalid: Boolean,
    placeholder: String,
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
            .focusRequester(focusRequester),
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
                        text = placeholder,
                        style = uiStyle(LhType.base, palette.mutedForeground),
                    )
                }
                innerTextField()
            }
        },
    )
}

/** One dialog action: a 48dp pill, filled for the primary, outlined otherwise. */
@Composable
private fun DialogAction(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
    LhPressable(
        onClick = onClick,
        shape = shape,
        restColor = if (primary) palette.foreground else Color.Transparent,
        pressedColor = if (primary) palette.foreground.copy(alpha = 0.85f) else palette.accent,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .then(if (primary) Modifier else Modifier.border(1.dp, palette.border, shape))
                .padding(horizontal = LhSpacing.x4),
            contentAlignment = Alignment.Center,
        ) {
            LhText(
                text = label,
                style = uiStyle(
                    LhType.base,
                    if (primary) palette.background else palette.foreground,
                    FontWeight.SemiBold,
                ),
                maxLines = 1,
            )
        }
    }
}
