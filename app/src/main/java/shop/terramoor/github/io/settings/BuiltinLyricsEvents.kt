package shop.terramoor.github.io.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSnapshotStore
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSnapshotUi
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal object BuiltinLyricsEvents {
    data class Snapshot(val fields: Map<String, String> = emptyMap(), val artwork: Bitmap? = null)
    data class CacheRow(
        val key: String, val title: String, val artist: String, val source: String,
        val translationLanguageTag: String,
    )
    data class CacheState(
        val operation: String = "",
        val key: String = "",
        val payload: String? = null,
        val success: Boolean = false,
        val revision: Long = 0,
        val ai: Boolean = false,
        val requestId: Long = 0,
    )
    data class HistoryResponse(
        val operation: String, val key: String, val requestId: Long, val offset: Int,
        val success: Boolean, val payload: String?,
    )
    data class CachePage(
        val query: String = "",
        val ai: Boolean = false,
        val requestId: Long = 0,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val rows: List<CacheRow> = emptyList(),
        val total: Int = 0,
    )
    data class NoLyricsResult(val requestId: Long, val success: Boolean, val key: String, val payload: String?)

    private val mutableSnapshot = MutableStateFlow(Snapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private val mutableCache = MutableStateFlow(CacheState())
    val cache = mutableCache.asStateFlow()
    private val mutableHistoryResponse = MutableStateFlow<HistoryResponse?>(null)
    val historyResponse = mutableHistoryResponse.asStateFlow()
    private val mutableNoLyricsResult = MutableStateFlow<NoLyricsResult?>(null)
    val noLyricsResult = mutableNoLyricsResult.asStateFlow()
    private val mutableCachePage = MutableStateFlow(CachePage())
    val cachePage = mutableCachePage.asStateFlow()
    private var cachePageRequestId = 0L
    private val mutableCoverUpdates = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)
    val coverUpdates = mutableCoverUpdates.asSharedFlow()

    private val covers = object : android.util.LruCache<Pair<String, String>, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: Pair<String, String>, value: Bitmap): Int = value.allocationByteCount
    }

    fun artworkKey(title: String, artist: String) =
        title.trim().lowercase() to artist.trim().lowercase()

    val systemCoverDirectory = File("/data/system/colorlyric_artwork")

    private fun coverFile(directory: File, key: Pair<String, String>): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("${key.first.length}:${key.first}${key.second}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$hash.webp")
    }

    fun readCover(directory: File, key: Pair<String, String>): Bitmap? = runCatching {
        AtomicFile(coverFile(directory, key)).openRead().use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    fun cover(context: Context, title: String, artist: String): Bitmap? {
        val key = artworkKey(title, artist)
        return covers.get(key) ?: (readCover(File(context.filesDir, "lyric_covers"), key)
            ?: readCover(File(context.cacheDir, "lyric_covers"), key)?.also {
                runCatching { saveCover(context, key, it) }
            })?.also { covers.put(key, it) }
    }

    private fun saveCover(context: Context, key: Pair<String, String>, artwork: Bitmap) {
        writeCover(File(context.filesDir, "lyric_covers"), key, artwork)
        covers.put(key, artwork)
    }

    fun saveSearchCover(context: Context, title: String, artist: String, artwork: Bitmap) {
        val key = artworkKey(title, artist)
        saveCover(context, key, artwork)
        mutableCoverUpdates.tryEmit(key)
    }

    @Synchronized
    fun writeCover(directory: File, key: Pair<String, String>, artwork: Bitmap) {
        val file = coverFile(directory, key)
        if (file.isFile) return
        directory.mkdirs()
        val target = AtomicFile(file)
        val stream = target.startWrite()
        try {
            check(artwork.compress(Bitmap.CompressFormat.WEBP_LOSSY, 78, stream))
            target.finishWrite(stream)
        } catch (failure: Exception) {
            target.failWrite(stream)
            throw failure
        }
    }

    fun acceptCoverResponse(context: Context, intent: Intent) {
        val artwork = intent.getParcelableExtra(UniversalSnapshotStore.EXTRA_ARTWORK, Bitmap::class.java) ?: return
        val title = intent.getStringExtra("title").orEmpty()
        if (title.isNotBlank()) {
            runCatching { saveSearchCover(context, title, intent.getStringExtra("artist").orEmpty(), artwork) }
        }
    }

    fun acceptSnapshot(context: Context, value: String, artwork: Bitmap?) {
        // Publish title and cover together so a new song cannot momentarily show an old cover.
        val fields = UniversalSnapshotUi.parse(value)
        val title = fields["title"].orEmpty()
        if (artwork != null && !artwork.isRecycled && title.isNotBlank() && title != "(missing)") {
            val artist = fields["artist"].orEmpty().takeUnless { it == "(missing)" }.orEmpty()
            runCatching { saveCover(context, artworkKey(title, artist), artwork) }
        }
        mutableSnapshot.value = Snapshot(fields, artwork)
    }

    fun acceptCacheResponse(intent: Intent) {
        val operation = intent.getStringExtra(UniversalSnapshotStore.EXTRA_CACHE_OPERATION).orEmpty()
        val key = intent.getStringExtra(UniversalSnapshotStore.EXTRA_CACHE_KEY).orEmpty()
        val payload = intent.getStringExtra(UniversalSnapshotStore.EXTRA_CACHE_PAYLOAD)
        val success = intent.getBooleanExtra(UniversalSnapshotStore.EXTRA_CACHE_OK, false)
        if (operation == "mark-no-lyrics") {
            mutableNoLyricsResult.value = NoLyricsResult(
                intent.getLongExtra(UniversalSnapshotStore.EXTRA_CACHE_REQUEST_ID, 0L), success, key, payload,
            )
            return
        }
        val ai = intent.getBooleanExtra(UniversalSnapshotStore.EXTRA_CACHE_AI, false)
        val previous = mutableCache.value
        val offset = intent.getIntExtra(UniversalSnapshotStore.EXTRA_CACHE_OFFSET, 0)
        if (operation == "translation-history" || operation == "fallback-history" ||
            operation == "translation-history-retry" || operation == "translation-history-result") {
            mutableHistoryResponse.value = HistoryResponse(operation, key,
                intent.getLongExtra(UniversalSnapshotStore.EXTRA_CACHE_REQUEST_ID, 0L), offset, success, payload)
            return
        }
        if (operation == "list") {
            val page = mutableCachePage.value
            if (!page.loading || page.ai != ai || intent.getLongExtra("cache_list_request_id", 0L) != page.requestId) return
            val items = runCatching {
                check(success)
                val array = JSONArray(checkNotNull(payload))
                (0 until array.length()).mapNotNull { index ->
                    array.optJSONObject(index)?.let {
                        CacheRow(it.optString("key"), it.optString("title"), it.optString("artist"),
                            it.optString("source"), it.optString("translationLanguageTag"))
                    }
                }
            }.getOrNull()
            mutableCachePage.value = if (items == null || (offset > 0 && offset != page.rows.size)) {
                page.copy(loading = false, failed = true)
            } else page.copy(
                loading = false, failed = false,
                rows = (if (offset == 0) items else page.rows + items).distinctBy { it.key },
                total = intent.getIntExtra(UniversalSnapshotStore.EXTRA_CACHE_TOTAL, items.size),
            )
            return
        }
        mutableCache.value = previous.copy(
            operation = operation,
            key = key,
            payload = if (operation == "get" || operation == "find") payload else null,
            success = success,
            revision = previous.revision + 1,
            ai = ai,
            requestId = intent.getLongExtra(UniversalSnapshotStore.EXTRA_CACHE_REQUEST_ID, 0L),
        )
    }

    // All list requests and responses are handled on the app main thread.
    fun requestCachePage(context: Context, query: String, append: Boolean = false, ai: Boolean = false) {
        val previous = mutableCachePage.value
        if (append && (previous.loading || previous.query != query || previous.ai != ai || previous.rows.size >= previous.total)) return
        val id = ++cachePageRequestId
        val page = if (append) previous else CachePage(query = query, ai = ai)
        mutableCachePage.value = page.copy(requestId = id, loading = true, failed = false)
        context.sendBroadcast(Intent(UniversalSnapshotStore.ACTION_CACHE_REQUEST).apply {
            setPackage("android")
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_OPERATION, "list")
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_AI, ai)
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_OFFSET, page.rows.size)
            putExtra("cache_list_request_id", id)
            putExtra("cache_list_query", query)
        })
    }

    fun expireCachePage(id: Long) {
        val page = mutableCachePage.value
        if (page.requestId == id && page.loading) mutableCachePage.value = page.copy(loading = false, failed = true)
    }

    fun requestSnapshot(context: Context) {
        context.sendBroadcast(Intent(UniversalSnapshotStore.ACTION_REQUEST_SNAPSHOT).setPackage("android"))
    }

    fun cacheRequest(context: Context, operation: String, key: String = "", payload: String? = null,
                     offset: Int = 0, title: String = "", artist: String = "", durationMs: Long? = null,
                     requestId: Long = 0L, ai: Boolean = false) {
        context.sendBroadcast(Intent(UniversalSnapshotStore.ACTION_CACHE_REQUEST).apply {
            setPackage("android")
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_OPERATION, operation)
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_AI, ai)
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_KEY, key)
            putExtra(UniversalSnapshotStore.EXTRA_CACHE_OFFSET, offset)
            if (requestId != 0L) putExtra(UniversalSnapshotStore.EXTRA_CACHE_REQUEST_ID, requestId)
            if (payload != null) putExtra(UniversalSnapshotStore.EXTRA_CACHE_PAYLOAD, payload)
            if (title.isNotEmpty()) putExtra("title", title)
            if (artist.isNotEmpty()) putExtra("artist", artist)
            if (durationMs != null) putExtra("durationMs", durationMs)
        })
    }

    fun bindManual(context: Context, title: String, artist: String, result: LyricResult, durationMs: Long?) {
        val json = JSONObject().apply {
            put("songName", title)
            put("artist", artist)
            durationMs?.takeIf { it > 0L }?.let { put("durationMs", it) }
            put("lyric", result.lyric)
            put("rawLyric", result.rawLyric ?: result.lyric)
            result.translationLyric?.let { put("translationLyric", it); put("transLyric", it) }
            result.ttml?.let { put("ttml", it) }
            result.pronunciationLyric?.let { put("pronunciationLyric", it) }
            put("lyricFormat", result.format)
            put("ttmlConverted", result.ttmlConverted)
            put("source", result.source)
            result.creditName?.let { put("creditName", it) }
            result.creditUrl?.let { put("creditUrl", it) }
            result.sourceUrl?.let { put("sourceUrl", it) }
            put("provider", "shop.terramoor.github.io.builtinlyrics")
            put("remark", "[ColorLyricBuiltin]")
        }.toString()
        context.sendBroadcast(Intent(UniversalSnapshotStore.ACTION_INJECT_REAL_LYRIC).apply {
            setPackage("android")
            putExtra(UniversalSnapshotStore.EXTRA_OWNER_PACKAGE, snapshot.value.fields["package"].orEmpty())
            putExtra(UniversalSnapshotStore.EXTRA_GENERATION, snapshot.value.fields["generation"]?.toLongOrNull() ?: -1L)
            putExtra(UniversalSnapshotStore.EXTRA_LYRIC_INFO, json)
            putExtra("extra_is_manual", true)
            putExtra("extra_track_key", "${title.trim()}|${artist.trim()}".lowercase())
        })
    }
}
