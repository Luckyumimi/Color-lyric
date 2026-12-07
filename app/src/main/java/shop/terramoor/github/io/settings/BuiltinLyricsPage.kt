package shop.terramoor.github.io.settings

import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import androidx.compose.foundation.lazy.rememberLazyListState

import io.github.andrealtb.coloroslyrics.provider.universal.LyricsSourceConfigStore
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalFeatureConfig
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalAppNetwork
import io.github.andrealtb.coloroslyrics.provider.universal.NoLyricPolicy
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalLyricHistory
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSettingsConstants
import io.github.andrealtb.coloroslyrics.provider.universal.api.AppleMusicAuth
import io.github.andrealtb.coloroslyrics.provider.universal.api.CandidateLyricsResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import io.github.andrealtb.coloroslyrics.provider.universal.api.SearchCandidate
import io.github.andrealtb.coloroslyrics.provider.universal.ui.AppleMusicLoginActivity
import io.github.andrealtb.coloroslyrics.provider.universal.ui.AppleMusicTokenRefresher
import io.github.andrealtb.coloroslyrics.provider.universal.ui.AppleMusicWebToken
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.InputView
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.CancelButton
import io.github.suqi8.coui.kmp.basic.ChipTab
import io.github.suqi8.coui.kmp.basic.InputField as SearchInputField
import io.github.suqi8.coui.kmp.basic.SearchBar
import io.github.suqi8.coui.kmp.basic.SearchBarDefaults
import io.github.suqi8.coui.kmp.basic.SwipeAction
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewColors
import io.github.suqi8.coui.kmp.basic.TagViewDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Album
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import java.util.Locale
import org.json.JSONObject
import shop.terramoor.github.io.R

internal enum class LyricsSection(@androidx.annotation.StringRes val titleRes: Int) {
    HOME(R.string.lyrics_hub_title),
    LYRICON(R.string.lyricon_config),
    LYRICON_CATALOG(R.string.hle_pack_catalog),
    PLAYERS(R.string.lyrics_hub_players),
    SOURCES(R.string.lyrics_hub_sources),
    AI_TRANSLATION(R.string.lyrics_hub_auto_translate),
    AI_HISTORY(R.string.lyrics_translation_history),
    FALLBACK_HISTORY(R.string.lyrics_fallback_history),
    APPLE(R.string.lyrics_hub_apple),
    QQ_LOGIN(R.string.qq_music_name),
    SEARCH(R.string.lyrics_hub_search),
    CACHE(R.string.lyrics_hub_cache),
    AI_CACHE(R.string.lyrics_ai_cache),
    AI_CACHE_DETAIL(R.string.lyrics_hub_translation_field),
    RECENT(R.string.lyrics_hub_recent),
    DETAIL(R.string.lyrics_hub_preview);

    val isCacheList get() = this == CACHE || this == AI_CACHE
    val isAiCache get() = this == AI_CACHE || this == AI_CACHE_DETAIL
}

private data class LyricsRoute(val section: LyricsSection, val depth: Int)

private val knownPlayers = linkedMapOf(
    "com.apple.android.music" to "Apple Music",
    "com.tencent.qqmusic" to "QQ 音乐",
    "com.netease.cloudmusic" to "网易云音乐",
    "com.hihonor.cloudmusic" to "网易云音乐（荣耀版）",
    "com.kugou.android" to "酷狗音乐",
    "com.kugou.android.lite" to "酷狗概念版",
    "cn.kuwo.player" to "酷我音乐",
    "cn.kuwo.kwmusiccar" to "酷我音乐车机版",
    "cn.wenyu.bodian" to "波点音乐",
    "cmccwm.mobilemusic" to "咪咕音乐",
    "com.miui.player" to "小米音乐",
    "com.maxmpz.audioplayer" to "Poweramp",
    "com.salt.music" to "Salt Player",
    "com.luna.music" to "汽水音乐",
    "com.spotify.music" to "Spotify",
    "ink.trantor.coneplayer" to "光锥音乐",
    "ink.trantor.coneplayer.gp" to "ConePlayer (Google Play)",
    "ink.trantor.coneplayer.go" to "ConePlayer GO",
    "com.breezy.music" to "BreezyMusic",
    "cn.toside.music.mobile" to "LX Music",
    "com.lxwalnut.music.mobile" to "LX Music (Walnut)",
)

/** Display name of a lyric source, from its id (`QQ`) or its internal label (`QQ音乐`). */
@Composable
internal fun sourceName(id: String): String {
    val source = LyricsSourceAggregator.SourceId.entries.firstOrNull { it.name == id || it.label == id }
    return when (source) {
        LyricsSourceAggregator.SourceId.QQ -> stringResource(R.string.lyrics_source_qq)
        LyricsSourceAggregator.SourceId.NETEASE -> stringResource(R.string.lyrics_source_netease)
        LyricsSourceAggregator.SourceId.KUGOU -> stringResource(R.string.lyrics_source_kugou)
        LyricsSourceAggregator.SourceId.AMLL_BETA -> LyricsSourceAggregator.SourceId.AMLL.label
        null -> id
        else -> source.label
    }
}

