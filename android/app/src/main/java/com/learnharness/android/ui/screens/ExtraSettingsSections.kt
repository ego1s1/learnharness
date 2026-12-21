package com.learnharness.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.design.LhDimens
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.monoStyle
import com.learnharness.android.ui.design.uiStyle
import dev.learnharness.android.session.PluginRowView
import dev.learnharness.android.session.ShortcutView
import java.util.Locale

/**
 * The two remaining settings sections (audit rows 20-26) in the app's own
 * design system: [LhText], [LhPressable] and the desktop tokens, no Material
 * component, every row a 48dp touch target. The composables own no settings
 * state - they render the session views and report intent through callbacks,
 * exactly like [SettingsSections].
 *
 * - [KeyboardSettingsSection] - the registry subset with an enable toggle per
 *   shortcut (`keyboard-section.tsx`, bindings read-only on Android),
 * - [PluginsSettingsSection] - the installed roster with an enable toggle per
 *   plugin (`plugins-section.tsx`, install/uninstall stays on desktop).
 */

// ─── keyboard ────────────────────────────────────────────────────────────

/** One toggle row per shortcut; the binding chip is display-only. */
@Composable
fun KeyboardSettingsSection(
    shortcuts: List<ShortcutView>,
    onEnabledChange: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        ExtraSectionHeader("Keyboard")
        LhText(
            text = "Bindings follow the desktop registry. Toggle a shortcut on or off; rebinding stays on desktop.",
            modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x1),
            style = uiStyle(LhType.xs, lhPalette().mutedForeground),
        )
        shortcuts.forEach { shortcut ->
            ExtraToggleRow(
                label = shortcut.label,
                hint = "${shortcut.scope.replaceFirstChar { it.uppercase(Locale.ROOT) }} shortcut",
                keyLabel = shortcut.display,
                checked = shortcut.enabled,
                onCheckedChange = { enabled -> onEnabledChange(shortcut.action, enabled) },
            )
        }
    }
}

// ─── plugins ─────────────────────────────────────────────────────────────

/** The installed roster, read-only apart from each row's enable toggle. */
@Composable
fun PluginsSettingsSection(
    plugins: List<PluginRowView>,
    onEnabledChange: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPlugin: (String, String) -> Unit = { _, _ -> },
) {
    val palette = lhPalette()
    Column(modifier.fillMaxWidth()) {
        ExtraSectionHeader("Plugins")
        LhText(
            text = "Installed plugins are listed read-only. Enable or disable one here; the choice is saved with your settings.",
            modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x1),
            style = uiStyle(LhType.xs, palette.mutedForeground),
        )
        if (plugins.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LhDimens.chromeButton)
                    .padding(horizontal = LhSpacing.x4),
                contentAlignment = Alignment.CenterStart,
            ) {
                LhText(
                    text = "No plugins installed.",
                    style = uiStyle(LhType.sm, palette.mutedForeground),
                )
            }
        } else {
            plugins.forEach { plugin ->
                ExtraToggleRow(
                    label = plugin.name,
                    hint = plugin.id,
                    checked = plugin.enabled,
                    onCheckedChange = { enabled -> onEnabledChange(plugin.id, enabled) },
                )
                if (plugin.enabled) {
                    LhPressable(
                        onClick = { onOpenPlugin(plugin.id, plugin.name) },
                        modifier = Modifier.fillMaxWidth(),
                        pressedColor = palette.accent,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = LhDimens.chromeButton)
                                .padding(horizontal = LhSpacing.x4),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LhText(
                                text = "Open ${plugin.name}",
                                modifier = Modifier.weight(1f),
                                style = uiStyle(LhType.sm, palette.mutedForeground),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LhText(
                                text = "›",
                                style = uiStyle(LhType.lg, palette.mutedForeground),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─── shared building blocks ──────────────────────────────────────────────

/** A quiet uppercase group label, the app's section language. */
@Composable
private fun ExtraSectionHeader(label: String) {
    val palette = lhPalette()
    LhText(
        text = label.uppercase(Locale.ROOT),
        modifier = Modifier.padding(
            start = LhSpacing.x4,
            end = LhSpacing.x4,
            top = LhSpacing.x6,
            bottom = LhSpacing.x2,
        ),
        style = uiStyle(
            LhType.xs,
            palette.mutedForeground,
            FontWeight.Medium,
            letterSpacing = LhTracking.widest,
        ),
    )
}

/**
 * A 48dp-minimum whole-row toggle with an optional hint and trailing key chip;
 * the row is the target and the mark shows the state.
 */
@Composable
private fun ExtraToggleRow(
    label: String,
    hint: String? = null,
    keyLabel: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = lhPalette()
    LhPressable(
        onClick = { onCheckedChange(!checked) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LhDimens.chromeButton)
                .padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        ) {
            Column(Modifier.weight(1f)) {
                LhText(text = label, style = uiStyle(LhType.base, palette.foreground))
                if (hint != null) {
                    LhText(
                        text = hint,
                        style = uiStyle(LhType.xs, palette.mutedForeground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (keyLabel != null) ShortcutKeyChip(keyLabel)
            ExtraToggleMark(checked)
        }
    }
}

/** The desktop `kbd` chip: mono label on the muted well with a hairline. */
@Composable
private fun ShortcutKeyChip(label: String) {
    val palette = lhPalette()
    val shape = RoundedCornerShape(LhRadius.sm)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(palette.accent)
            .border(1.dp, palette.border, shape)
            .padding(horizontal = LhSpacing.x2, vertical = LhSpacing.x1),
        contentAlignment = Alignment.Center,
    ) {
        LhText(
            text = label,
            style = monoStyle(palette.foreground, LhType.xs),
            maxLines = 1,
        )
    }
}

/** The switch graphic: a pill track with the knob on the active side. */
@Composable
private fun ExtraToggleMark(checked: Boolean) {
    val palette = lhPalette()
    val pill = RoundedCornerShape(percent = 50)
    Row(
        modifier = Modifier
            .width(40.dp)
            .height(24.dp)
            .clip(pill)
            .background(if (checked) palette.foreground else palette.border)
            .padding(2.dp),
        horizontalArrangement = if (checked) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(pill)
                .background(if (checked) palette.background else palette.mutedForeground),
        )
    }
}
