package shop.terramoor.github.io.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import kotlinx.coroutines.flow.collectLatest
import shop.terramoor.github.io.R

@Composable
internal fun UnsupportedSettingsPage(
    @StringRes title: Int,
    @StringRes summary: Int,
    onLongPressAcknowledge: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptic by rememberUpdatedState(rememberCouiHaptic())
    val acknowledge by rememberUpdatedState(onLongPressAcknowledge)
    var progress by remember { mutableFloatStateOf(0f) }
    val acknowledgeLabel = stringResource(R.string.astraflow_acknowledge)
    LaunchedEffect(interaction) {
        interaction.interactions.collectLatest { event ->
            if (event !is PressInteraction.Press) return@collectLatest
            val started = withFrameNanos { it }
            var nextPulse = started
            haptic(CouiHapticEffect.Strength)
            try {
                while (progress < 1f) {
                    withFrameNanos { now ->
                        progress = ((now - started) / ASTRAFLOW_ACK_HOLD_NANOS.toFloat()).coerceIn(0f, 1f)
                        if (progress < 1f && now >= nextPulse) {
                            haptic(CouiHapticEffect.SteppingShort)
                            nextPulse = now + ASTRAFLOW_ACK_PULSE_NANOS
                        }
                    }
                }
                haptic(CouiHapticEffect.ShortTripleVibrate)
                acknowledge?.invoke()
            } finally {
                progress = 0f
            }
        }
    }
    BackHandler { }
    Scaffold(modifier = Modifier.fillMaxSize(), containerColor = COUITheme.colorScheme.background) {
        OverlayDialog(
            show = true,
            title = stringResource(title),
            titleColor = COUITheme.colorScheme.error,
            summary = stringResource(summary),
            onDismissRequest = {},
        ) {
            if (onLongPressAcknowledge != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            .alpha(if (progress > 0f) 1f else 0f),
                        progress = progress,
                    )
                    Button(
                        onClick = {},
                        modifier = Modifier.fillMaxWidth().semantics {
                            onLongClick(label = acknowledgeLabel) {
                                haptic(CouiHapticEffect.ShortTripleVibrate)
                                acknowledge?.invoke()
                                true
                            }
                        },
                        interactionSource = interaction,
                        pressScaleEnabled = true,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(acknowledgeLabel, style = COUITheme.textStyles.buttonL)
                    }
                }
            }
        }
    }
}

private const val ASTRAFLOW_ACK_HOLD_NANOS = 1_200_000_000L
private const val ASTRAFLOW_ACK_PULSE_NANOS = 250_000_000L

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