@Composable
internal fun BuiltinLyricsPage(
    modifier: Modifier,
    bottomClearance: Dp,
    appState: TerraMoorApp.State,
    app: TerraMoorApp,
    pageVisible: Boolean,
    section: LyricsSection,
    navigationDepth: Int,
    navigate: (LyricsSection) -> Unit,
    navigateBack: () -> Unit,
    confirmClearCache: Boolean,
    dismissClearCache: () -> Unit,
    cacheQuery: String,
    cacheSearchState: TopAppBarSearchState,
    pageFrame: @Composable (LyricsSection, @Composable () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val haptic = rememberCouiHaptic()
    DisposableEffect(app, pageVisible, section) {
        onDispose { if (pageVisible && section == LyricsSection.HOME) app.finishTuning() }
    }
    val scope = rememberCoroutineScope()
    val snapshotState by BuiltinLyricsEvents.snapshot.collectAsState()
    val snapshot = snapshotState.fields
    val currentDuration = snapshot["durationMs"]?.toLongOrNull()
    val cache by BuiltinLyricsEvents.cache.collectAsState()
    val cachePage by BuiltinLyricsEvents.cachePage.collectAsState()
    var settings by remember { mutableStateOf(BuiltinLyricsConfig.read(context)) }
    val appleLoginStatus = when {
        !settings.appleLoggedIn -> R.string.lyrics_hub_signed_out
        settings.appleStatus == AppleMusicAuth.STATUS_REJECTED -> R.string.lyrics_hub_sign_in_expired
        settings.appleStatus == AppleMusicAuth.STATUS_NO_SUBSCRIPTION -> R.string.lyrics_hub_no_subscription
        else -> R.string.lyrics_hub_signed_in
    }
    val qqLoginStatus = if (settings.qqSessionSaved) R.string.lyrics_hub_signed_in else R.string.lyrics_hub_signed_out
    var query by rememberSaveable { mutableStateOf("") }
    var autoSearch by rememberSaveable { mutableStateOf(false) }
    var resumeSongSearch by rememberSaveable { mutableStateOf(false) }
    val cacheTerm = cacheQuery.trim().take(200)
    var targetTitle by rememberSaveable { mutableStateOf("") }
    var targetArtist by rememberSaveable { mutableStateOf("") }
    var filterSearchDuration by rememberSaveable { mutableStateOf(false) }
    var targetDuration by rememberSaveable { mutableStateOf<Long?>(null) }
    val searchTargetDuration = targetDuration ?: currentDuration?.takeIf {
        snapshot["title"] == targetTitle && snapshot["artist"].orEmpty() == targetArtist
    }
    var searchBusy by remember { mutableStateOf(false) }
    var searchSession by remember { mutableStateOf<LyricsSearchSession?>(null) }
    var selectedResultSource by rememberSaveable { mutableStateOf("") }
    var visibleResultCount by rememberSaveable { mutableStateOf(20) }
    var searchGeneration by remember { mutableStateOf(0) }
    val players by InstalledLyricsPlayers.snapshots.collectAsState()
    val playerRevision by InstalledLyricsPlayers.changes.collectAsState()
    val installed = players.labels
    val apiPlayers = players.apiPlayers
    var extraPackage by rememberSaveable { mutableStateOf("") }
    var customStorefront by rememberSaveable { mutableStateOf(settings.appleCustomStorefront.uppercase()) }
    var playerQuery by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var detailKey by rememberSaveable { mutableStateOf("") }
    var detailTitle by rememberSaveable { mutableStateOf("") }
    var detailArtist by rememberSaveable { mutableStateOf("") }
    var detailDuration by rememberSaveable { mutableStateOf<Long?>(null) }
    var detailOriginal by rememberSaveable { mutableStateOf("") }
    var detailRaw by rememberSaveable { mutableStateOf("") }
    var detailTranslation by rememberSaveable { mutableStateOf("") }
    var detailTtml by rememberSaveable { mutableStateOf("") }
    var detailBase by remember { mutableStateOf("{}") }
    var searchOriginKey by rememberSaveable { mutableStateOf("") }
    var markRequestId by rememberSaveable { mutableStateOf(0L) }
    val markPending = markRequestId != 0L
    val markResult by BuiltinLyricsEvents.noLyricsResult.collectAsState()
    var pending by remember { mutableStateOf(false) }
    var requestGeneration by remember { mutableStateOf(0) }
    var aiCacheRequestId by remember { mutableStateOf(0L) }
    var handledRevision by remember { mutableStateOf(cache.revision) }
    val failedMessage = stringResource(R.string.lyrics_hub_failed)
    val noMatchingLyricsMessage = stringResource(R.string.lyrics_hub_matching_lyrics_unavailable)
    var bindFallbackSource by remember { mutableStateOf<String?>(null) }
    val doneMessage = stringResource(R.string.lyrics_hub_done)
    val markFailedMessage = stringResource(R.string.lyrics_mark_no_lyrics_failed)
    val markModuleMessage = stringResource(R.string.lyrics_mark_no_lyrics_module)
    val pageState = rememberSaveableStateHolder()

    fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun reloadSettings() { settings = BuiltinLyricsConfig.read(context) }
    fun request(operation: String, key: String = "", payload: String? = null, offset: Int = 0,
                title: String = "", artist: String = "", durationMs: Long? = null) {
        pending = true
        requestGeneration++
        val ai = section.isAiCache
        aiCacheRequestId = if (ai) android.os.SystemClock.elapsedRealtimeNanos() else 0L
        BuiltinLyricsEvents.cacheRequest(context, operation, key, payload, offset, title, artist, durationMs,
            requestId = aiCacheRequestId, ai = ai)
    }
    fun openSearch(title: String, artist: String, durationMs: Long? = null, submitImmediately: Boolean = false,
                   filterDuration: Boolean = false, originKey: String = "") {
        searchGeneration++
        markRequestId = 0L
        if (!resumeSongSearch) searchSession?.cancel()
        searchSession = null
        searchBusy = false
        targetTitle = title
        targetArtist = artist
        targetDuration = durationMs
        searchOriginKey = originKey
        filterSearchDuration = filterDuration
        query = listOf(title, artist).filter(String::isNotBlank).joinToString(" ")
        selectedResultSource = ""
        visibleResultCount = 20
        resumeSongSearch = submitImmediately
        autoSearch = submitImmediately
        navigate(LyricsSection.SEARCH)
    }
    fun searchRecentTrack(row: UniversalLyricHistory.Entry) =
        openSearch(row.title, row.artist, row.durationMs, submitImmediately = true, filterDuration = true)

    LaunchedEffect(Unit) {
        BuiltinLyricsEvents.requestSnapshot(context)
        AppleMusicTokenRefresher.refreshIfNeeded(context)
    }
    LaunchedEffect(snapshot["amAuthStatus"]) { reloadSettings() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) reloadSettings() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val routeTransition = updateTransition(LyricsRoute(section, navigationDepth), label = "Lyrics navigation")
    LaunchedEffect(section) {
        if (section != LyricsSection.SEARCH) {
            searchGeneration++
            // Keep the outgoing search list mounted with its results until it has slid away.
            snapshotFlow { routeTransition.currentState == routeTransition.targetState }.first { it }
            if (!resumeSongSearch) searchSession?.cancel()
            searchSession = null
            searchBusy = false
        }
    }
    LaunchedEffect(section, playerRevision) {
        if (section == LyricsSection.PLAYERS) InstalledLyricsPlayers.refresh(context)
    }
    LaunchedEffect(section, cacheTerm) {
        if (section.isCacheList) {
            if (cacheTerm.isNotEmpty()) delay(250)
            BuiltinLyricsEvents.requestCachePage(context, cacheTerm, ai = section.isAiCache)
        }
    }
    LaunchedEffect(cachePage.requestId, cachePage.loading) {
        if (cachePage.loading) {
            val id = cachePage.requestId
            delay(8_000)
            BuiltinLyricsEvents.expireCachePage(id)
        }
    }
    LaunchedEffect(requestGeneration, pending) {
        if (pending) {
            delay(8_000)
            if (pending) {
                pending = false
                aiCacheRequestId = 0L
                bindFallbackSource = null
                notify(failedMessage)
            }
        }
    }
    LaunchedEffect(markRequestId) {
        if (markRequestId != 0L) {
            delay(8_000)
            markRequestId = 0L
            notify(markModuleMessage)
        }
    }
    LaunchedEffect(markResult, markRequestId) {
        val result = markResult ?: return@LaunchedEffect
        if (markRequestId == 0L || result.requestId != markRequestId) return@LaunchedEffect
        markRequestId = 0L
        if (!result.success) {
            notify(markFailedMessage)
        } else if (section == LyricsSection.SEARCH) {
            if (searchOriginKey.isNotEmpty()) {
                detailBase = result.payload.orEmpty()
                detailKey = result.key
                detailOriginal = ""
                detailRaw = ""
                detailTranslation = ""
                detailTtml = ""
                editing = false
            }
            navigateBack()
        }
    }
    LaunchedEffect(cache.revision) {
        if (cache.revision <= handledRevision) return@LaunchedEffect
        handledRevision = cache.revision
        if (cache.ai) {
            if (aiCacheRequestId == 0L || aiCacheRequestId != cache.requestId) return@LaunchedEffect
            aiCacheRequestId = 0L
            if (!section.isAiCache) {
                pending = false
                return@LaunchedEffect
            }
        } else if (aiCacheRequestId != 0L) {
            return@LaunchedEffect
        }
        pending = false
        when (cache.operation) {
            "get", "find" -> {
                val value = cache.payload?.let { runCatching { JSONObject(it) }.getOrNull() }
                if ((!cache.success || value == null) && cache.operation == "find" && targetTitle.isNotBlank()) {
                    openSearch(targetTitle, targetArtist, searchTargetDuration, filterDuration = filterSearchDuration)
                } else if (!cache.success || value == null) notify(failedMessage) else {
                    detailBase = value.toString()
                    detailKey = cache.key
                    detailTitle = value.optString("songName")
                    detailArtist = value.optString("artist")
                    detailDuration = value.optLong("durationMs").takeIf { it > 0L }
                    detailOriginal = value.optString("lyric")
                    detailRaw = value.optString("rawLyric")
                    detailTranslation = value.optString("translationLyric").ifBlank { value.optString("transLyric") }
                    detailTtml = value.optString("ttml")
                    editing = false
                    navigate(if (cache.ai) LyricsSection.AI_CACHE_DETAIL else LyricsSection.DETAIL)
                }
            }
            "save", "delete", "clear" -> {
                notify(if (cache.success) doneMessage else failedMessage)
                if (cache.success) {
                    val listSection = if (cache.ai) LyricsSection.AI_CACHE else LyricsSection.CACHE
                    if (cache.ai && section == LyricsSection.AI_CACHE_DETAIL) navigateBack()
                    else if (section != listSection) navigate(listSection)
                    else BuiltinLyricsEvents.requestCachePage(context, cacheTerm, ai = cache.ai)
                }
            }
            "bind" -> {
                val source = bindFallbackSource
                bindFallbackSource = null
                notify(when {
                    !cache.success -> failedMessage
                    source != null -> context.getString(R.string.lyrics_hub_matching_lyrics_used, source)
                    else -> doneMessage
                })
            }
        }
    }
    routeTransition.AnimatedContent(
        modifier = modifier.fillMaxSize().clipToBounds(),
        contentKey = { it.section },
        transitionSpec = {
            val direction = if (targetState.depth >= initialState.depth) 1 else -1
            val incoming = slideInHorizontally(tween(280)) { direction * it }
            val outgoing = slideOutHorizontally(tween(280)) { -direction * it }
            (incoming togetherWith outgoing).using(null)
        },
    ) { route ->
    pageState.SaveableStateProvider(route.section.name) {
    pageFrame(route.section) {
    if (route.section.isCacheList) {
        val ai = route.section.isAiCache
        var unfilteredPage by remember { mutableStateOf<BuiltinLyricsEvents.CachePage?>(null) }
        LaunchedEffect(cachePage) {
            if (cachePage.ai == ai && cachePage.query.isEmpty()) unfilteredPage = cachePage
        }
        val currentPage = cachePage.takeIf { it.ai == ai && it.query == cacheTerm }
        val totalCached = snapshot["cachedSongs"]?.toIntOrNull()?.takeUnless { ai }
            ?: unfilteredPage?.total ?: 0
        if (confirmClearCache) {
            val dismiss = dismissClearCache
            SettingsDialog(
                onDismissRequest = dismiss, destructive = true,
                title = stringResource(R.string.lyrics_hub_clear_cache),
                message = stringResource(if (ai) R.string.lyrics_ai_cache_clear_message else R.string.lyrics_hub_clear_cache_message),
                dismissAction = DialogButtonBarAction(stringResource(android.R.string.cancel), onClick = dismiss),
                confirmAction = DialogButtonBarAction(stringResource(R.string.lyrics_hub_delete), enabled = !pending, onClick = {
                    dismiss()
                    request("clear")
                }),
            )
        }
        val pageListState = rememberLazyListState()
        val resultsListState = rememberLazyListState()
        val searching = cacheSearchState.isResultsVisible
        fun listContent(page: BuiltinLyricsEvents.CachePage?, searching: Boolean): androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
            item(key = "cache-count") {
                SettingSummary(stringResource(R.string.lyrics_cache_count, if (searching) page?.total ?: 0 else totalCached),
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
            }
            if (page != null) {
                itemsIndexed(page.rows, key = { _, row -> "cache-row:${row.key}" }) { index, row ->
                    val top = if (index == 0) 24.dp else 0.dp
                    val bottom = if (index == page.rows.lastIndex) 24.dp else 0.dp
                    Card(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)),
                        cornerRadius = 0.dp, insideMargin = PaddingValues(0.dp),
                        colors = CardDefaults.defaultColors(color = COUITheme.colorScheme.cardBackground),
                    ) {
                        if (index > 0) HubDivider()
                        SwipeActionItem(
                            actions = listOf(SwipeAction(label = stringResource(R.string.lyrics_hub_delete))),
                            enabled = !pending,
                            onActionClick = { if (!pending) request("delete", row.key) },
                        ) {
                            HubNavigation(row.title, row.artist.takeIf(String::isNotBlank), enabled = !pending,
                                startAction = { HubTrackCover(row.title, row.artist) },
                                trailingContent = {
                                    if (ai) TranslationLanguageTag(row.translationLanguageTag)
                                    else LyricSourceTags(row.source)
                                }) { request("get", row.key) }
                        }
                    }
                }
                item(key = "cache-footer") {
                    Column(Modifier.padding(top = 8.dp)) {
                        when {
                            page.failed -> HubRow(stringResource(R.string.lyrics_cache_retry), enabled = !pending) {
                                BuiltinLyricsEvents.requestCachePage(context, cacheTerm, append = page.rows.isNotEmpty(), ai = ai)
                            }
                            page.requestId != 0L && !page.loading && page.rows.isEmpty() ->
                                SettingSummary(stringResource(if (page.query.isEmpty()) R.string.lyrics_hub_empty else R.string.lyrics_cache_no_matches))
                            page.rows.size < page.total -> HubRow(stringResource(R.string.lyrics_hub_load_more),
                                enabled = !pending && !page.loading) {
                                BuiltinLyricsEvents.requestCachePage(context, cacheTerm, append = true, ai = ai)
                            }
                        }
                    }
                }
            }
        }
        val listPadding = PaddingValues(start = 16.dp, end = 16.dp,
            top = LocalSettingsTopClearance.current.calculateTopPadding() + 12.dp,
            bottom = 12.dp + bottomClearance)
        Box(Modifier.fillMaxSize()) {
            if (cacheSearchState.isContentVisible) LazyColumn(
                modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical()
                    .topAppBarSearchContent(cacheSearchState),
                state = pageListState, contentPadding = listPadding,
                content = listContent(unfilteredPage, false),
            )
            if (searching) LazyColumn(
                modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical()
                    .topAppBarSearchResults(cacheSearchState),
                state = resultsListState, contentPadding = listPadding, content = listContent(currentPage, true),
            )
        }
    } else if (route.section == LyricsSection.AI_HISTORY || route.section == LyricsSection.FALLBACK_HISTORY) {
        LyricsHistoryPage(route.section == LyricsSection.AI_HISTORY, bottomClearance, snapshot["lyricsHistoryRevision"])
    } else SettingsList(Modifier.fillMaxSize(), bottomClearance) {
        when (route.section) {
            LyricsSection.HOME -> {
                SettingsGroup(stringResource(R.string.lyrics_hub_current)) {
                    val title = snapshot["title"].orEmpty().takeUnless { it.isBlank() || it == "(missing)" }
                    val artist = snapshot["artist"].orEmpty().takeUnless { it.isBlank() || it == "(missing)" }
                    BasicComponent(
                        title = title ?: stringResource(R.string.lyrics_hub_no_track), summary = artist,
                        startAction = { HubTrackCover(title.orEmpty(), artist.orEmpty(), 56.dp) },
                        endActions = { if (title != null) SongDurationTag(currentDuration) },
                    )
                    HubDivider()
                    TuningDropdown(
                        title = stringResource(R.string.lyrics_hub_mode),
                        items = LyricsProviderMode.entries.map { mode -> stringResource(mode.title) },
                        selectedIndex = settings.providerMode.ordinal,
                        itemEnabled = { LyricsProviderMode.entries[it].selectable },
                    ) { index ->
                        BuiltinLyricsConfig.setProviderMode(context, LyricsProviderMode.entries[index])
                        reloadSettings()
                    }
                    UnisonCredits(snapshot["sourceUrl"], snapshot["creditName"], snapshot["creditUrl"])
                    if (settings.providerMode == LyricsProviderMode.SUPER_LYRIC) {
                        HubDivider()
                        SuperLyricStatus(snapshot["superLyricConnection"]) { notify(failedMessage) }
                    }
                    if (settings.providerMode == LyricsProviderMode.LYRICON) {
                        HubDivider()
                        HubNavigation(stringResource(R.string.lyricon_config)) { navigate(LyricsSection.LYRICON) }
                    }
                    HubDivider()
                    HubNavigation(stringResource(R.string.lyrics_hub_sources)) { navigate(LyricsSection.SOURCES) }
                    if (settings.providerMode != LyricsProviderMode.BUILTIN) {
                        HubDivider()
                        TactileSwitchPreference(
                            checked = settings.externalNetworkFallback,
                            onCheckedChange = { enabled ->
                                BuiltinLyricsConfig.setBoolean(context, UniversalSettingsConstants.KEY_EXTERNAL_NETWORK_FALLBACK, enabled)
                                reloadSettings()
                            },
                            title = stringResource(R.string.lyrics_external_network_fallback),
                            enabled = true,
                        )
                        ExpandableGroupContent(expanded = settings.externalNetworkFallback) {
                            Column {
                                HubDivider()
                                HubNavigation(stringResource(R.string.lyrics_fallback_history)) {
                                    navigate(LyricsSection.FALLBACK_HISTORY)
                                }
                            }
                        }
                    }
                }
                if (settings.providerMode == LyricsProviderMode.BUILTIN) {
                    val allHistory = remember(snapshot) { UniversalLyricHistory.load(context) }
                    val history = allHistory.take(3)
                    SettingsGroup(stringResource(R.string.lyrics_hub_recent)) {
                        if (history.isEmpty()) BasicComponent(title = stringResource(R.string.lyrics_hub_empty))
                        history.forEachIndexed { index, row ->
                            if (index > 0) HubDivider()
                            HubNavigation(row.title, row.artist.takeIf(String::isNotBlank),
                                startAction = { HubTrackCover(row.title, row.artist) },
                                trailingContent = { LyricSourceTags(row.source) }) {
                                searchRecentTrack(row)
                            }
                        }
                        if (allHistory.size > 3) {
                            HubDivider()
                            HubNavigation(stringResource(R.string.lyrics_hub_view_all)) { navigate(LyricsSection.RECENT) }
                        }
                    }
                }
                SettingsGroup(stringResource(R.string.lyrics_hub_manage)) {
                    if (settings.providerMode == LyricsProviderMode.BUILTIN) {
                        HubNavigation(stringResource(R.string.lyrics_hub_search)) {
                            openSearch(snapshot["title"].orEmpty().takeUnless { it == "(missing)" }.orEmpty(),
                                snapshot["artist"].orEmpty().takeUnless { it == "(missing)" }.orEmpty(), currentDuration)
                        }
                        HubDivider()
                        HubNavigation(stringResource(R.string.lyrics_hub_cache)) { navigate(LyricsSection.CACHE) }
                        HubDivider()
                        HubNavigation(stringResource(R.string.lyrics_hub_players)) { navigate(LyricsSection.PLAYERS) }
                        HubDivider()
                        HubNavigation(
                            stringResource(R.string.lyrics_hub_apple),
                            trailingContent = { AccountStatusTag(appleLoginStatus) },
                        ) { reloadSettings(); navigate(LyricsSection.APPLE) }
                        HubDivider()
                        HubNavigation(
                            stringResource(R.string.qq_music_name),
                            trailingContent = { AccountStatusTag(qqLoginStatus) },
                        ) { navigate(LyricsSection.QQ_LOGIN) }
                        HubDivider()
                    }
                    val option = CapsuleTuning.LYRIC_DELAY
                    val ready = appState.connection == TerraMoorApp.Connection.READY
                    val delay = appState.settings[option].coerceIn(option.range)
                    TuningSlider(option, R.string.lyric_delay, R.string.lyric_delay_value, delay, option.range, ready,
                        onChange = { next ->
                            if (next != delay) {
                                app.previewTuning(option, next)
                                haptic(CouiHapticEffect.Strength)
                            }
                        },
                        onFinish = app::finishTuning,
                        canReset = ready,
                        showReset = delay != option.default,
                        onReset = { haptic(CouiHapticEffect.Strength); app.reset(option) },
                    )
                }
                SettingsGroup(stringResource(R.string.lyrics_hub_settings)) {
                    HubNavigation(
                        stringResource(R.string.lyrics_hub_auto_translate),
                        stringResource(R.string.lyrics_hub_auto_translate_description),
                    ) { navigate(LyricsSection.AI_TRANSLATION) }
                }
            }
            LyricsSection.LYRICON -> LyriconConfigPage(onCatalog = { navigate(LyricsSection.LYRICON_CATALOG) })
            LyricsSection.LYRICON_CATALOG -> LyriconConfigPage(showCatalog = true)
            LyricsSection.PLAYERS -> {
                SettingSummary(stringResource(R.string.lyrics_hub_scope_hint))
                HubSearchField(playerQuery, { playerQuery = it }, stringResource(R.string.lyrics_hub_find_player))
                SettingsGroup(null) {
                    val matching = if (playerQuery.isBlank()) emptyList() else installed.filter {
                        it.key.contains(playerQuery, ignoreCase = true) || it.value.contains(playerQuery, ignoreCase = true)
                    }.keys.toList()
                    val visible = (knownPlayers.keys.filter { it in installed } + apiPlayers +
                        settings.players.filter { it !in knownPlayers } + matching).distinct()
                    visible.forEachIndexed { index, pkg ->
                        if (index > 0) HubDivider()
                        TactileSwitchPreference(
                            checked = pkg in settings.players,
                            onCheckedChange = { enabled ->
                                val next = if (enabled) settings.players + pkg else settings.players - pkg
                                settings = settings.copy(players = next)
                                BuiltinLyricsConfig.setPlayers(context, next)
                            },
                            title = knownPlayers[pkg] ?: installed[pkg] ?: pkg,
                            enabled = true,
                            summary = pkg,
                            startAction = {
                                val icon by produceState(players.cachedIcon(pkg), pkg, players) {
                                    value = players.icon(context, pkg)
                                }
                                HubCover(icon, 36.dp)
                            },
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingSummary(stringResource(R.string.lyrics_hub_add_player), Modifier.padding(horizontal = 12.dp))
                    InputView(
                        value = extraPackage,
                        onValueChange = { extraPackage = it },
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.lyrics_hub_package_hint),
                        label = stringResource(R.string.lyrics_hub_package_example),
                        showClearButton = true,
                    )
                    HubPrimaryButton(
                        label = stringResource(R.string.lyrics_hub_add),
                        enabled = extraPackage.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        small = false,
                    ) {
                        val pkg = extraPackage.trim()
                        if (pkg in installed) {
                            settings = settings.copy(players = settings.players + pkg)
                            BuiltinLyricsConfig.setPlayers(context, settings.players)
                            extraPackage = ""
                        } else notify(failedMessage)
                    }
                }
            }
            LyricsSection.SOURCES -> {
                LyricsSourceOrderPage(settings.sources, LyricsSourceConfigStore.ALL) { next ->
                    settings = settings.copy(sources = next)
                    BuiltinLyricsConfig.setSources(context, next)
                }
            }
            LyricsSection.AI_TRANSLATION -> {
                AiLyricsSettings(
                    context, onChange = ::reloadSettings, onOpenCache = { navigate(LyricsSection.AI_CACHE) },
                    onOpenHistory = { navigate(LyricsSection.AI_HISTORY) },
                ) {
                    val langCodes = listOf(
                        "auto",
                        "en",
                        "zh-CN",
                        "zh-TW",
                        "es",
                        "hi",
                        "fr",
                        "pt",
                        "de",
                        "ja",
                        "ru",
                        "ko",
                        "it",
                        "nl",
                        "tr",
                        "vi",
                        "th",
                        "id",
                        "ms",
                        "pl",
                    )
                    val langLabels = listOf(
                        "English",
                        "简体中文",
                        "繁體中文",
                        "Español",
                        "हिन्दी",
                        "Français",
                        "Português",
                        "Deutsch",
                        "日本語",
                        "Русский",
                        "한국어",
                        "Italiano",
                        "Nederlands",
                        "Türkçe",
                        "Tiếng Việt",
                        "ภาษาไทย",
                        "Bahasa Indonesia",
                        "Bahasa Melayu",
                        "Polski",
                    )
                    val selectedIndex = langCodes.indexOf(settings.autoTranslateLang).coerceAtLeast(0)
                    TuningDropdown(
                        title = stringResource(R.string.lyrics_hub_auto_translate_lang),
                        items = listOf(stringResource(R.string.lyrics_hub_auto_translate_lang_system)) + langLabels,
                        selectedIndex = selectedIndex,
                        enabled = true,
                        onSelectedIndexChange = {
                            BuiltinLyricsConfig.setAutoTranslateLang(context, langCodes[it])
                            reloadSettings()
                        },
                    )
                }
            }
            LyricsSection.QQ_LOGIN -> SettingsGroup(null) {
                HubNavigation(
                    stringResource(if (settings.qqSessionSaved) R.string.lyrics_hub_relogin else R.string.lyrics_hub_login_action),
                    summary = if (settings.qqSessionSaved) null else stringResource(R.string.qq_music_login_description),
                    trailingContent = { AccountStatusTag(qqLoginStatus) },
                ) {
                    context.startActivity(Intent(context, QQMusicLoginActivity::class.java))
                }
                if (settings.qqSessionSaved) {
                    HubDivider()
                    HubRow(stringResource(R.string.lyrics_hub_sign_out)) {
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { QQMusicLoginStore.save(context, null) }
                            if (saved) QQMusicWebLogin.clear()
                            else notify(context.getString(R.string.qq_music_login_save_failed))
                            reloadSettings()
                        }
                    }
                }
            }
            LyricsSection.APPLE -> SettingsGroup(null) {
                TactileSwitchPreference(settings.officialAppleMusic, { BuiltinLyricsConfig.setOfficialAppleMusic(context, it); reloadSettings() }, stringResource(R.string.lyrics_hub_official), true,
                    summary = stringResource(R.string.lyrics_hub_official_description))
                HubDivider()
                BasicComponent(title = stringResource(R.string.lyrics_hub_apple_account),
                    endActions = {
                        AccountStatusTag(appleLoginStatus)
                        HubButton(stringResource(if (settings.appleLoggedIn) R.string.lyrics_hub_relogin else R.string.lyrics_hub_login_action)) {
                            context.startActivity(Intent(context, AppleMusicLoginActivity::class.java))
                        }
                    })
                if (settings.appleLoggedIn) {
                    HubDivider()
                    HubRow(stringResource(R.string.lyrics_hub_sign_out)) {
                        AppleMusicWebToken.clearCookies()
                        io.github.andrealtb.coloroslyrics.provider.universal.UniversalFeaturePrefs.updateAppleMusic(context) {
                            it.copy(mediaUserToken = "", accountStorefront = "", storefrontLanguages = emptyList(), status = AppleMusicAuth.STATUS_MISSING)
                        }
                        reloadSettings()
                    }
                }
                HubDivider()
                val storefronts = (listOf("") + AppleMusicAuth.STOREFRONTS + settings.applePresetStorefront).distinct()
                TuningDropdown(
                    title = stringResource(R.string.lyrics_hub_storefront),
                    items = listOf(stringResource(R.string.lyrics_hub_storefront_auto)) + storefronts.drop(1).map(String::uppercase),
                    selectedIndex = storefronts.indexOf(settings.applePresetStorefront).coerceAtLeast(0),
                    enabled = settings.appleCustomStorefront.isEmpty(),
                    onSelectedIndexChange = { index ->
                        BuiltinLyricsConfig.setAppleRegion(context, storefronts[index], "")
                        reloadSettings()
                    },
                )
                HubDivider()
                TextField(
                    value = customStorefront,
                    onValueChange = { input ->
                        customStorefront = input.filter { it in 'A'..'Z' || it in 'a'..'z' }.take(2)
                        if (customStorefront.length != 1) {
                            BuiltinLyricsConfig.setAppleRegion(context, settings.applePresetStorefront, customStorefront)
                            reloadSettings()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    backgroundMode = TextFieldMode.Rectangle,
                    label = stringResource(R.string.lyrics_hub_storefront_custom),
                    useLabelAsPlaceholder = false,
                    showClearButton = true,
                    singleLine = true,
                )
            }
            LyricsSection.SEARCH -> {
                val focus = LocalFocusManager.current
                val selectedSources = manualSearchSources(settings.sources)
                val session = searchSession
                val progress = session?.progress?.collectAsState()?.value ?: LyricsSearchProgress()
                val results = progress.candidates.filter { progress.inspections[it.inspectionKey()] != CandidateLyricsResult.NoLyrics }
                fun startSearch(refresh: Boolean) {
                    if (!searchBusy && query.isNotBlank() && selectedSources.isNotEmpty()) {
                        focus.clearFocus()
                        val term = query.trim()
                        searchGeneration++
                        val requestId = searchGeneration
                        selectedResultSource = ""
                        visibleResultCount = 20
                        val durationFilter = searchTargetDuration.takeIf { filterSearchDuration }
                        val songQuery = listOf(targetTitle, targetArtist).filter(String::isNotBlank).joinToString(" ")
                        val titleHint = targetTitle.takeIf { it.isNotBlank() && term.equals(songQuery, ignoreCase = true) }
                        val target = LyricsSearchTarget(targetTitle.trim(), targetArtist.trim(),
                            durationFilter?.takeIf { it > 0L }, selectedSources, UniversalFeatureConfig.TTML_FIRST,
                            settings.qqLoginRevision.takeIf { SourceId.QQ in selectedSources } ?: 0L)
                        val application = context.applicationContext
                        fun newSession(owner: CoroutineScope) = LyricsSearchSession(term, owner,
                            search = { publish ->
                                withContext(Dispatchers.IO) { UniversalAppNetwork.initialize(application) }
                                collectManualCandidates(target.sources, search = { source ->
                                    withContext(Dispatchers.IO) {
                                        val qqTrace = mutableListOf<String>()
                                        val rows = LyricsSourceAggregator.shared.searchCandidates(
                                            source, term, titleHint, qqTrace = { qqTrace += it },
                                        ) { keepCandidateForDuration(target.durationMs, it.durationMs) }
                                        qqTrace.chunked(3).forEach { attempts ->
                                            app.diagnostics.note("[lyrics/qq-search] request=$requestId durationFilter=${target.durationMs != null} " +
                                                "rows=${rows.size} " + attempts.joinToString(" | "))
                                        }
                                        rows
                                    }
                                }, onUpdate = publish)
                            },
                            inspect = { row ->
                                withContext(SongLyricsSearches.inspectionDispatcher) {
                                    val result = LyricsSourceAggregator.shared.inspectCandidate(row, target.ttmlFirst)
                                    if (row.source == SourceId.QQ.label && result == CandidateLyricsResult.NoLyrics) {
                                        app.diagnostics.note("[lyrics/qq-search] request=$requestId candidate removed by timeline check")
                                    }
                                    result
                                }
                            },
                        )
                        searchSession = if (resumeSongSearch) {
                            SongLyricsSearches.cache.open(target, refresh) { newSession(SongLyricsSearches.scope) }
                        } else {
                            session?.cancel()
                            newSession(scope)
                        }
                        query = checkNotNull(searchSession).query
                    }
                }
                LaunchedEffect(section, autoSearch, session, selectedSources) {
                    val reconnect = resumeSongSearch && session == null
                    if (section == LyricsSection.SEARCH && (autoSearch || reconnect) &&
                        query.isNotBlank() && selectedSources.isNotEmpty()) {
                        autoSearch = false
                        startSearch(refresh = false)
                    }
                }
                LaunchedEffect(section, session, progress.failed) {
                    if (section == LyricsSection.SEARCH && progress.failed) notify(failedMessage)
                }
                if (targetTitle.isNotBlank()) SettingsGroup(stringResource(R.string.lyrics_hub_current)) {
                    BasicComponent(title = targetTitle, summary = targetArtist,
                        startAction = { HubTrackCover(targetTitle, targetArtist, 48.dp) },
                        endActions = { SongDurationTag(searchTargetDuration) })
                }
                HubSearchField(
                    value = query,
                    onChange = { query = it },
                    hint = stringResource(R.string.lyrics_hub_search_hint),
                    onSearch = { if (!markPending) startSearch(refresh = true) },
                    flushEdges = true,
                )
                val resultSources = results.mapNotNull { it.source.trim().takeIf(String::isNotBlank) }
                    .distinct()
                val filteredResults = results.filter { selectedResultSource.isBlank() || it.source.trim() == selectedResultSource }
                if (results.isNotEmpty() || (progress.searched && targetTitle.isNotBlank())) {
                    SearchRecognitionBar(
                        count = filteredResults.size,
                        recognizing = progress.recognizing,
                        enabled = !markPending && !pending && !searchBusy && !progress.searching && targetTitle.isNotBlank(),
                        onConfirmNoLyrics = {
                            if (markRequestId == 0L && !pending && targetTitle.isNotBlank()) {
                                val id = android.os.SystemClock.elapsedRealtimeNanos()
                                markRequestId = id
                                runCatching {
                                    BuiltinLyricsEvents.cacheRequest(context, "mark-no-lyrics", key = searchOriginKey,
                                        title = targetTitle, artist = targetArtist, durationMs = searchTargetDuration, requestId = id)
                                }.onFailure {
                                    markRequestId = 0L
                                    notify(markModuleMessage)
                                }
                            }
                        },
                    )
                }
                if (resultSources.isNotEmpty()) {
                    SearchSourceChipTabs(
                        sources = resultSources,
                        selected = selectedResultSource,
                        onSelected = {
                            selectedResultSource = it
                            visibleResultCount = 20
                        },
                    )
                }
                if (searchBusy || progress.searching) SettingSummary(stringResource(R.string.lyrics_hub_searching))
                if (selectedSources.isEmpty()) {
                    SettingsGroup(null) {
                        HubNavigation(stringResource(R.string.lyrics_hub_no_sources),
                            stringResource(R.string.lyrics_hub_choose_sources)) { navigate(LyricsSection.SOURCES) }
                    }
                }
                if (filteredResults.isNotEmpty()) SettingsGroup(null) {
                    filteredResults.take(visibleResultCount).forEachIndexed { index, row ->
                        if (index > 0) HubDivider()
                        HubRow(
                            title = row.title,
                            summary = listOf(row.artist, row.album, row.formatHint)
                                .filter(String::isNotBlank).joinToString(" · "),
                            enabled = !markPending && !pending && !searchBusy,
                            endActions = {
                                SearchResultTags(
                                    row,
                                    searchTargetDuration,
                                    noLyric = progress.inspections[row.inspectionKey()] == CandidateLyricsResult.NoLyrics,
                                    wordTimed = row.inspectionKey() in progress.wordTimed,
                                )
                            },
                            startAction = {
                                val cover = androidx.compose.runtime.key(row.source, row.id, row.coverUrl) {
                                    produceState<android.graphics.Bitmap?>(null) {
                                        value = withContext(Dispatchers.IO) { BuiltinLyricsEvents.cover(context, row.title, row.artist) }
                                            ?: SearchResultArtwork.load(row.coverUrl)?.also { bitmap ->
                                                withContext(Dispatchers.IO) {
                                                    runCatching { BuiltinLyricsEvents.saveSearchCover(context, row.title, row.artist, bitmap) }
                                                }
                                            }
                                    }.value
                                }
                                HubCover(cover)
                            },
                        ) {
                            if (session == null || searchBusy) return@HubRow
                            searchBusy = true
                            val title = targetTitle.ifBlank { row.title }
                            val artist = targetArtist.ifBlank { row.artist }
                            val preferTtml = UniversalFeatureConfig.TTML_FIRST
                            val generation = searchGeneration
                            val duration = if (targetTitle.isBlank()) row.durationMs else searchTargetDuration
                            scope.launch {
                                try {
                                    suspend fun existingInspection(candidate: SearchCandidate): CandidateLyricsResult? {
                                        return session.progress.value.inspections[candidate.inspectionKey()]
                                    }
                                    val previous = existingInspection(row)
                                    if (generation != searchGeneration) return@launch
                                    val inspection = previous?.takeUnless { it == CandidateLyricsResult.Unconfirmed }
                                        ?: withContext(Dispatchers.IO) {
                                            LyricsSourceAggregator.shared.inspectCandidate(row, preferTtml)
                                        }
                                    if (generation != searchGeneration) return@launch
                                    session.record(row, inspection)
                                    val fallback = if (inspection is CandidateLyricsResult.Found) null else {
                                        findManualLyricsFallback(row, session.progress.value.candidates, selectedSources,
                                            known = ::existingInspection,
                                            inspect = { candidate ->
                                                withContext(SongLyricsSearches.inspectionDispatcher) {
                                                    LyricsSourceAggregator.shared.inspectCandidate(candidate, preferTtml)
                                                }.also { session.record(candidate, it) }
                                            })
                                    }
                                    if (generation != searchGeneration) return@launch
                                    val resolved = inspection as? CandidateLyricsResult.Found ?: fallback?.second
                                    if (resolved == null) {
                                        notify(noMatchingLyricsMessage)
                                    } else {
                                        bindFallbackSource = fallback?.first?.source
                                        pending = true
                                        requestGeneration++
                                        BuiltinLyricsEvents.bindManual(context, title, artist, resolved.lyric, duration)
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    if (generation == searchGeneration) notify(failedMessage)
                                } finally {
                                    if (generation == searchGeneration) searchBusy = false
                                }
                            }
                        }
                    }
                    if (filteredResults.size > visibleResultCount) {
                        HubRow(stringResource(R.string.lyrics_hub_load_more)) { visibleResultCount += 20 }
                    }
                } else if (progress.searched && !progress.recognizing && !searchBusy) SettingSummary(stringResource(R.string.lyrics_hub_search_no_results))
            }
            LyricsSection.CACHE, LyricsSection.AI_CACHE, LyricsSection.AI_HISTORY, LyricsSection.FALLBACK_HISTORY -> Unit
            LyricsSection.RECENT -> {
                val history = remember(snapshot) { UniversalLyricHistory.load(context) }
                if (history.isEmpty()) SettingSummary(stringResource(R.string.lyrics_hub_empty))
                else SettingsGroup(null) {
                    history.forEachIndexed { index, row ->
                        if (index > 0) HubDivider()
                        HubNavigation(
                            title = row.title,
                            summary = row.artist.takeIf(String::isNotBlank),
                            trailingContent = { LyricSourceTags(row.source) },
                            enabled = !pending,
                            startAction = { HubTrackCover(row.title, row.artist) },
                        ) { searchRecentTrack(row) }
                    }
                }
            }
            LyricsSection.AI_CACHE_DETAIL -> {
                val metadata = remember(detailBase) { runCatching { JSONObject(detailBase) }.getOrNull() }
                SettingsGroup(null) {
                    BasicComponent(title = detailTitle, summary = detailArtist.takeIf(String::isNotBlank),
                        endActions = { TranslationLanguageTag(metadata?.optString("translationLanguageTag").orEmpty()) })
                    HubDivider()
                    HubRow(stringResource(R.string.lyrics_hub_delete), enabled = !pending) { request("delete", detailKey) }
                }
                SettingsPreferenceGroup(null) {
                    item { BasicComponent(title = stringResource(R.string.lyrics_ai_details_model), summary = metadata?.optString("aiModel").orEmpty().ifBlank { stringResource(R.string.lyrics_ai_details_unknown) }) }
                    item { BasicComponent(title = stringResource(R.string.lyrics_ai_details_url), summary = metadata?.optString("aiBaseUrl").orEmpty().ifBlank { stringResource(R.string.lyrics_ai_details_unknown) }) }
                    item { BasicComponent(title = stringResource(R.string.lyrics_ai_details_duration), summary = metadata?.takeIf { it.has("aiDurationMs") }?.let { stringResource(R.string.lyrics_ai_details_seconds, it.optLong("aiDurationMs") / 1000f) } ?: stringResource(R.string.lyrics_ai_details_unknown)) }
                }
                SettingsGroup(stringResource(R.string.lyrics_hub_translation_field)) {
                    Text(detailTranslation, Modifier.padding(16.dp),
                        color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM)
                }
                if (detailOriginal.isNotBlank()) SettingsGroup(stringResource(R.string.lyrics_hub_original)) {
                    Text(detailOriginal, Modifier.padding(16.dp),
                        color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM)
                }
            }
            LyricsSection.DETAIL -> {
                SettingsGroup(null) {
                    val noLyrics = remember(detailBase) { NoLyricPolicy.isUserConfirmed(detailBase) }
                    BasicComponent(title = detailTitle, summary = detailArtist,
                        endActions = {
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SongDurationTag(detailDuration)
                                if (noLyrics) NoLyricsTag()
                            }
                        })
                    HubDivider()
                    if (editing) {
                        HubField(detailOriginal, { detailOriginal = it }, stringResource(R.string.lyrics_hub_original), multiline = true)
                        HubField(detailRaw, { detailRaw = it }, stringResource(R.string.lyrics_hub_raw_field), multiline = true)
                        HubField(detailTranslation, { detailTranslation = it }, stringResource(R.string.lyrics_hub_translation_field), multiline = true)
                        HubField(detailTtml, { detailTtml = it }, stringResource(R.string.lyrics_hub_ttml_field), multiline = true)
                        HubRow(stringResource(R.string.lyrics_hub_save), enabled = !pending) {
                            val json = JSONObject(detailBase).put("lyric", detailOriginal).put("rawLyric", detailRaw)
                                .put("translationLyric", detailTranslation).put("transLyric", detailTranslation).put("ttml", detailTtml)
                            request("save", detailKey, json.toString())
                        }
                    } else {
                        Text(detailOriginal.ifBlank { stringResource(R.string.lyrics_hub_empty) },
                            Modifier.padding(16.dp), color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM)
                        val credits = remember(detailBase) { runCatching { JSONObject(detailBase) }.getOrNull() }
                        UnisonCredits(credits?.optString("sourceUrl"), credits?.optString("creditName"),
                            credits?.optString("creditUrl"))
                        HubNavigation(stringResource(R.string.lyrics_hub_replace)) {
                            openSearch(detailTitle, detailArtist, detailDuration, submitImmediately = true,
                                filterDuration = true, originKey = detailKey)
                        }
                        if (detailKey.isNotBlank()) {
                            HubDivider()
                            HubRow(stringResource(R.string.lyrics_hub_edit)) { editing = true }
                            HubDivider()
                            HubRow(stringResource(R.string.lyrics_hub_delete), enabled = !pending) { request("delete", detailKey) }
                        }
                    }
                }
            }
        }
    }
    }
    }
    }
}

@Composable
internal fun HubDivider() = HorizontalDivider(Modifier.padding(horizontal = DividerDefaults.CardInset))

@Composable
internal fun HubRow(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    startAction: (@Composable () -> Unit)? = null,
    endActions: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val haptic = rememberCouiHaptic()
    BasicComponent(title = title, summary = summary, enabled = enabled, startAction = startAction,
        endActions = { endActions() }, onClick = { haptic(CouiHapticEffect.Strength); onClick() })
}

@Composable
internal fun HubNavigation(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    startAction: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val haptic = rememberCouiHaptic()
    BasicComponent(title = title, summary = summary, enabled = enabled, startAction = startAction,
        onClick = { haptic(CouiHapticEffect.Strength); onClick() },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (trailingContent != null) {
                    Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.CenterEnd) { trailingContent() }
                }
                io.github.suqi8.coui.kmp.basic.Icon(
                    imageVector = COUIIcons.ChevronForward, contentDescription = null,
                    tint = COUITheme.colorScheme.labelTertiary, modifier = Modifier.requiredSize(18.dp),
                )
            }
        },
    )
}

