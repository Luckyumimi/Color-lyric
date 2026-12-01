package shop.terramoor.github.io.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Column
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
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import kotlinx.coroutines.flow.collectLatest
import shop.terramoor.github.io.R

// Older releases did not record their version. Package timestamps distinguish a fresh
// install from an in-place update until the first confirmed launch of a tracked version.
internal fun needsLegacyProviderNotice(recordedMajor: Int, firstInstall: Boolean): Boolean =
    recordedMajor == 1 || (recordedMajor == 0 && !firstInstall)

@Composable
internal fun LegacyProviderUpgradeDialog(onConfirm: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val haptic by rememberUpdatedState(rememberCouiHaptic())
    val confirm by rememberUpdatedState(onConfirm)
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(interaction) {
        interaction.interactions.collectLatest { event ->
            if (event !is PressInteraction.Press) return@collectLatest
            val started = withFrameNanos { it }
            var nextPulse = started
            try {
                while (progress < 1f) {
                    withFrameNanos { now ->
                        progress = ((now - started) / HOLD_NANOS.toFloat()).coerceIn(0f, 1f)
                        if (progress < 1f && now >= nextPulse) {
                            haptic(CouiHapticEffect.SteppingShort)
                            nextPulse = now + PULSE_INTERVAL_NANOS
                        }
                    }
                }
                confirm()
            } finally {
                progress = 0f
            }
        }
    }
    BackHandler { }
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val holdLabel = stringResource(R.string.upgrade_provider_hold)
    OverlayDialog(
        show = true,
        title = stringResource(R.string.upgrade_provider_title),
        summary = stringResource(R.string.upgrade_provider_message, stringResource(R.string.provider_universal)),
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = {},
    ) {
        // Match the dialog footer insets while keeping control of the button's press events.
        Column(Modifier.fillMaxWidth().padding(DialogDefaults.ButtonBarInsideMargin)) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    .alpha(if (progress > 0f) 1f else 0f),
                progress = progress,
            )
            Button(
                onClick = {},
                modifier = Modifier.fillMaxWidth().semantics {
                    onLongClick(label = holdLabel) {
                        haptic(CouiHapticEffect.ShortTripleVibrate)
                        confirm()
                        true
                    }
                },
                minHeight = DialogDefaults.ButtonBarMinHeight,
                interactionSource = interaction,
                pressScaleEnabled = true,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(holdLabel, style = COUITheme.textStyles.buttonL)
            }
        }
    }
}

private const val HOLD_NANOS = 1_200_000_000L
private const val PULSE_INTERVAL_NANOS = 75_000_000L
