package com.learnharness.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.CloseGlyph
import com.learnharness.android.ui.components.LhIconButton
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.components.SearchGlyph
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.ModelCatalogState
import dev.learnharness.android.session.ModelPickerUiState
import learnharness.providers.catalog.ModelInfo
import java.util.Locale

/**
 * The model picker, the phone's version of the desktop model menu
 * (`components/settings/model-menu.tsx` opened from
 * `components/model-picker.tsx`).
 *
 * Parity, in one column:
 *
 * - a search pill over the catalog (fuzzy over id and owner, ranked by the
 *   state holder - the desktop's `SearchMenuList` machine),
 * - the grouped, scrollable list (owner headings; the selected row carries
 *   the fill and the check),
 * - the quiet states: loading, no models, no match, provider unavailable,
 *   and a failed load with retry.
 *
 * Rows are 48dp touch targets. Every color, type and spacing value comes from
 * the design tokens ([lhPalette], [LhType], [LhSpacing]); there is no Material
 * component and the screen owns no state - it renders [state] and reports
 * every intent through a callback.
 */
@Composable
fun ModelPickerScreen(
    state: ModelPickerUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        LhTopBar(onBack = onBack, title = "Model")
        Spacer(Modifier.height(LhSpacing.x3))
        ModelSearchField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LhSpacing.x4),
        )
        Spacer(Modifier.height(LhSpacing.x2))

        when (val catalog = state.catalog) {
            is ModelCatalogState.Loading -> PickerNotice(
                text = "Loading models…",
                color = palette.mutedForeground,
            )

            is ModelCatalogState.Unavailable -> PickerNotice(
                text = "No models available",
                color = palette.foreground,
                detail = catalog.message,
                actionLabel = "Retry",
                onAction = onRetry,
            )

            is ModelCatalogState.Failed -> PickerNotice(
                text = "Model catalog could not be loaded",
                color = palette.error,
                detail = catalog.message,
                actionLabel = "Retry",
                onAction = onRetry,
            )

            is ModelCatalogState.Ready -> ModelList(
                state = state,
                onSelect = onSelect,
                modifier = Modifier.weight(1f),
            )
        }

        state.saveError?.let { message ->
            Spacer(Modifier.height(LhSpacing.x2))
            LhText(
                text = message,
                modifier = Modifier.padding(horizontal = LhSpacing.x4),
                style = uiStyle(LhType.xs, palette.error),
            )
        }
    }
}

/** The search pill: magnifier, field, clear. Mirrors the sessions search. */
@Suppress("DEPRECATION")
@Composable
private fun ModelSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(percent = 50)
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
            modifier = Modifier.weight(1f),
            textStyle = uiStyle(LhType.lg, palette.foreground),
            cursorBrush = SolidColor(palette.foreground),
            singleLine = true,
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        LhText(
                            text = "Search models",
                            style = uiStyle(LhType.lg, palette.mutedForeground.copy(alpha = 0.6f)),
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotEmpty()) {
            LhIconButton(
                description = "Clear search",
                onClick = { onValueChange("") },
                shape = RoundedCornerShape(percent = 50),
                pressedBackground = palette.accent,
            ) {
                CloseGlyph(tint = palette.mutedForeground, dimension = 12.dp)
            }
        }
    }
}

/** The grouped list: one owner heading per group, 48dp rows under it. */
@Composable
private fun ModelList(
    state: ModelPickerUiState,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val groups = state.groups
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = LhSpacing.x4),
    ) {
        if (groups.isEmpty()) {
            item(key = "empty") {
                LhText(
                    text = if (state.models.isEmpty()) {
                        "No models available for this provider."
                    } else {
                        "No models match."
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x6),
                    style = uiStyle(LhType.sm, palette.mutedForeground),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            groups.forEach { group ->
                item(key = "header:${group.label}") { GroupHeader(label = group.label) }
                items(group.models, key = { "model:${it.id}" }) { model ->
                    ModelRow(
                        model = model,
                        selected = state.isSelected(model),
                        onClick = { onSelect(model.id) },
                    )
                }
            }
        }
    }
}

/** A quiet owner caption, the app's section-label language. */
@Composable
private fun GroupHeader(label: String) {
    val palette = lhPalette()
    LhText(
        text = label.uppercase(Locale.ROOT),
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

/** One model: id, and the check on the selected row. */
@Composable
private fun ModelRow(model: ModelInfo, selected: Boolean, onClick: () -> Unit) {
    val palette = lhPalette()
    LhPressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        restColor = if (selected) palette.accent else Color.Transparent,
        pressedColor = palette.accent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            LhText(
                text = model.id,
                modifier = Modifier.weight(1f),
                style = uiStyle(LhType.base, palette.foreground),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (selected) {
                LhText(
                    text = "✓",
                    style = uiStyle(LhType.lg, palette.foreground, FontWeight.Bold),
                )
            }
        }
    }
}

/** One centered notice, an optional detail line, and an optional action. */
@Composable
private fun PickerNotice(
    text: String,
    color: Color,
    detail: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = lhPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LhText(
            text = text,
            style = uiStyle(LhType.sm, color),
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Spacer(Modifier.height(LhSpacing.x1))
            LhText(
                text = detail,
                style = uiStyle(LhType.xs, palette.mutedForeground),
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(LhSpacing.x3))
            PickerAction(label = actionLabel, onClick = onAction)
        }
    }
}

/** A bordered 48dp text action (the retry seam). */
@Composable
private fun PickerAction(label: String, onClick: () -> Unit) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.lg)
    LhPressable(
        onClick = onClick,
        shape = shape,
        modifier = Modifier
            .clip(shape)
            .border(1.dp, palette.border, shape),
        pressedColor = palette.accent,
    ) {
        Box(
            modifier = Modifier
                .height(LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x4),
            contentAlignment = Alignment.Center,
        ) {
            LhText(
                text = label,
                style = uiStyle(LhType.sm, palette.foreground, FontWeight.Medium),
            )
        }
    }
}