@Composable
internal fun HubField(value: String, onValueChange: (String) -> Unit, hint: String, multiline: Boolean = false) {
    InputView(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        title = hint,
        singleLine = !multiline,
        maxLines = if (multiline) 16 else 1,
    )
}

@Composable
private fun HubSearchField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onSearch: (() -> Unit)? = null,
    flushEdges: Boolean = false,
) {
    var localQuery by remember { mutableStateOf(value) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val margin = SearchBarDefaults.InsideMargin
    LaunchedEffect(value) {
        if (localQuery != value) localQuery = value
    }
    fun submit() {
        onSearch?.invoke()
    }
    SearchBar(
        modifier = modifier.onPreviewKeyEvent { event ->
            if (!expanded || (event.key != Key.Enter && event.key != Key.NumPadEnter)) {
                return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyUp) submit()
            true
        },
        insideMargin = if (flushEdges) DpSize(0.dp, margin.height) else margin,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        inputField = {
            SearchInputField(
                query = localQuery,
                onQueryChange = {
                    localQuery = it
                    onChange(it)
                },
                onSearch = { submit() },
                expanded = expanded,
                onExpandedChange = { expanded = it },
                label = hint,
            )
        },
        outsideEndAction = {
            CancelButton(onClick = { expanded = false }, text = stringResource(android.R.string.cancel))
        },
    ) {}
}

@Composable
private fun HubButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        text = label,
        enabled = enabled,
        onClick = onClick,
        minWidth = ButtonDefaults.MinWidthSmall,
        minHeight = ButtonDefaults.MinHeightSmall,
        cornerRadius = ButtonDefaults.CornerRadiusSmall,
        insideMargin = ButtonDefaults.InsideMarginSmall,
        textStyle = ButtonDefaults.textStyleSmall(),
    )
}

