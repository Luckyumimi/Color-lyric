package shop.terramoor.github.io.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Settings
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
