package io.github.andrealtb.coloroslyrics.provider.universal.api

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Base64
import java.util.Locale
import io.github.andrealtb.coloroslyrics.provider.parser.qrc.decrypt.QrcDecrypter
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalDiagnostics
import org.json.JSONArray
import java.io.IOException

class QQMusicSource(private val client: Call.Factory) : LyricsSource {
    override val name: String = "qq"

    internal object AuthenticatedRequest

    private companion object {
        const val MATCH_THRESHOLD = 0.45
        const val CONFIDENT_MATCH_THRESHOLD = 0.75
        const val PROBE_SCORE_SLACK = 0.15
        /** The top candidates are probed in order, so one instrumental upload cannot deny the track. */
        const val PROBE_LIMIT = 3
        const val MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        const val MUSICU_DESKTOP_URL = "https://shu6.y.qq.com/cgi-bin/musicu.fcg"
        const val WEB_SEARCH_URL = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp"
    }

    override fun fetchLyrics(query: TrackQuery): LyricResult? {
        var first: LyricResult? = null
        fetchLyricsCandidates(query) { first = it; false }
        return first
    }

    override fun fetchLyricsCandidates(query: TrackQuery, onCandidate: (LyricResult) -> Boolean) {
        val ranked = search(query)
        if (ranked.isEmpty()) return
        var instrumental: LyricResult? = null
        val candidates = if (query.preferWordTimed) ranked.sortedBy { durationGap(query.durationMs, QqSearchResponseParser.durationMs(it)) } else ranked
        for (song in candidates) {
            val songMid = QqSearchResponseParser.mid(song)
            if (songMid.isBlank()) continue
            val songId = QqSearchResponseParser.songId(song)
            val match = query.copy(
                album = query.album ?: QqSearchResponseParser.album(song).takeIf { it.isNotBlank() },
                durationMs = query.durationMs ?: QqSearchResponseParser.durationMs(song).takeIf { it > 0L }
            )
            val result = fetch(songMid, songId, match)?.copy(
                sourceDurationMs = QqSearchResponseParser.durationMs(song).takeIf { it > 0L }
            ) ?: continue
            if (result.lyric.isBlank()) continue
            if (SongMatchScorer.isInstrumentalOrCreditsOnly(result.lyric)) {
                if (instrumental == null) instrumental = result
                continue
            }
            if (query.preferWordTimed && !wordDurationAccepted(query, result, 3L)) continue
            if (!onCandidate(result)) return
        }
        // A genuinely instrumental track still reports its nature to the caller.
        instrumental?.let(onCandidate)
    }

    /** Scored candidates, best first, bounded by [PROBE_LIMIT]. */
    private fun search(query: TrackQuery): List<JSONObject> {
        val core = SongMatchScorer.coreTitle(query.title)
        val attempts = buildList {
            add("title+artist" to "${query.title} ${query.artist}".trim())
            if (core.isNotBlank() && !core.equals(query.title.trim(), ignoreCase = true)) {
                add("core+artist" to "$core ${query.artist}".trim())
            }
            add("title" to query.title.trim())
        }
        var bestScore = -1.0
        var bestCount = 0
        var bestMode = "title+artist"
        var ranked: List<Pair<JSONObject, Double>> = emptyList()

        val keywords = attempts.distinctBy { it.second }.filter { it.second.isNotBlank() }
        val auth = QQMusicSession.load()
        if (keywords.isEmpty()) return emptyList()
        val searchModes = if (auth != null) listOf(keywords.first()) + keywords else keywords
        for ((index, attempt) in searchModes.withIndex()) {
            val (mode, keyword) = attempt
            val signedIn = index == 0 && auth != null
            val songs = if (signedIn) {
                runCatching { searchSongsDesktop(query.generation, keyword, mode, MUSICU_URL, auth) }.getOrNull()
            } else searchSongs(query.generation, keyword, mode)
            if (songs == null) continue
            val scored = mutableListOf<Pair<JSONObject, Double>>()
            for (i in 0 until songs.length()) {
                val item = songs.optJSONObject(i) ?: continue
                val score = SongMatchScorer.calculate(
                    query.title,
                    query.artist,
                    query.durationMs,
                    QqSearchResponseParser.title(item),
                    QqSearchResponseParser.artist(item),
                    QqSearchResponseParser.durationMs(item).takeIf { it > 0L },
                    rankIndex = i
                )
                scored += item to score
            }
            val localBest = scored.maxOfOrNull { it.second } ?: -1.0
            if (signedIn && localBest < CONFIDENT_MATCH_THRESHOLD) continue
            if (localBest > bestScore) {
                bestScore = localBest
                bestCount = songs.length()
                bestMode = mode
                ranked = scored.sortedByDescending { it.second }
            }
            if (bestScore >= CONFIDENT_MATCH_THRESHOLD) break
        }

        UniversalDiagnostics.sourceMatch(
            source = name,
            generation = query.generation,
            candidateCount = bestCount,
            bestScore = bestScore,
            threshold = MATCH_THRESHOLD,
            accepted = bestScore >= MATCH_THRESHOLD,
            keywordMode = bestMode,
            durationPresent = query.durationMs != null && query.durationMs > 0L
        )
        if (bestScore < MATCH_THRESHOLD) return emptyList()
        val probeFloor = maxOf(MATCH_THRESHOLD, bestScore - PROBE_SCORE_SLACK)
        return ranked.filter { it.second >= probeFloor }.take(PROBE_LIMIT).map { it.first }
    }