@Composable
internal fun HubPrimaryButton(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    small: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        pressScaleEnabled = true,
        minWidth = if (small) ButtonDefaults.MinWidthSmall else ButtonDefaults.MinWidth,
        minHeight = if (small) ButtonDefaults.MinHeightSmall else ButtonDefaults.MinHeight,
        cornerRadius = if (small) ButtonDefaults.CornerRadiusSmall else ButtonDefaults.CornerRadius,
        insideMargin = if (small) ButtonDefaults.InsideMarginSmall else ButtonDefaults.InsideMargin,
        colors = ButtonDefaults.buttonColorsPrimary(),
    ) {
        Text(label, style = if (small) ButtonDefaults.textStyleSmall() else COUITheme.textStyles.buttonL)
    }
}

@Composable
private fun HubCover(cover: android.graphics.Bitmap?, size: Dp = 44.dp) {
    val shape = RoundedCornerShape(10.dp)
    if (cover != null && !cover.isRecycled) {
        Image(cover.asImageBitmap(), null, Modifier.size(size).clip(shape), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(size).background(COUITheme.colorScheme.backgroundWithCard, shape), contentAlignment = Alignment.Center) {
            io.github.suqi8.coui.kmp.basic.Icon(COUIIcons.Album, null, Modifier.size(22.dp),
                tint = COUITheme.colorScheme.labelTertiary)
        }
    }
}

