package shop.terramoor.github.io.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSettingsConstants
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsConfig
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiThinking
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsTranslator as Translator
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import shop.terramoor.github.io.R

@Composable
internal fun AiLyricsSettings(
    context: Context,
    onChange: () -> Unit,
    onOpenCache: () -> Unit,
    onOpenHistory: () -> Unit,
    targetLanguage: @Composable () -> Unit,
) {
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
    val testScope = rememberCoroutineScope()
    var testingModel by remember { mutableStateOf(false) }
    val testResult = remember(draft.baseUrl, draft.key, draft.model, draft.thinking) {
        mutableStateOf<Translator.Result?>(null)
    }
    val testSummary = when (val result = testResult.value) {
        is Translator.Result.Success -> stringResource(R.string.lyrics_ai_test_success)
        is Translator.Result.HttpError -> stringResource(R.string.lyrics_ai_test_http_error, result.code)
        Translator.Result.InvalidConfig -> stringResource(R.string.lyrics_ai_test_invalid_config)
        Translator.Result.InvalidResponse -> stringResource(R.string.lyrics_ai_test_invalid_response)
        Translator.Result.NetworkError -> stringResource(R.string.lyrics_ai_test_network_error)
        null -> null
    }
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
    val balanceSummary = when (val result = balance) {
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
    SettingsPreferenceGroup(null) {
        item {
            TactileSwitchPreference(enabled, {
                enabled = it
                if (it) BuiltinLyricsConfig.setAi(context, draft)
                else BuiltinLyricsConfig.setBoolean(context, UniversalSettingsConstants.KEY_AUTO_TRANSLATE, false)
                onChange()
            }, stringResource(R.string.lyrics_hub_auto_translate), enabled || initial.isReady() || draft.isReady())
        }
        item { targetLanguage() }
        item {
            TuningDropdown(
                title = stringResource(R.string.lyrics_ai_thinking),
                items = listOf(
                    stringResource(R.string.lyrics_ai_thinking_off), stringResource(R.string.lyrics_ai_thinking_low),
                    stringResource(R.string.lyrics_ai_thinking_high), stringResource(R.string.lyrics_ai_thinking_max),
                ),
                selectedIndex = thinking.ordinal,
            ) { thinking = AiThinking.entries[it] }
        }
    }
    Column {
        SettingsPreferenceGroup(stringResource(R.string.lyrics_ai_connection)) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fieldModifier = Modifier.fillMaxWidth()
                    TextField(baseUrl, { baseUrl = it.take(2048) }, fieldModifier, backgroundMode = TextFieldMode.Rectangle,
                        label = stringResource(R.string.lyrics_ai_base_url), singleLine = true, showClearButton = true)
                    TextField(apiKey, { apiKey = it.take(2048) }, fieldModifier, backgroundMode = TextFieldMode.Rectangle,
                        label = stringResource(R.string.lyrics_ai_key), singleLine = true, showClearButton = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation())
                    TextField(model, { model = it.take(160) }, fieldModifier, backgroundMode = TextFieldMode.Rectangle,
                        label = stringResource(R.string.lyrics_ai_model), singleLine = true, showClearButton = true)
                }
            }
            item {
                BasicComponent(
                    title = stringResource(R.string.lyrics_ai_model_test),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    summary = if (testingModel) stringResource(R.string.lyrics_ai_test_running) else testSummary,
                    endActions = {
                        TextButton(
                            text = stringResource(R.string.lyrics_ai_test_button),
                            enabled = draft.isReady() && !testingModel,
                            minWidth = ButtonDefaults.MinWidthSmall,
                            minHeight = ButtonDefaults.MinHeightSmall,
                            insideMargin = ButtonDefaults.InsideMarginSmall,
                            onClick = {
                                if (!testingModel) {
                                    testingModel = true
                                    testResult.value = null
                                    testScope.launch {
                                        try {
                                            testResult.value = withContext(Dispatchers.IO) { Translator.testModel(draft) }
                                        } finally {
                                            testingModel = false
                                        }
                                    }
                                }
                            },
                        )
                    },
                )
            }
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
            SettingSummary(stringResource(R.string.lyrics_ai_recommendation))
            TextButton(
                text = stringResource(R.string.lyrics_ai_register),
                onClick = { runCatching { uri.openUri("https://www.lingsuan.si/register?invite_code=775XG3PS") } },
                minWidth = 0.dp,
                insideMargin = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                colors = ButtonDefaults.textButtonColorsBorderless(),
            )
        }
    }
    SettingsPreferenceGroup(stringResource(R.string.lyrics_ai_prompt)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val promptLabel = stringResource(R.string.lyrics_ai_prompt)
                TextField(
                    value = prompt,
                    onValueChange = { prompt = it.take(AiLyricsConfig.MAX_PROMPT_LENGTH) },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)
                        .semantics { contentDescription = promptLabel },
                    backgroundMode = TextFieldMode.Rectangle,
                    singleLine = false,
                    showClearButton = true,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        text = stringResource(R.string.lyrics_ai_reset_prompt),
                        onClick = { prompt = AiLyricsConfig.DEFAULT_PROMPT },
                        enabled = prompt != AiLyricsConfig.DEFAULT_PROMPT,
                        colors = ButtonDefaults.textButtonColorsBorderless(),
                    )
                }
            }
        }
    }
    HubPrimaryButton(
        label = stringResource(R.string.lyrics_ai_save),
        enabled = draft.isReady(),
        modifier = Modifier.fillMaxWidth(),
        small = false,
    ) {
        BuiltinLyricsConfig.setAi(context, draft)
        prompt = draft.prompt
        enabled = true
        onChange()
        Toast.makeText(context, R.string.lyrics_ai_saved, Toast.LENGTH_SHORT).show()
    }
    val jobsJson = usage["aiTranslationJobs"]
    val legacyJob = usage["aiTranslatingSong"].orEmpty()
    val jobs = remember(jobsJson, legacyJob) {
        runCatching {
            val array = JSONArray(jobsJson ?: "[]")
            List(array.length()) { index ->
                val job = array.getJSONObject(index)
                job.optString("title") to job.optString("artist")
            }
        }.getOrDefault(emptyList()).ifEmpty {
            if (legacyJob.isBlank()) emptyList() else listOf(legacyJob to "")
        }
    }
    SettingsPreferenceGroup(null) {
        item {
            BasicComponent(
                title = stringResource(R.string.lyrics_ai_current),
                summary = if (jobs.isEmpty()) stringResource(R.string.lyrics_ai_idle) else null,
            )
        }
        jobs.forEach { (title, artist) ->
            item {
                BasicComponent(
                    title = title.ifBlank { stringResource(R.string.lyrics_hub_no_track) },
                    summary = artist.takeIf(String::isNotBlank),
                    startAction = { HubTrackCover(title, artist) },
                )
            }
        }
        item { HubNavigation(stringResource(R.string.lyrics_translation_history), onClick = onOpenHistory) }
        item { HubNavigation(stringResource(R.string.lyrics_ai_cache), onClick = onOpenCache) }
    }
    SettingsPreferenceGroup(stringResource(R.string.lyrics_ai_usage)) {
        item {
            BasicComponent(
                title = stringResource(R.string.lyrics_ai_token_total, formatTokens("aiTotalTokens")),
                summary = stringResource(R.string.lyrics_ai_tokens, formatTokens("aiInputTokens"), formatTokens("aiOutputTokens")),
            )
        }
        item {
            BasicComponent(
                title = stringResource(R.string.lyrics_ai_balance_title),
                summary = balanceSummary,
                endActions = {
                    TextButton(
                        text = stringResource(R.string.lyrics_ai_check_balance),
                        onClick = { balance = null; query++ },
                        minWidth = ButtonDefaults.MinWidthSmall,
                        minHeight = ButtonDefaults.MinHeightSmall,
                        insideMargin = ButtonDefaults.InsideMarginSmall,
                        enabled = draft.isOfficialDeepSeek && draft.isReady() && (query == 0 || balance != null),
                    )
                },
            )
        }
    }
}
