package io.github.andrealtb.coloroslyrics.provider.universal.api

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalDiagnostics

class LyricsSourceAggregator(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            val budget = lookupBudget.get()
            if (budget != null) {
                val remaining = budget.acquire(System.nanoTime())
                    ?: throw IOException("Lyric lookup budget exhausted")
                chain.call().timeout().timeout(remaining, TimeUnit.NANOSECONDS)
            }
            chain.proceed(chain.request())
        }
        .build(),
    val qqSource: LyricsSource = QQMusicSource(client),
    val netEaseSource: LyricsSource = NetEaseSource(client),
    val appleMusicSource: LyricsSource = AppleMusicLyricSource(client),
    val kugouSource: LyricsSource = KugouSource(client)
) {
    private val lrclibSource: LyricsSource = LrclibSource(client)
    private val lyricsPlusSource: LyricsSource = LyricsPlusSource(client)

    private val communitySources by lazy {
        setOf(SourceId.UNISON, SourceId.LRC_RED, SourceId.KARALYR, SourceId.AMLL, SourceId.LUNABEAT)
            .associateWith { CommunityLyricsSource(client, it) }
    }

    companion object {
        private val lookupBudget = ThreadLocal<LyricLookupBudget>()

        private inline fun <T> bounded(sourceNanos: Long = LyricLookupBudget.SOURCE_NANOS, block: () -> T): T {
            if (lookupBudget.get() != null) return block()
            lookupBudget.set(LyricLookupBudget(System.nanoTime(), sourceNanos))
            return try { block() } finally { lookupBudget.remove() }
        }
        // Accessed by app IO jobs, so entering a screen never initializes the network stack.
        val shared: LyricsSourceAggregator by lazy { LyricsSourceAggregator() }
    }

    enum class SourceId(val label: String) {
        QQ("QQ音乐"),
        NETEASE("网易云音乐"),
        KUGOU("酷狗音乐"),
        APPLE_MUSIC("Apple Music"),
        LRCLIB("LRCLIB"),
        LYRICSPLUS("LyricsPlus"),
        UNISON("Unison"),
        LRC_RED("lrc.red"),
        KARALYR("Karalyr"),
        AMLL("AMLL TTML DB"),
        LUNABEAT("LunaBeat / TTML Hub")
    }

    fun source(id: SourceId): LyricsSource = when (id) {
        SourceId.QQ -> qqSource
        SourceId.NETEASE -> netEaseSource
        SourceId.KUGOU -> kugouSource
        SourceId.APPLE_MUSIC -> appleMusicSource
        SourceId.LRCLIB -> lrclibSource
        SourceId.LYRICSPLUS -> lyricsPlusSource
        SourceId.UNISON, SourceId.LRC_RED, SourceId.KARALYR, SourceId.AMLL, SourceId.LUNABEAT ->
            communitySources.getValue(id)
    }

    fun sourceOf(label: String): LyricsSource? =
        SourceId.values().firstOrNull { it.label == label }?.let(::source)

    /** Manual search for one source; a failing source yields no rows instead of throwing. */
    fun searchCandidates(id: SourceId, query: String, titleHint: String? = null): List<SearchCandidate> =
        bounded(if (id == SourceId.LYRICSPLUS || id == SourceId.LUNABEAT) TimeUnit.SECONDS.toNanos(12) else LyricLookupBudget.SOURCE_NANOS) {
        runCatching {
            val provider = source(id)
            if (id in titleFirstSources && !titleHint.isNullOrBlank()) provider.searchCandidates(titleHint)
            else provider.searchCandidates(query).ifEmpty {
                if (id in titleFallbackSources && !titleHint.isNullOrBlank() && titleHint != query) {
                    provider.searchCandidates(titleHint)
                } else emptyList()
            }
        }.getOrDefault(emptyList()).distinctBy { it.source to it.id }
    }

    private val titleFirstSources = setOf(SourceId.AMLL, SourceId.LYRICSPLUS)
    private val titleFallbackSources = setOf(SourceId.KARALYR, SourceId.LUNABEAT, SourceId.UNISON)

    /** Manual binding for one user-picked row; the row's own label selects the source. */
    fun fetchByCandidate(candidate: SearchCandidate, preferTtml: Boolean = false): LyricResult? =
        (inspectCandidate(candidate, preferTtml) as? CandidateLyricsResult.Found)?.lyric

    fun inspectCandidate(candidate: SearchCandidate, preferTtml: Boolean = false): CandidateLyricsResult = bounded {
        if (CandidateLyricsResult.hasNoLyricHint(candidate.formatHint)) return@bounded CandidateLyricsResult.NoLyrics
        val result = try {
            sourceOf(candidate.source)?.fetchLyricByCandidate(candidate)
                ?.let { if (preferTtml) TtmlLyricWriter.withConvertedTtml(it) else it }
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        CandidateLyricsResult.classify(candidate.formatHint, result)
    }

    /**
     * Walks the configured order until a source returns usable synced lyrics.
     * Instrumental entries are kept as a last resort. Optional TTML conversion runs
     * on the selected result after source selection.
     */
    fun fetchFirst(
        query: TrackQuery,
        priority: List<SourceId> = SourceId.entries.filterNot { it == SourceId.LRCLIB },
        preferTtml: Boolean = false,
        shouldContinue: () -> Boolean = { true },
        preferWordTimed: Boolean = false,
        onFirstLine: (LyricResult) -> Unit = {},
    ): FetchReport = bounded {
        val report = fetchInOrder(query, priority, shouldContinue, preferWordTimed, onFirstLine)
        val result = report.result ?: return@bounded report
        if (!preferTtml || SongMatchScorer.isInstrumentalOrCreditsOnly(result.lyric)) return@bounded report
        report.copy(result = TtmlLyricWriter.withConvertedTtml(result))
    }

    private fun fetchInOrder(
        query: TrackQuery,
        priority: List<SourceId>,
        shouldContinue: () -> Boolean,
        preferWordTimed: Boolean,
        onFirstLine: (LyricResult) -> Unit,
    ): FetchReport {
        val ordered = priority.distinct()
        if (ordered.isEmpty()) {
            return FetchReport(result = null, transientFailure = false, attemptCount = 0, reason = "priorityEmpty")
        }
        val priorityText = ordered.joinToString(",") { it.name }
        var transientFailure = false
        val reasons = mutableListOf<String>()
        var instrumentalFallback: LyricResult? = null
        var lineFallback: LyricResult? = null
        var bestWord: LyricResult? = null
        var bestWordGap = Long.MAX_VALUE
        var firstPublished = false

        for (id in ordered) {
            if (!shouldContinue()) return FetchReport(null, false, reasons.size, "superseded")
            // One unavailable provider must not spend the whole lookup budget and
            // prevent the remaining enabled providers from being tried.
            lookupBudget.get()?.beginSource(System.nanoTime())
            val started = System.currentTimeMillis()
            UniversalDiagnostics.sourceAttempt(id.name, query.generation, priorityText)
            val attempt = runCatching { source(id).fetchLyrics(query.copy(preferWordTimed = preferWordTimed)) }
            val elapsed = System.currentTimeMillis() - started
            val result = attempt.getOrNull()
            if (attempt.isFailure) {
                transientFailure = true
                val exceptionName = attempt.exceptionOrNull()?.javaClass?.simpleName ?: "Unknown"
                UniversalDiagnostics.sourceFailed(id.name, query.generation, exceptionName, elapsed)
                reasons += id.name + ":exception:" + exceptionName
                continue
            }
            if (result == null || StructuredLyrics.parseLrc(result.lyric).isEmpty()) {
                UniversalDiagnostics.sourceEmpty(id.name, query.generation, elapsed, "blankOrUnmatched")
                reasons += id.name + ":empty"
                continue
            }

            val instrumental = SongMatchScorer.isInstrumentalOrCreditsOnly(result.lyric)
            if (instrumental) {
                reasons += id.name + ":instrumental"
                if (instrumentalFallback == null) instrumentalFallback = result
                continue
            }

            val wordTimed = WordTimedLyricConverter.hasRealWordTiming(result.rawLyric ?: result.lyric)
            if (preferWordTimed && wordTimed) {
                if (!wordDurationAccepted(query, result)) {
                    reasons += id.name + ":wordDurationMismatch"
                    if (lineFallback == null) {
                        lineFallback = result.asLineOnly()
                        if (!firstPublished) {
                            onFirstLine(lineFallback)
                            firstPublished = true
                        }
                    }
                    continue
                }
                val gap = wordDurationGap(query, result)
                if (!firstPublished) {
                    onFirstLine(result)
                    firstPublished = true
                }
                if (bestWord == null || gap < bestWordGap) {
                    bestWord = result
                    bestWordGap = gap
                }
                if (gap == 0L) break
                continue
            }
            if (preferWordTimed && !wordTimed) {
                if (lineFallback == null) {
                    lineFallback = result
                    if (!firstPublished) {
                        onFirstLine(result)
                        firstPublished = true
                    }
                }
                continue
            }
            return FetchReport(
                result = result,
                transientFailure = false,
                attemptCount = reasons.size + 1,
                reason = "hit:" + id.name + if (wordTimed) ":wordTimed" else ":line"
            )
        }

        bestWord?.let {
            return FetchReport(it, transientFailure, reasons.size, "bestWordTimed")
        }
        lineFallback?.let {
            return FetchReport(it, transientFailure, reasons.size, "lineFallback")
        }
        instrumentalFallback?.let {
            return FetchReport(
                result = it,
                transientFailure = false,
                attemptCount = reasons.size,
                reason = "instrumental:" + it.source
            )
        }
        return FetchReport(
            result = null,
            transientFailure = transientFailure,
            attemptCount = reasons.size,
            reason = if (reasons.isEmpty()) "noSources" else reasons.joinToString(";")
        )
    }
}