@Composable
internal fun HubTrackCover(title: String, artist: String, size: Dp = 44.dp) {
    val context = LocalContext.current
    val snapshot by BuiltinLyricsEvents.snapshot.collectAsState()
    val artwork = if (snapshot.fields["title"] == title && snapshot.fields["artist"].orEmpty() == artist) snapshot.artwork else null
    val cover = androidx.compose.runtime.key(title, artist) {
        produceState<android.graphics.Bitmap?>(null, artwork) {
            value = artwork ?: withContext(Dispatchers.IO) { BuiltinLyricsEvents.cover(context, title, artist) }
            if (value == null && title.isNotBlank()) {
                val key = BuiltinLyricsEvents.artworkKey(title, artist)
                BuiltinLyricsEvents.coverUpdates.onSubscription {
                    value = withContext(Dispatchers.IO) { BuiltinLyricsEvents.cover(context, title, artist) }
                    if (value == null) BuiltinLyricsEvents.cacheRequest(context, "cover", title = title, artist = artist)
                }.filter { it == key }.collect {
                    value = withContext(Dispatchers.IO) { BuiltinLyricsEvents.cover(context, title, artist) }
                }
            }
        }.value
    }
    HubCover(cover, size)
}

@Composable
private fun UnisonCredits(songUrl: String?, name: String?, curatorUrl: String?) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    fun trusted(value: String?, route: String): String? = value?.takeIf {
        it.matches(Regex("https://unison[.]betterlyrics[.]org/$route/[A-Za-z0-9_-]{1,128}"))
    }
    val link = trusted(songUrl, "song") ?: return
    HubDivider()
    HubNavigation("Unison") { runCatching { uriHandler.openUri(link) } }
    val profile = trusted(curatorUrl, "curator")
    if (profile != null && !name.isNullOrBlank()) {
        HubDivider()
        HubNavigation(name) { runCatching { uriHandler.openUri(profile) } }
    }
}

