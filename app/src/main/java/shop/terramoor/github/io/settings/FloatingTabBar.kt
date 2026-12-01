package shop.terramoor.github.io.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import shop.terramoor.github.io.R

internal enum class SettingsTab(@StringRes val title: Int) {
    HOME(R.string.tab_home),
    TUNING(R.string.tab_tuning),
    SETTINGS(R.string.lyrics_tab_settings),
    ABOUT(R.string.tab_about),
}

@Composable
internal fun FloatingTabBar(
    selected: SettingsTab,
    onSelect: (SettingsTab) -> Boolean,
) {
    FloatingNavigationBar {
        SettingsTab.entries.forEach { tab ->
            FloatingNavigationBarItem(
                selected = selected == tab,
                onClick = { if (tab != selected) onSelect(tab) },
                icon = tabIcon(tab),
                label = stringResource(tab.title),
                modifier = Modifier.pressDownHaptic(),
            )
        }
    }
}

@Composable
private fun tabIcon(tab: SettingsTab): ImageVector = when (tab) {
    SettingsTab.HOME -> ImageVector.vectorResource(R.drawable.ic_tab_home)
    SettingsTab.TUNING -> COUIIcons.Settings
    SettingsTab.SETTINGS -> ImageVector.vectorResource(R.drawable.ic_lyrics_provider)
    SettingsTab.ABOUT -> ImageVector.vectorResource(R.drawable.ic_tab_about)
}

@Composable
internal fun Modifier.pressDownHaptic(): Modifier {
    val haptic by rememberUpdatedState(rememberCouiHaptic())
    return pointerInput(Unit) {
        awaitEachGesture {
            // Observe the down before the component handles it, leaving its gesture intact.
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            haptic(CouiHapticEffect.Strength)
        }
    }
}