    /**
     * QQ Music answers from several endpoints and only some of them survive every network path.
     * Each attempt is isolated, so a timeout on one payload still lets the next one run; before
     * this a single exception aborted the search and the combined list silently lost QQ rows.
     * `u.y.qq.com` returns empty results (code 2001) in some regions outside the mainland; the
     * `shu6` desktop host and the web search still answer there (Lyrico QQ plugin).
     */
    private fun searchSongs(generation: Long, keyword: String, mode: String): JSONArray? {
        val strategies = listOf<Pair<String, () -> JSONArray?>>(
            "desktop" to { searchSongsDesktop(generation, keyword, mode, MUSICU_URL) },
            "desktop-shu6" to { searchSongsDesktop(generation, keyword, mode, MUSICU_DESKTOP_URL) },
            "lite-post" to { searchSongsLitePost(generation, keyword, mode) },
            "lite-get" to { searchSongsLiteGet(generation, keyword, mode) },
            "web" to { searchSongsWeb(generation, keyword, mode) }
        )
        for ((label, call) in strategies) {
            val songs = runCatching { call() }.getOrNull()
            if (songs != null && songs.length() > 0) {
                if (label != "desktop") {
                    UniversalDiagnostics.networkCall(
                        source = name,
                        op = "search-" + mode + "-fallback",
                        generation = generation,
                        httpCode = 200,
                        durationMs = 0L,
                        bodyChars = 0,
                        parseOk = true,
                        extra = "strategy=" + label + " songs=" + songs.length()
                    )
                }
                return songs
            }
        }
        UniversalDiagnostics.sourceEmpty(name, generation, 0L, "searchExhausted keywordMode=" + mode)
        return null
    }

    private fun searchSongsDesktop(
        generation: Long, keyword: String, mode: String, url: String, auth: QQMusicSession? = null,
    ): JSONArray? {
        val payload = JSONObject().apply {
            put("comm", desktopComm())
            put("req", JSONObject().apply {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicDesktop")
                put("param", JSONObject().apply {
                    put("search_id", System.currentTimeMillis().toString())
                    put("query", keyword)
                    put("search_type", 0)
                    put("num_per_page", 10)
                    put("page_num", 1)
                    put("grp", 1)
                })
            })
        }
        val op = when {
            auth != null -> "search-auth-"
            url == MUSICU_URL -> "search-desktop-"
            else -> "search-shu6-"
        }
        val json = postJson(generation, op + mode, payload, url, auth) ?: return null
        return QqSearchResponseParser.songArray(json)
    }