private fun isWordTimedHint(format: String): Boolean = when (format.uppercase()) {
    "QRC", "YRC", "KRC", "ELRC", "WORD", "WORD_TIMED", "WORD-TIMED" -> true
    else -> false
}

@Composable
private fun SongDurationTag(durationMs: Long?, colors: TagViewColors = lyricTagColors()) {
    val label = if (durationMs != null && durationMs > 0L) {
        val seconds = durationMs / 1000L
        "${seconds / 60L}:${(seconds % 60L).toString().padStart(2, '0')}"
    } else {
        stringResource(R.string.lyrics_hub_duration_unknown)
    }
    TagView(label, colors = colors)
}

@Composable
private fun SearchResultTags(
    row: SearchCandidate,
    targetDuration: Long?,
    noLyric: Boolean,
    wordTimed: Boolean,
) {
    val green = TagViewDefaults.tagViewColors(
        containerColor = installedColor().copy(alpha = 0.16f),
        contentColor = statusLabelColor(installedColor()),
    )
    val red = TagViewDefaults.tagViewColors(
        containerColor = unavailableColor().copy(alpha = 0.16f),
        contentColor = statusLabelColor(unavailableColor()),
    )
    Column(
        modifier = Modifier.widthIn(max = 108.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TagView(sourceName(row.source), colors = lyricTagColors())
        if (row.source == LyricsSourceAggregator.SourceId.AMLL_BETA.label) {
            TagView(stringResource(R.string.lyrics_source_tag_amll_beta), colors = lyricTagColors())
        }
        SongDurationTag(row.durationMs, if (matchesDurationWithinSecond(targetDuration, row.durationMs)) green else lyricTagColors())
        when {
            wordTimed || isWordTimedHint(row.formatHint) -> TagView(
                stringResource(R.string.lyrics_hub_word_timed_tag),
                colors = green,
            )
            noLyric || CandidateLyricsResult.hasNoLyricHint(row.formatHint) -> TagView(
                stringResource(R.string.lyrics_hub_no_lyrics_tag),
                colors = red,
            )
        }
    }
}

@Composable
private fun SearchRecognitionBar(
    count: Int,
    recognizing: Boolean,
    enabled: Boolean,
    onConfirmNoLyrics: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(
                if (recognizing) R.string.lyrics_hub_search_recognizing else R.string.lyrics_hub_search_candidate_count,
                count,
            ),
            modifier = Modifier.weight(1f),
            color = COUITheme.colorScheme.labelPrimary,
            style = COUITheme.textStyles.bodyM,
        )
        val backdrop = rememberPageBackdrop()
        val material = rememberMaterialBackdropProvider(backdrop)
        Box {
            if (backdrop != null) Box(Modifier.matchParentSize().layerBackdrop(backdrop))
            CompositionLocalProvider(LocalMaterialBackdrop provides material) {
                TextButton(
                    text = stringResource(R.string.lyrics_hub_confirm_no_lyrics),
                    onClick = onConfirmNoLyrics,
                    enabled = enabled,
                    pressScaleEnabled = true,
                    minWidth = ButtonDefaults.MinWidthSmall,
                    minHeight = ButtonDefaults.MinHeightSmall,
                    cornerRadius = ButtonDefaults.CornerRadiusSmall,
                    insideMargin = ButtonDefaults.InsideMarginSmall,
                    textStyle = ButtonDefaults.textStyleSmall(),
                )
            }
        }
    }
}

