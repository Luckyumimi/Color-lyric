package shop.terramoor.github.io.settings

import io.github.andrealtb.coloroslyrics.provider.universal.api.CandidateLyricsResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import io.github.andrealtb.coloroslyrics.provider.universal.api.SearchCandidate
import io.github.andrealtb.coloroslyrics.provider.universal.api.WordTimedLyricConverter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun SearchCandidate.inspectionKey(): Pair<String, String> = source to id

internal data class LyricsSearchTarget(
    val title: String,
    val artist: String,
    val durationMs: Long?,
    val sources: List<SourceId>,
    val ttmlFirst: Boolean,
    val qqLoginRevision: Long = 0L,
)

internal data class LyricsSearchProgress(
    val candidates: List<SearchCandidate> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val recognizing: Boolean = false,
    val failed: Boolean = false,
    val inspections: Map<Pair<String, String>, CandidateLyricsResult> = emptyMap(),
    val wordTimed: Set<Pair<String, String>> = emptySet(),
)

internal class LyricsSearchSession(
    val query: String,
    scope: CoroutineScope,
    search: suspend ((List<SearchCandidate>) -> Unit) -> Unit,
    inspect: suspend (SearchCandidate) -> CandidateLyricsResult,
) {
    private val mutableProgress = MutableStateFlow(LyricsSearchProgress(searching = true))
    val progress = mutableProgress.asStateFlow()

    private val work = scope.launch {
        try {
            coroutineScope {
                val scheduled = mutableSetOf<Pair<String, String>>()
                val pending = linkedMapOf<Pair<String, String>, SearchCandidate>()
                val available = Channel<Unit>(Channel.UNLIMITED)
                var inFlight = 0
                repeat(4) {
                    launch {
                        for (signal in available) {
                            // Use the latest interleaved source order so a large early source
                            // does not put every later source at the end of the queue.
                            val row = progress.value.candidates.firstOrNull { it.inspectionKey() in pending }
                                ?: pending.values.firstOrNull() ?: continue
                            pending.remove(row.inspectionKey())
                            inFlight++
                            try {
                                val result = try { inspect(row) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { CandidateLyricsResult.Unconfirmed }
                                record(row, result)
                            } finally {
                                inFlight--
                                mutableProgress.update { it.copy(recognizing = pending.isNotEmpty() || inFlight > 0) }
                            }
                        }
                    }
                }
                search { rows ->
                    mutableProgress.update { it.copy(candidates = rows) }
                    rows.forEach { row ->
                        if (!scheduled.add(row.inspectionKey())) return@forEach
                        pending[row.inspectionKey()] = row
                        available.trySend(Unit)
                    }
                    if (pending.isNotEmpty() || inFlight > 0) mutableProgress.update { it.copy(recognizing = true) }
                }
                mutableProgress.update { it.copy(searching = false, searched = true) }
                available.close()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableProgress.update { it.copy(searched = true, failed = true) }
        } finally {
            mutableProgress.update { it.copy(searching = false, recognizing = false) }
        }
    }

    fun record(row: SearchCandidate, result: CandidateLyricsResult) {
        val key = row.inspectionKey()
        val lyric = (result as? CandidateLyricsResult.Found)?.lyric
        val wordTimed = lyric != null && (lyric.format.uppercase() in setOf("QRC", "YRC", "KRC", "ELRC") ||
            WordTimedLyricConverter.hasRealWordTiming(lyric.rawLyric ?: lyric.lyric))
        mutableProgress.update {
            if (it.inspections[key] is CandidateLyricsResult.Found && lyric == null) return@update it
            it.copy(
                inspections = it.inspections + (key to result),
                wordTimed = if (wordTimed) it.wordTimed + key else it.wordTimed - key,
            )
        }
    }

    fun cancel() { work.cancel() }
}

/** Main-thread owned; only song-based entry points are retained across page visits. */
internal class LyricsSearchSessionCache(private val capacity: Int = 8, private val clock: () -> Long = System::nanoTime) {
    private data class Entry(val session: LyricsSearchSession, val createdAt: Long)
    private val sessions = LinkedHashMap<LyricsSearchTarget, Entry>(capacity, 0.75f, true)

    fun open(target: LyricsSearchTarget, refresh: Boolean, create: () -> LyricsSearchSession): LyricsSearchSession {
        val previous = sessions[target]
        if (!refresh && previous != null) {
            val state = previous.session.progress.value
            val emptyExpired = state.searched && state.candidates.isEmpty() && clock() - previous.createdAt >= 60_000_000_000L
            val sourcesWithCandidates = state.candidates.mapTo(mutableSetOf()) { it.source }
            val incomplete = state.searched && !state.recognizing &&
                target.sources.any { it.label !in sourcesWithCandidates }
            if (!state.failed && !emptyExpired && !incomplete) return previous.session
        }
        previous?.session?.cancel()
        val session = create()
        sessions[target] = Entry(session, clock())
        if (sessions.size > capacity) {
            val iterator = sessions.values.iterator()
            iterator.next().session.cancel()
            iterator.remove()
        }
        return session
    }
}

internal object SongLyricsSearches {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val cache = LyricsSearchSessionCache()
    val inspectionDispatcher = Dispatchers.IO.limitedParallelism(4)
}