    /** The web search stays silent without a Referer. */
    private fun searchSongsWeb(generation: Long, keyword: String, mode: String): JSONArray? {
        val url = WEB_SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("aggr", "1")
            .addQueryParameter("w", keyword)
            .addQueryParameter("n", "10")
            .addQueryParameter("p", "1")
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .addHeader("User-Agent", "Mozilla/5.0")
            .addHeader("Referer", "https://y.qq.com/")
            .build()
        val started = System.currentTimeMillis()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("qq web http=" + response.code)
            val songs = if (body.isBlank()) JSONArray() else QqSearchResponseParser.webSongArray(JSONObject(body))
            UniversalDiagnostics.networkCall(
                source = name,
                op = "search-web-" + mode,
                generation = generation,
                httpCode = response.code,
                durationMs = System.currentTimeMillis() - started,
                bodyChars = body.length,
                parseOk = songs.length() > 0,
                extra = "songs=" + songs.length()
            )
            return songs
        }
    }

    private fun searchSongsLitePost(generation: Long, keyword: String, mode: String): JSONArray? {
        val payload = JSONObject().apply {
            put("comm", qqComm())
            put("req_0", JSONObject().apply {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicLite")
                put("param", JSONObject().apply {
                    put("search_id", System.currentTimeMillis().toString())
                    put("remoteplace", "search.android.keyboard")
                    put("query", keyword)
                    put("search_type", 0)
                    put("num_per_page", 10)
                    put("page_num", 1)
                    put("highlight", 0)
                    put("nqc_flag", 0)
                    put("page_id", 1)
                    put("grp", 1)
                })
            })
        }
        val json = postJson(generation, "search-lite-" + mode, payload) ?: return null
        return QqSearchResponseParser.songArray(json)
    }

    private fun searchSongsLiteGet(generation: Long, keyword: String, mode: String): JSONArray? {
        val payload = JSONObject().apply {
            put("comm", JSONObject().apply {
                put("ct", "19")
                put("cv", "1859")
                put("uin", "0")
            })
            put("req", JSONObject().apply {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicLite")
                put("param", JSONObject().apply {
                    put("search_type", 0)
                    put("query", keyword)
                    put("page_num", 1)
                    put("num_per_page", 10)
                })
            })
        }
        val encodedData = java.net.URLEncoder.encode(payload.toString(), "UTF-8")
        val request = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + encodedData)
            .get()
            .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .addHeader("Referer", "https://y.qq.com/")
            .build()
        val started = System.currentTimeMillis()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("qq lite http=" + response.code)
            val json = if (body.isBlank()) JSONObject() else JSONObject(body)
            val songs = QqSearchResponseParser.songArray(json)
            UniversalDiagnostics.networkCall(
                source = name,
                op = "search-lite-get-" + mode,
                generation = generation,
                httpCode = response.code,
                durationMs = System.currentTimeMillis() - started,
                bodyChars = body.length,
                parseOk = songs.length() > 0,
                extra = "songs=" + songs.length()
            )
            return songs
        }
    }

    private fun fetch(songMid: String, songId: Long, query: TrackQuery): LyricResult? {
        // QQ can return HTTP 200 with a placeholder or unusable lyric body.
        // A request succeeds only when its original lyrics contain timed lines.
        val authenticated = QQMusicSession.load()?.let { auth ->
            parseLyric(requestLyric(songMid, songId, query, desktopComm(), auth = auth), songMid, query)
                ?.takeUnless { SongMatchScorer.isInstrumentalOrCreditsOnly(it.lyric) }
        }
        if (authenticated?.format == LyricFormats.QRC) return authenticated
        return parseLyric(requestLyric(songMid, songId, query, qqComm()), songMid, query)
            ?: parseLyric(requestLyric(songMid, songId, query, desktopComm()), songMid, query)
            ?: authenticated
            ?: parseLyric(requestLyric(songMid, songId, query, desktopComm(), wordTimed = false), songMid, query)
    }

    private fun parseLyric(json: JSONObject?, songMid: String, query: TrackQuery): LyricResult? {
        if (json == null) return null
        val data = json.optJSONObject("req_0")?.optJSONObject("data")
            ?: json.optJSONObject("req")?.optJSONObject("data")
        if (data == null) {
            UniversalDiagnostics.sourceEmpty(name, query.generation, 0L, "lyricDataMissing")
            return null
        }

        val lyricText = decodeQqLyricPayload(data.optString("lyric"))
        val qrc = StructuredLyrics.parseQrc(lyricText).ifEmpty {
            decodeQqLyricPayload(data.optString("qrc")).let(StructuredLyrics::parseQrc)
        }
        val original = qrc.ifEmpty { StructuredLyrics.parseLrc(lyricText) }
        if (original.isEmpty()) {
            UniversalDiagnostics.sourceEmpty(name, query.generation, 0L, "structuredEmpty lyricChars=" + lyricText.length)
            return null
        }
        val transText = decodeQqLyricPayload(data.optString("trans"))
        val romaText = decodeQqLyricPayload(data.optString("roma"))
        val pronunciation = StructuredLyrics.parseLrc(romaText).ifEmpty { StructuredLyrics.parseQrc(romaText) }

        val isChineseSystem = Locale.getDefault().language == "zh"
        val transLines = StructuredLyrics.parseLrc(transText).ifEmpty { StructuredLyrics.parseQrc(transText) }
        val merged = if (isChineseSystem) StructuredLyrics.merge(original, transLines) else emptyList()
        val lineLyric = StructuredLyrics.toPlainLrc(original)
        val raw = StructuredLyrics.toEnhancedLrc(original)
        val translation = StructuredLyrics.toTranslationLrc(merged).takeIf { it.isNotBlank() }
        UniversalDiagnostics.lyricPayload(
            source = name,
            generation = query.generation,
            lyricChars = lineLyric.length,
            rawChars = raw.length,
            hasWordTiming = StructuredLyrics.hasWordTiming(original),
            hasTranslation = !translation.isNullOrBlank(),
            converted = StructuredLyrics.hasWordTiming(original)
        )

        return LyricResult(
            title = query.title,
            artist = query.artist,
            lyric = lineLyric,
            rawLyric = raw,
            translationLyric = translation,
            pronunciationLyric = StructuredLyrics.toPlainLrc(pronunciation).takeIf(String::isNotBlank),
            source = "universal/qq",
            sourceTrackId = songMid,
            format = if (qrc.isNotEmpty()) LyricFormats.QRC else LyricFormats.LRC
        )
    }

    private fun requestLyric(
        songMid: String,
        songId: Long,
        query: TrackQuery,
        comm: JSONObject,
        wordTimed: Boolean = true,
        auth: QQMusicSession? = null,
    ): JSONObject? {
        val payload = JSONObject().apply {
            put("comm", comm)
            put("req_0", JSONObject().apply {
                put("module", "music.musichallSong.PlayLyricInfo")
                put("method", "GetPlayLyricInfo")
                put("param", JSONObject().apply {
                    put("songMID", songMid)
                    put("songID", songId)
                    put("songName", Base64.getEncoder().encodeToString(query.title.toByteArray()))
                    put("singerName", Base64.getEncoder().encodeToString(query.artist.toByteArray()))
                    query.album?.takeIf { it.isNotBlank() }?.let {
                        put("albumName", Base64.getEncoder().encodeToString(it.toByteArray()))
                    }
                    query.durationMs?.takeIf { it > 0L }?.let { put("interval", (it + 500L) / 1000L) }
                    put("crypt", if (wordTimed) 1 else 0)
                    put("qrc", if (wordTimed) 1 else 0)
                    put("roma", 1)
                    put("trans", 1)
                    put("cv", 2111)
                    put("ct", 19)
                    put("lrc_t", 0)
                    put("qrc_t", 0)
                    put("roma_t", 0)
                    put("trans_t", 0)
                    put("type", 0)
                })
            })
        }
        val op = when {
            auth != null -> "lyric-auth"
            wordTimed -> "lyric"
            else -> "lyric-lrc"
        }
        return runCatching { postJson(query.generation, op, payload, auth = auth) }.getOrNull()
    }

    private fun postJson(
        generation: Long,
        op: String,
        payload: JSONObject,
        url: String = MUSICU_URL,
        auth: QQMusicSession? = null,
    ): JSONObject? {
        if (auth != null) {
            check(url == MUSICU_URL)
            auth.applyTo(payload.getJSONObject("comm"))
        }
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(mediaType))
            .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:109.0) Gecko/20100101 Firefox/115.0")
            .addHeader("Referer", "https://y.qq.com/n/ryqq/search")
            .addHeader("Origin", "https://y.qq.com")
            .addHeader("Accept", "application/json, text/plain, */*")
            .apply {
                if (auth != null) {
                    header("Cookie", auth.cookie)
                    tag(AuthenticatedRequest::class.java, AuthenticatedRequest)
                }
            }
            .build()
        val started = System.currentTimeMillis()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            UniversalDiagnostics.networkCall(
                source = name,
                op = op,
                generation = generation,
                httpCode = response.code,
                durationMs = System.currentTimeMillis() - started,
                bodyChars = body.length,
                parseOk = response.isSuccessful && body.isNotBlank()
            )
            if (!response.isSuccessful) {
                throw IOException("qq " + op + " http=" + response.code)
            }
            if (body.isBlank()) return null
            return JSONObject(body)
        }
    }

    private fun decodeBase64OrSelf(value: String): String {
        if (value.isBlank()) return ""
        return runCatching {
            String(Base64.getDecoder().decode(value.filterNot(Char::isWhitespace)), Charsets.UTF_8)
        }.getOrDefault(value)
    }

    private fun qqComm(): JSONObject = JSONObject().apply {
        put("ct", "11")
        put("cv", "1003006")
        put("v", "1003006")
        put("os_ver", "15")
        put("phonetype", "24122RKC7C")
        put("tmeAppID", "qqmusiclight")
        put("nettype", "NETWORK_WIFI")
    }

    private fun desktopComm(): JSONObject = JSONObject().apply {
        put("ct", "19")
        put("cv", "1873")
        put("uin", "0")
    }

    private fun isHexPayload(value: String): Boolean {
        if (value.length < 32 || value.length % 2 != 0) return false
        return value.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' }
    }

    private fun decodeQqLyricPayload(raw: String): String {
        if (raw.isBlank()) return ""
        if (isHexPayload(raw)) {
            return QrcDecrypter.decrypt(raw)?.takeIf { it.isNotBlank() } ?: raw
        }
        val decoded = decodeBase64OrSelf(raw)
        if (isHexPayload(decoded)) {
            return QrcDecrypter.decrypt(decoded)?.takeIf { it.isNotBlank() } ?: decoded
        }
        return decoded
    }

    override fun searchCandidates(query: String): List<SearchCandidate> =
        searchManualCandidates(query, null, { true }, {})

    internal fun searchManualCandidates(
        query: String,
        titleHint: String?,
        accept: (SearchCandidate) -> Boolean,
        trace: (String) -> Unit,
    ): List<SearchCandidate> {
        val keyword = query.trim().takeIf(String::isNotEmpty) ?: return emptyList()
        val title = titleHint?.trim().orEmpty()
        val artist = keyword.removePrefix(title).trim()
        val keywords = listOf(keyword, title).filter(String::isNotEmpty).distinct()
        val candidates = linkedMapOf<String, SearchCandidate>()
        var hasTarget = false
        fun collect(mode: String, endpoint: String, search: () -> JSONArray?) {
            val started = System.nanoTime()
            val response = runCatching(search)
            val rows = response.getOrNull()?.let(::manualRows).orEmpty()
            val accepted = rows.filter(accept)
            for (row in accepted) candidates.putIfAbsent(row.id, row)
            hasTarget = candidates.values.any { row ->
                title.isEmpty() || SongMatchScorer.sameName(row.title, title) &&
                    (artist.isEmpty() || SongMatchScorer.sameName(row.artist, artist))
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000L
            trace("mode=$mode endpoint=$endpoint rows=${rows.size} kept=${accepted.size} target=$hasTarget elapsedMs=$elapsed" +
                (response.exceptionOrNull()?.let { " error=${it.javaClass.simpleName}" } ?: ""))
        }

        QQMusicSession.load()?.let { auth ->
            collect("manual", "desktop-auth") { searchSongsDesktop(0L, keyword, "manual", MUSICU_URL, auth) }
            if (hasTarget) return candidates.values.toList()
        }

        // Retry on the other desktop host even when the first host returns unrelated songs.
        for ((index, term) in keywords.withIndex()) {
            val mode = if (index == 0) "manual" else "manual-title"
            for ((endpoint, url) in listOf("desktop" to MUSICU_URL, "desktop-shu6" to MUSICU_DESKTOP_URL)) {
                collect(mode, endpoint) { searchSongsDesktop(0L, term, mode, url) }
                if (hasTarget) return candidates.values.toList()
            }
        }
        // Give both desktop hosts and the title query a chance before spending time on legacy APIs.
        if (candidates.isEmpty()) {
            for ((index, term) in keywords.withIndex()) {
                val mode = if (index == 0) "manual" else "manual-title"
                collect(mode, "lite-post") { searchSongsLitePost(0L, term, mode) }
                if (hasTarget) break
                collect(mode, "lite-get") { searchSongsLiteGet(0L, term, mode) }
                if (hasTarget) break
                collect(mode, "web") { searchSongsWeb(0L, term, mode) }
                if (hasTarget) break
            }
        }
        return candidates.values.toList()
    }

    private fun manualRows(items: JSONArray): List<SearchCandidate> = buildList {
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val mid = QqSearchResponseParser.mid(item)
            if (mid.isBlank()) continue
            add(SearchCandidate(
                id = mid + "|" + QqSearchResponseParser.songId(item),
                title = QqSearchResponseParser.title(item),
                artist = QqSearchResponseParser.artist(item),
                album = QqSearchResponseParser.album(item),
                source = "QQ音乐",
                coverUrl = QqSearchResponseParser.coverUrl(item),
                durationMs = QqSearchResponseParser.durationMs(item),
            ))
        }
    }

    override fun fetchLyricByCandidate(candidate: SearchCandidate): LyricResult? {
        val mid = candidate.id.substringBefore('|')
        val songId = candidate.id.substringAfter('|', "").toLongOrNull() ?: 0L
        return fetch(
            mid,
            songId,
            TrackQuery(candidate.title, candidate.artist, candidate.album, candidate.durationMs.takeIf { it > 0L })
        )
    }
}