@Composable
private fun SearchSourceChipTabs(sources: List<String>, selected: String, onSelected: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (source in listOf("") + sources) {
            val active = source == selected
            ChipTab(
                label = if (source.isEmpty()) stringResource(R.string.lyrics_hub_all_results) else sourceName(source),
                selected = active,
                onClick = { if (!active) onSelected(source) },
            )
        }
    }
}

@Composable
private fun AccountStatusTag(status: Int) {
    val accent = when (status) {
        R.string.lyrics_hub_signed_in -> installedColor()
        R.string.lyrics_hub_sign_in_expired -> unavailableColor()
        else -> null
    }
    val colors = if (accent == null) lyricTagColors() else TagViewDefaults.tagViewColors(
        containerColor = accent.copy(alpha = 0.16f),
        contentColor = statusLabelColor(accent),
    )
    TagView(stringResource(status), colors = colors)
}

@Composable
private fun lyricTagColors() = TagViewDefaults.tagViewColors(
    containerColor = COUITheme.colorScheme.labelPrimary.copy(alpha = 0.08f),
    contentColor = COUITheme.colorScheme.labelPrimary,
)

@Composable
private fun TranslationLanguageTag(languageTag: String) {
    val code = languageTag.trim().replace('-', '_').lowercase(Locale.ROOT).ifBlank { "und" }
    Column(modifier = Modifier.widthIn(max = 92.dp), horizontalAlignment = Alignment.End) {
        TagView(code, colors = lyricTagColors())
    }
}

