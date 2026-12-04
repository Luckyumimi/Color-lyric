package shop.terramoor.github.io.settings

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.andrealtb.coloroslyrics.provider.universal.LyricsOperationHistory
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import shop.terramoor.github.io.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HistoryRow(
    val id: String, val title: String, val artist: String, val status: String, val updated: Long,
    val providerMode: String, val source: String, val durationMs: Long,
)

@Composable
internal fun LyricsHistoryPage(translation: Boolean, bottomClearance: Dp, revision: String?) {
    val context = LocalContext.current
    val response by BuiltinLyricsEvents.historyResponse.collectAsState()
    val listOperation = if (translation) "translation-history" else "fallback-history"
    var rows by remember { mutableStateOf<List<HistoryRow>>(emptyList()) }
    var nextOffset by remember { mutableStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var requestId by remember { mutableLongStateOf(0L) }
    var loadedRevision by remember { mutableStateOf<String?>(null) }
    var listStatus by remember { mutableStateOf<Int?>(null) }
    var pendingOperation by remember { mutableStateOf("") }
    var retryTitle by remember { mutableStateOf("") }
    var preserveLoadedPages by remember { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    fun request(operation: String = listOperation, key: String = "", offset: Int = 0, preservePages: Boolean = false) {
        if (requestId != 0L) return
        pendingOperation = operation
        preserveLoadedPages = preservePages
        requestId = android.os.SystemClock.elapsedRealtimeNanos()
        if (operation == listOperation) {
            listStatus = null
            if (offset == 0) loadedRevision = revision
        }
        BuiltinLyricsEvents.cacheRequest(context, operation, key = key, offset = offset, requestId = requestId)
    }

    fun showError(operation: String) {
        val message = if (operation == "translation-history-retry") R.string.lyrics_history_retry_unavailable
            else R.string.lyrics_history_unavailable
        if (operation == listOperation) listStatus = message
        else Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) { request() }
    LaunchedEffect(revision, requestId) {
        if (requestId == 0L && revision != loadedRevision) request(preservePages = true)
    }
    LaunchedEffect(requestId) {
        if (requestId == 0L) return@LaunchedEffect
        delay(8_000L)
        showError(pendingOperation)
        requestId = 0L
    }
    LaunchedEffect(response) {
        val reply = response?.takeIf { it.requestId != 0L && it.requestId == requestId } ?: return@LaunchedEffect
        requestId = 0L
        if (!reply.success) {
            showError(reply.operation)
            return@LaunchedEffect
        }
        when (reply.operation) {
            listOperation -> {
                val page = runCatching { JSONArray(checkNotNull(reply.payload)) }.getOrNull()
                if (page == null) {
                    showError(listOperation)
                    return@LaunchedEffect
                }
                val batch = List(page.length()) { index ->
                    val entry = page.getJSONObject(index)
                    HistoryRow(entry.optString("id"), entry.optString("title"), entry.optString("artist"),
                        entry.optString("status"), entry.optLong("updated"), entry.optString("providerMode"),
                        entry.optString("source"), entry.optLong("durationMs"))
                }
                val keepPages = preserveLoadedPages && nextOffset > LyricsOperationHistory.PAGE_SIZE
                rows = when {
                    reply.offset != 0 -> rows + batch
                    keepPages -> batch + rows.drop(batch.size)
                    else -> batch
                }.distinctBy(HistoryRow::id)
                if (!keepPages) {
                    nextOffset = reply.offset + batch.size
                    hasMore = batch.size == LyricsOperationHistory.PAGE_SIZE
                }
            }
            "translation-history-retry" -> {
                Toast.makeText(context, context.getString(R.string.lyrics_history_retry_toast, retryTitle), Toast.LENGTH_SHORT).show()
            }
            "translation-history-result" -> {
                val result = runCatching { JSONObject(checkNotNull(reply.payload)).optString("translationLyric") }
                    .getOrDefault("")
                if (result.isBlank()) showError(reply.operation)
                else {
                    results = results + (reply.key to result)
                    expandedId = reply.key
                }
            }
        }
    }

    val topClearance = LocalSettingsTopClearance.current.calculateTopPadding()
    LazyColumn(
        modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topClearance + 12.dp,
            bottom = bottomClearance + 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SettingsPreferenceGroup(null) {
                item { HubNavigation(stringResource(R.string.lyrics_history_refresh), enabled = requestId == 0L) { request() } }
                val message = listStatus ?: when {
                    rows.isEmpty() && requestId != 0L && pendingOperation == listOperation -> R.string.lyrics_history_loading
                    rows.isEmpty() -> R.string.lyrics_hub_empty
                    else -> null
                }
                if (message != null) item { BasicComponent(title = stringResource(message)) }
            }
        }
        items(rows, key = HistoryRow::id) { row ->
            val timestamp = remember(row.updated) {
                SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(row.updated))
            }
            val songTitle = row.title.ifBlank { stringResource(R.string.lyrics_hub_no_track) }
            SettingsPreferenceGroup(null) {
                item {
                    val sourceMode = row.providerMode.takeIf(String::isNotBlank)?.let {
                        stringResource(LyricsProviderMode.fromId(it).title)
                    }.orEmpty()
                    val source = row.source.takeIf(String::isNotBlank)?.let { lyricSourceLabel(it) ?: sourceName(it) }
                    BasicComponent(
                        title = songTitle,
                        summary = listOf(row.artist, timestamp, sourceMode).filter(String::isNotBlank).joinToString(" · "),
                        startAction = { HubTrackCover(row.title, row.artist) },
                        endActions = { HistoryStatusTag(row.status, if (translation) null else source, row.durationMs) },
                    )
                }
                if (translation) {
                    if (row.status == "success") item {
                        val expanded = expandedId == row.id
                        HubNavigation(
                            stringResource(if (expanded) R.string.lyrics_history_hide_result else R.string.lyrics_history_view_result),
                            enabled = expanded || requestId == 0L,
                        ) {
                            if (expanded) expandedId = null
                            else request("translation-history-result", row.id)
                        }
                        ExpandableGroupContent(expanded = expanded) {
                            Text(results[row.id].orEmpty(), Modifier.padding(16.dp), color = COUITheme.colorScheme.labelPrimary,
                                style = COUITheme.textStyles.bodyM)
                        }
                    }
                    item {
                        HubNavigation(stringResource(R.string.lyrics_history_retry), enabled = requestId == 0L) {
                            retryTitle = songTitle
                            request("translation-history-retry", row.id)
                        }
                    }
                }
            }
        }
        if (hasMore) item {
            SettingsPreferenceGroup(null) {
                item { HubNavigation(stringResource(R.string.lyrics_history_more), enabled = requestId == 0L) { request(offset = nextOffset) } }
            }
        }
    }
}

@Composable
private fun HistoryStatusTag(status: String, source: String?, durationMs: Long) {
    @StringRes val label = when (status) {
        "success" -> R.string.lyrics_history_success
        "applied" -> R.string.lyrics_history_applied
        "superseded" -> R.string.lyrics_history_superseded
        "skipped" -> R.string.lyrics_history_skipped
        "miss" -> R.string.lyrics_hub_no_lyrics_tag
        else -> R.string.lyrics_history_failed
    }
    val color = when (status) {
        "success", "applied" -> installedColor()
        "failed" -> unavailableColor()
        else -> COUITheme.colorScheme.labelSecondary
    }
    val statusLabel = stringResource(label)
    val text = when {
        !source.isNullOrBlank() -> source
        status == "success" && durationMs > 0L -> "$statusLabel|${String.format(Locale.getDefault(), "%.1fs", durationMs / 1000.0)}"
        else -> statusLabel
    }
    TagView(text, colors = TagViewDefaults.tagViewColors(
        containerColor = color.copy(alpha = 0.16f), contentColor = statusLabelColor(color),
    ))
}
