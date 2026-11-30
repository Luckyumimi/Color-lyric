package shop.terramoor.github.io.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.ArrowUpDown
import io.github.suqi8.coui.kmp.popup.OverlayDropdownPopup
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic

@Composable
internal fun TuningDropdown(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    titleAction: (@Composable () -> Unit)? = null,
    itemEnabled: (Int) -> Boolean = { true },
    onSelectedIndexChange: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val haptic = rememberCouiHaptic()
    val colors = COUITheme.colorScheme
    val open = {
        haptic(CouiHapticEffect.Strength)
        expanded = true
    }
    val end: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            Text(
                text = items.getOrNull(selectedIndex).orEmpty(),
                color = if (enabled) colors.labelSecondary else colors.disabledNeutral,
                style = COUITheme.textStyles.bodyM,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically).widthIn(max = 156.dp).padding(end = 4.dp),
            )
            Icon(
                imageVector = COUIIcons.Basic.ArrowUpDown,
                contentDescription = null,
                tint = if (enabled) colors.labelTertiary else colors.disabledNeutral,
                modifier = Modifier.align(Alignment.CenterVertically).size(14.dp, 24.dp),
            )
    }
    Box {
        if (titleAction == null) {
            BasicComponent(title = title, enabled = enabled, role = Role.DropdownList,
                holdDownState = expanded && enabled, onClick = open, endActions = end)
        } else {
            BasicComponent(enabled = enabled, role = Role.DropdownList,
                holdDownState = expanded && enabled, onClick = open, endActions = end) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = if (enabled) colors.labelPrimary else colors.disabledNeutral,
                        style = COUITheme.textStyles.bodyXL, modifier = Modifier.weight(1f, fill = false))
                    titleAction()
                }
            }
        }
        OverlayDropdownPopup(
            entry = DropdownEntry(items = items.mapIndexed { index, label ->
                DropdownItem(
                    text = label,
                    selected = index == selectedIndex,
                    enabled = itemEnabled(index),
                    onClick = { if (itemEnabled(index)) onSelectedIndexChange(index) },
                )
            }),
            show = expanded && enabled,
            onDismiss = { expanded = false },
            onDismissFinished = {},
            maxHeight = null,
            dropdownColors = DropdownDefaults.dropdownColors(),
            renderInRootScaffold = true,
        )
    }
}