@Composable
private fun LyricSourceTags(rawSource: String) {
    if (rawSource == NoLyricPolicy.USER_SOURCE) {
        NoLyricsTag()
        return
    }
    val parts = rawSource.split("|", limit = 2)
    val label = lyricSourceLabel(parts.first()) ?: return
    val beta = parts.first().equals("universal/amll_beta", ignoreCase = true)
    val wordTimed = parts.getOrNull(1)?.substringBefore('\u2192')?.let(::isWordTimedHint) == true
    val colors = lyricTagColors()
    Column(
        modifier = Modifier.widthIn(max = 92.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TagView(label, colors = colors)
        if (beta) TagView(stringResource(R.string.lyrics_source_tag_amll_beta), colors = colors)
        if (wordTimed) {
            val green = installedColor()
            TagView(stringResource(R.string.lyrics_hub_word_timed_tag), colors = TagViewDefaults.tagViewColors(
                containerColor = green.copy(alpha = 0.16f), contentColor = statusLabelColor(green),
            ))
        }
    }
}

@Composable
private fun NoLyricsTag() {
    val error = COUITheme.colorScheme.error
    TagView(stringResource(R.string.lyrics_hub_no_lyrics_tag), colors = TagViewDefaults.tagViewColors(
        containerColor = error.copy(alpha = 0.16f), contentColor = statusLabelColor(error),
    ))
}

@Composable
internal fun lyricSourceLabel(rawSource: String): String? {
    val source = rawSource.substringBefore('|')
    val packageId = when (source) {
        "qqmusic-internal" -> "com.tencent.qqmusic"
        "kugou-internal" -> "com.kugou.android"
        "kuwo-internal" -> "cn.kuwo.player"
        else -> source.removePrefix("player/").replace(Regex("-v[0-9]+$"), "")
    }
    val knownPlayer = knownPlayers[packageId]
    val hook = source.startsWith("player/") || knownPlayer != null
    val context = LocalContext.current
    val label = if (hook) knownPlayer ?: remember(packageId) {
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageId, 0)).toString()
        }.getOrNull()
    } ?: stringResource(R.string.lyrics_hub_players)
    else when (val id = source.removePrefix("universal/").lowercase()) {
        "qq", "netease", "kugou" -> sourceName(id.uppercase())
        "apple", "apple_music", "applemusic", "apple-music", "apple-music/official" -> sourceName("APPLE_MUSIC")
        "lyricon" -> stringResource(R.string.lyrics_provider_lyricon)
        "superlyric" -> "SuperLyric"
        "lrclib" -> "LRCLIB"
        "lyricsplus" -> "LyricsPlus"
        "unison", "lrc_red", "karalyr", "amll", "amll_beta", "lunabeat" -> sourceName(id.uppercase())
        "better_lyrics" -> "Better Lyrics"
        "paxsenix" -> "Paxsenix"
        else -> when {
            source.startsWith("universal/paxsenix/") -> "Paxsenix"
            source.startsWith("universal/") -> stringResource(R.string.lyrics_hub_network)
            else -> null
        }
    }
    return label
}
