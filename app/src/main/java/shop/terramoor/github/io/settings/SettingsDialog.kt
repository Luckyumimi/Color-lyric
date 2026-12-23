package shop.terramoor.github.io.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import shop.terramoor.github.io.R

@Composable
internal fun UnsupportedColorOsPage() {
    BackHandler { }
    Scaffold(modifier = Modifier.fillMaxSize(), containerColor = COUITheme.colorScheme.background) {
        OverlayDialog(
            show = true,
            title = stringResource(R.string.cos15_unsupported_title),
            titleColor = COUITheme.colorScheme.error,
            summary = stringResource(R.string.cos15_unsupported_summary),
            onDismissRequest = {},
        ) { }
    }
}

@Composable
internal fun SettingsDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmAction: DialogButtonBarAction,
    message: String? = null,
    dismissAction: DialogButtonBarAction? = null,
    destructive: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        title = title,
        summary = message,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = onDismissRequest,
    ) {
        content()
        DialogButtonBar(
            negative = dismissAction,
            positive = confirmAction.takeUnless { destructive },
            neutral = confirmAction.takeIf { destructive },
        )
    }
}
