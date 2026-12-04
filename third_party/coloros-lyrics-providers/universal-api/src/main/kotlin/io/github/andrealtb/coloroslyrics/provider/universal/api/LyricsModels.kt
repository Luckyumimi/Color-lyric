package io.github.andrealtb.coloroslyrics.provider.universal.api

data class TrackQuery(
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long? = null,
    val generation: Long = 0L,
    val preferWordTimed: Boolean = false
)

data class LyricResult(
    val title: String,
    val artist: String,
    val lyric: String,
    val rawLyric: String? = null,
    val translationLyric: String? = null,
    val source: String,
    val sourceTrackId: String? = null,
    /** Normalized TTML for the optional `lyricInfo.ttml` lane (duet sides, background vocals). */
    val ttml: String? = null,
    /** The format the source actually delivered, one of [LyricFormats]. */
    val format: String = "",
    /** True when [ttml] was generated from [format] instead of delivered by the source. */
    val ttmlConverted: Boolean = false,
    val creditName: String? = null,
    val creditUrl: String? = null,
    val sourceUrl: String? = null,
    val pronunciationLyric: String? = null,
    val sourceDurationMs: Long? = null
)

/** Labels of the lyric formats the sources deliver. */
object LyricFormats {
    const val TTML = "TTML"
    const val QRC = "QRC"
    const val YRC = "YRC"
    const val KRC = "KRC"
    /** Word-timed LRC (`<mm:ss.xx>` stamps), as the paxsenix Apple JSON converts to. */
    const val ENHANCED_LRC = "ELRC"
    const val LRC = "LRC"

    /** The label shown for a payload: `QRC`, or `QRC→TTML` when it was converted. */
    fun label(format: String, converted: Boolean): String =
        if (format.isBlank()) "" else if (converted) "$format→$TTML" else format
}

data class SearchCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val source: String,
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    /**
     * The format this row is known to have before it is fetched, when the search itself says so
     * (official Apple Music reports synced lyrics). Blank means unknown until fetched.
     */
    val formatHint: String = ""
)

data class FetchReport(
    val result: LyricResult?,
    val transientFailure: Boolean,
    val attemptCount: Int,
    val reason: String
)

sealed interface CandidateLyricsResult {
    data class Found(val lyric: LyricResult) : CandidateLyricsResult
    data object NoLyrics : CandidateLyricsResult
    data object Unconfirmed : CandidateLyricsResult

    companion object {
        fun hasNoLyricHint(format: String): Boolean = when (format.uppercase()) {
            "NONE", "NO_LYRICS", "NO-LYRICS", "INSTRUMENTAL" -> true
            else -> false
        }

        internal fun classify(formatHint: String, result: LyricResult?): CandidateLyricsResult = when {
            hasNoLyricHint(formatHint) -> NoLyrics
            result != null && hasNoLyricHint(result.format) -> NoLyrics
            result != null && SongMatchScorer.hasExplicitNoLyricNotice(result.lyric) -> NoLyrics
            result != null && result.lyric.isNotBlank() && StructuredLyrics.parseLrc(result.lyric).isEmpty() -> NoLyrics
            result != null && SongMatchScorer.isInstrumentalOrCreditsOnly(result.lyric) -> Unconfirmed
            result != null && StructuredLyrics.parseLrc(result.lyric).isNotEmpty() -> Found(result)
            else -> Unconfirmed
        }
    }
}

interface LyricsSource {
    val name: String
    /** True when the source can deliver TTML itself (used by the TTML-first switch). */
    val deliversTtml: Boolean get() = false
    fun fetchLyrics(query: TrackQuery): LyricResult?
    /** Emit independently supplied candidates until the caller has enough information. */
    fun fetchLyricsCandidates(query: TrackQuery, onCandidate: (LyricResult) -> Boolean) {
        fetchLyrics(query)?.let(onCandidate)
    }
    fun searchCandidates(query: String): List<SearchCandidate> = emptyList()
    fun fetchLyricByCandidate(candidate: SearchCandidate): LyricResult? = null
}

internal fun wordDurationGap(query: TrackQuery, result: LyricResult): Long {
    return durationGap(query.durationMs, result.sourceDurationMs)
}

internal fun wordDurationAccepted(query: TrackQuery, result: LyricResult, maxSeconds: Long = 1L): Boolean {
    if (!WordTimedLyricConverter.hasRealWordTiming(result.rawLyric ?: result.lyric)) return true
    val track = query.durationMs?.takeIf { it > 0L } ?: return true
    val candidate = result.sourceDurationMs?.takeIf { it > 0L } ?: return true
    // The search UI truncates both durations to seconds before displaying them.
    return kotlin.math.abs(track / 1_000L - candidate / 1_000L) <= maxSeconds
}

internal fun displayedDurationGap(query: TrackQuery, result: LyricResult): Long? {
    val track = query.durationMs?.takeIf { it > 0L } ?: return null
    val candidate = result.sourceDurationMs?.takeIf { it > 0L } ?: return null
    return kotlin.math.abs(track / 1_000L - candidate / 1_000L)
}

internal fun durationGap(trackMs: Long?, candidateMs: Long?): Long {
    val track = trackMs?.takeIf { it > 0L } ?: return Long.MAX_VALUE
    val candidate = candidateMs?.takeIf { it > 0L } ?: return Long.MAX_VALUE
    return kotlin.math.abs(track - candidate)
}
