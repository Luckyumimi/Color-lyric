package shop.terramoor.github.io.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import shop.terramoor.github.io.R
import shop.terramoor.github.io.settings.TerraMoorApp.Connection

@Composable
internal fun NativeMediaFallbackGroup(content: CardListGroupScope.() -> Unit) {
    val app = LocalContext.current.applicationContext as TerraMoorApp
    val state by app.state.collectAsState()
    val packages = state.settings.nativeMediaPackages
    val ready = state.connection == Connection.READY
    val focus = LocalFocusManager.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }

    SettingsPreferenceGroup(null) {
        content()
        item {
            BasicComponent(
                title = stringResource(R.string.native_media_blacklist),
                summary = stringResource(R.string.native_media_blacklist_hint),
                onClick = {
                    if (adding) focus.clearFocus()
                    adding = !adding
                },
                enabled = adding || (ready && packages.size < MAX_NATIVE_MEDIA_PACKAGES),
            )
        }
        item("nativeMediaPackageEditor") {
            ExpandableGroupContent(expanded = adding) {
                NativeMediaPackageEditor(
                    input = input,
                    onInput = { input = it },
                    packages = packages,
                    enabled = ready,
                    onAdd = { if (app.addNativeMediaPackages(input)) input = "" },
                    onClose = { adding = false; input = "" },
                )
            }
        }
        packages.sorted().forEach { pkg ->
            item {
                BasicComponent(
                    title = pkg,
                    endActions = {
                        HubPrimaryButton(stringResource(R.string.lyrics_hub_delete), enabled = ready) {
                            app.removeNativeMediaPackage(pkg)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun NativeMediaPackageEditor(
    input: String,
    onInput: (String) -> Unit,
    packages: Set<String>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    val additions = remember(input) { parseNativeMediaPackageInput(input) }
    val newPackages = additions.orEmpty() - packages
    val exceedsLimit = packages.size + newPackages.size > MAX_NATIVE_MEDIA_PACKAGES
    val hint = when {
        additions == null -> stringResource(R.string.native_media_blacklist_invalid)
        exceedsLimit -> stringResource(R.string.native_media_blacklist_limit, MAX_NATIVE_MEDIA_PACKAGES)
        additions.isNotEmpty() && newPackages.isEmpty() -> stringResource(R.string.native_media_blacklist_duplicate)
        else -> stringResource(R.string.native_media_blacklist_input_hint)
    }
    val relocation = remember { BringIntoViewRequester() }
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.native_media_blacklist_add)
    LaunchedEffect(relocation) { relocation.bringIntoView() }
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(relocation).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextField(
            value = input,
            onValueChange = { onInput(it.take(MAX_NATIVE_MEDIA_INPUT_LENGTH + 1)) },
            modifier = Modifier.fillMaxWidth().heightIn(max = 128.dp),
            backgroundMode = TextFieldMode.Rectangle,
            label = label,
            useLabelAsPlaceholder = false,
            singleLine = false,
            showClearButton = true,
        )
        SettingSummary(hint)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    focus.clearFocus()
                    onClose()
                },
                pressScaleEnabled = true,
                minWidth = ButtonDefaults.MinWidthSmall,
                minHeight = ButtonDefaults.MinHeightSmall,
                cornerRadius = ButtonDefaults.CornerRadiusSmall,
                insideMargin = ButtonDefaults.InsideMarginSmall,
                colors = ButtonDefaults.buttonColorsTransparent(),
            ) {
                Text(stringResource(android.R.string.cancel), style = ButtonDefaults.textStyleSmall())
            }
            HubPrimaryButton(
                label = stringResource(R.string.lyrics_hub_add),
                enabled = enabled && !exceedsLimit && newPackages.isNotEmpty(),
                onClick = onAdd,
            )
        }
    }
}
