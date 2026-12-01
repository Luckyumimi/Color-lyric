package shop.terramoor.github.io.settings

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSettingsConstants
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsConfig
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiThinking
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import shop.terramoor.github.io.R

@Composable
internal fun AiLyricsSettings(context: Context, onChange: () -> Unit) {
    val initial = remember { BuiltinLyricsConfig.readAi(context) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.key) }
    var model by remember { mutableStateOf(initial.model) }
    var thinking by remember { mutableStateOf(initial.thinking) }
    var prompt by remember { mutableStateOf(initial.prompt) }
    var enabled by remember { mutableStateOf(BuiltinLyricsConfig.read(context).autoTranslate && initial.isReady()) }
    val draft = AiLyricsConfig(
        baseUrl.trim(), apiKey.trim(), model.trim().ifEmpty { AiLyricsConfig.DEFAULT_MODEL }, prompt, thinking,
    )
    val uri = LocalUriHandler.current
    val snapshot by BuiltinLyricsEvents.snapshot.collectAsState()
    val usage = snapshot.fields
    val numberFormat = NumberFormat.getIntegerInstance()
    fun formatTokens(field: String): String = usage[field]?.toLongOrNull()?.let(numberFormat::format) ?: "—"
    var query by remember(draft.baseUrl, draft.key) { mutableStateOf(0) }
    var balance by remember(draft.baseUrl, draft.key) { mutableStateOf<DeepSeekBalance.Result?>(null) }
    LaunchedEffect(draft.baseUrl, draft.key, query) {
        if (query != 0) balance = withContext(Dispatchers.IO) { DeepSeekBalance.query(draft) }
    }
    SettingsGroup(null) {
        TactileSwitchPreference(enabled, {
            enabled = it
            if (it) BuiltinLyricsConfig.setAi(context, draft)
            else BuiltinLyricsConfig.setBoolean(context, UniversalSettingsConstants.KEY_AUTO_TRANSLATE, false)
            onChange()
        }, stringResource(R.string.lyrics_hub_auto_translate), enabled || initial.isReady() || draft.isReady())
        val fieldModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        TextField(baseUrl, { baseUrl = it.take(2048) }, fieldModifier, backgroundMode = TextFieldMode.Rectangle,
            label = stringResource(R.string.lyrics_ai_base_url), singleLine = true, showClearButton = true)
        TextField(apiKey, { apiKey = it.take(2048) }, fieldModifier, backgroundMode = TextFieldMode.Rectangle,
            label = stringResource(R.string.lyrics_ai_key), singleLine = true, showClearButton = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation())
        TextField(model, { model = it.take(160) }, fieldModifier, backgroundMode = TextFieldMode.Rectangle,
            label = stringResource(R.string.lyrics_ai_model), singleLine = true, showClearButton = true)
        TuningDropdown(
            title = stringResource(R.string.lyrics_ai_thinking),
            items = listOf(
                stringResource(R.string.lyrics_ai_thinking_off), stringResource(R.string.lyrics_ai_thinking_low),
                stringResource(R.string.lyrics_ai_thinking_high), stringResource(R.string.lyrics_ai_thinking_max),
            ),
            selectedIndex = draft.effectiveThinking.ordinal,
            enabled = draft.supportsThinking,
        ) { thinking = AiThinking.entries[it] }
        TextField(
            value = prompt,
            onValueChange = { prompt = it.take(AiLyricsConfig.MAX_PROMPT_LENGTH) },
            modifier = fieldModifier.heightIn(max = 240.dp),
            backgroundMode = TextFieldMode.Rectangle,
            label = stringResource(R.string.lyrics_ai_prompt),
            singleLine = false,
            showClearButton = true,
        )
        TextButton(
            text = stringResource(R.string.lyrics_ai_reset_prompt),
            onClick = { prompt = AiLyricsConfig.DEFAULT_PROMPT },
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Button(onClick = {
            BuiltinLyricsConfig.setAi(context, draft)
            prompt = draft.prompt
            enabled = true
            onChange()
        }, modifier = fieldModifier, enabled = draft.isReady()) { Text(stringResource(R.string.lyrics_ai_save)) }
    }
    SettingsGroup(stringResource(R.string.lyrics_ai_usage)) {
        val statsModifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        SettingSummary(stringResource(R.string.lyrics_ai_tokens,
            formatTokens("aiTotalTokens"), formatTokens("aiInputTokens"), formatTokens("aiOutputTokens")), statsModifier)
        val message = when (val result = balance) {
            is DeepSeekBalance.Result.Available -> listOfNotNull(
                result.balances.joinToString(" · ").takeIf(String::isNotBlank),
                if (!result.canCall) stringResource(R.string.lyrics_ai_balance_empty) else null,
            ).joinToString(" · ")
            DeepSeekBalance.Result.Unauthorized -> stringResource(R.string.lyrics_ai_balance_key_invalid)
            DeepSeekBalance.Result.Failed -> stringResource(R.string.lyrics_ai_balance_failed)
            null -> when {
                !draft.isOfficialDeepSeek -> stringResource(R.string.lyrics_ai_balance_official)
                query != 0 -> stringResource(R.string.lyrics_ai_balance_loading)
                else -> null
            }
        }
        if (message != null) SettingSummary(message, statsModifier)
        TextButton(
            text = stringResource(R.string.lyrics_ai_check_balance),
            onClick = { balance = null; query++ },
            modifier = statsModifier,
            enabled = draft.isOfficialDeepSeek && draft.isReady() && (query == 0 || balance != null),
        )
    }
    SettingSummary(stringResource(R.string.lyrics_ai_recommendation), Modifier.padding(horizontal = 16.dp))
    Button(onClick = { runCatching { uri.openUri("https://www.lingsuan.si/register?invite_code=775XG3PS") } },
        modifier = Modifier.padding(horizontal = 16.dp)) { Text(stringResource(R.string.lyrics_ai_register)) }
}
