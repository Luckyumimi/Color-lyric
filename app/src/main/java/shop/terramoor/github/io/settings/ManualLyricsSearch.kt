package shop.terramoor.github.io.settings

import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import io.github.andrealtb.coloroslyrics.provider.universal.api.SearchCandidate
import io.github.andrealtb.coloroslyrics.provider.universal.api.CandidateLyricsResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.SongMatchScorer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlin.math.abs

internal fun keepCandidateForDuration(targetMs: Long?, candidateMs: Long): Boolean =
    targetMs == null || targetMs <= 0L || candidateMs <= 0L || abs(targetMs - candidateMs) <= 10_000L

internal fun matchesDurationWithinSecond(targetMs: Long?, candidateMs: Long): Boolean =
    targetMs != null && targetMs > 0L && candidateMs > 0L && abs(targetMs / 1_000L - candidateMs / 1_000L) <= 1L

/** Only the enabled sources participate, in the user's configured priority order. */
internal fun manualSearchSources(enabled: List<String>): List<SourceId> =
    enabled.mapNotNull { name -> SourceId.entries.firstOrNull { it.name == name } }.distinct()

/** Call on the UI dispatcher: each search may switch to IO, then reports partial results here. */
internal suspend fun collectManualCandidates(
    sources: List<SourceId>,
    search: suspend (SourceId) -> List<SearchCandidate>,
    onUpdate: (List<SearchCandidate>) -> Unit,
) = supervisorScope {
    val ordered = sources.distinct()
    val partial = mutableMapOf<SourceId, List<SearchCandidate>>()
    ordered.forEach { source ->
        launch {
            val rows = try { search(source) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() }
            partial[source] = rows
            // A prolific first source must not hide all other sources behind pagination.
            val results = ordered.map { partial[it].orEmpty() }
            val largest = results.maxOfOrNull { it.size } ?: 0
            onUpdate((0 until largest).flatMap { index -> results.mapNotNull { it.getOrNull(index) } }
                .distinctBy { it.source to it.id })
        }
    }
}

/** Try matching rows from enabled sources, reusing the search session's inspection results. */
internal suspend fun findManualLyricsFallback(
    picked: SearchCandidate,
    candidates: List<SearchCandidate>,
    sources: List<SourceId>,
    known: suspend (SearchCandidate) -> CandidateLyricsResult?,
    inspect: suspend (SearchCandidate) -> CandidateLyricsResult,
): Pair<SearchCandidate, CandidateLyricsResult.Found>? {
    var remainingProbes = 3
    for (source in sources.distinct()) {
        if (source.label == picked.source) continue
        for (row in candidates) {
            if (row.source != source.label || !sameManualRecording(picked, row)) continue
            val cached = known(row)
            if (cached is CandidateLyricsResult.Found) return row to cached
            if (cached == CandidateLyricsResult.NoLyrics || remainingProbes == 0) continue
            remainingProbes--
            val result = inspect(row)
            if (result is CandidateLyricsResult.Found) return row to result
        }
    }
    return null
}

private fun sameManualRecording(picked: SearchCandidate, row: SearchCandidate): Boolean {
    if (!SongMatchScorer.sameName(picked.title, row.title)) return false
    if (SongMatchScorer.sameEdition(picked.title, row.title, picked.album, row.album,
            picked.durationMs, row.durationMs)) return true
    if (!SongMatchScorer.sameName(picked.artist, row.artist)) return false
    if (picked.album.isNotBlank() && row.album.isNotBlank() &&
        !SongMatchScorer.sameName(picked.album, row.album)) return false
    return if (picked.durationMs > 0 && row.durationMs > 0) abs(picked.durationMs - row.durationMs) <= 3_000
    else SongMatchScorer.sameName(picked.album, row.album)
}
