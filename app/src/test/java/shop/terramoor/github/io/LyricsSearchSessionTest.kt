package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.api.CandidateLyricsResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import io.github.andrealtb.coloroslyrics.provider.universal.api.SearchCandidate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import shop.terramoor.github.io.settings.LyricsSearchSession
import shop.terramoor.github.io.settings.LyricsSearchSessionCache
import shop.terramoor.github.io.settings.LyricsSearchTarget
import shop.terramoor.github.io.settings.inspectionKey

class LyricsSearchSessionTest {
    private val song = LyricsSearchTarget("Song", "Artist", 180_000L, listOf(SourceId.QQ), false)

    @Test
    fun reopeningKeepsPartialAndCompletedInspectionsWithoutSubmittingAgain() = runBlocking {
        withTimeout(5_000) {
            val cache = LyricsSearchSessionCache()
            val first = SearchCandidate("1", "Song", "Artist", "Album", SourceId.QQ.label)
            val second = first.copy(id = "2")
            val finishSearch = CompletableDeferred<Unit>()
            val finishInspection = CompletableDeferred<Unit>()
            val inspected = mutableListOf<String>()
            var searches = 0
            val session = cache.open(song, refresh = false) {
                LyricsSearchSession("Song Artist", this, search = { publish ->
                    searches++
                    publish(listOf(first))
                    finishSearch.await()
                    publish(listOf(first, second))
                }, inspect = { row ->
                    inspected += row.id
                    if (row == second) {
                        finishInspection.await()
                        CandidateLyricsResult.NoLyrics
                    } else CandidateLyricsResult.Found(LyricResult("Song", "Artist", "[00:01]line", source = "QQ", format = "QRC"))
                })
            }
            val early = session.progress.first { first.inspectionKey() in it.inspections }
            assertTrue(early.searching)
            assertTrue(first.inspectionKey() in early.wordTimed)
            assertSame(session, cache.open(song, refresh = false) { error("duplicate search") })
            finishSearch.complete(Unit)
            val partial = session.progress.first { it.searched && it.recognizing }
            assertTrue(partial.recognizing)
            assertTrue(first.inspectionKey() in partial.wordTimed)
            assertSame(session, cache.open(song, refresh = false) { error("duplicate inspection") })
            finishInspection.complete(Unit)
            val completed = session.progress.first { it.searched && !it.recognizing }
            assertEquals(CandidateLyricsResult.NoLyrics, completed.inspections[second.inspectionKey()])
            assertSame(session, cache.open(song, refresh = false) { error("duplicate completed search") })
            assertEquals(1, searches)
            assertEquals(listOf("1", "2"), inspected)
        }
    }

    @Test
    fun reopeningReusesInspectionsWhenAnEnabledSourceReturnsNoCandidates() = runBlocking {
        val target = song.copy(sources = listOf(SourceId.QQ, SourceId.NETEASE))
        val row = SearchCandidate("1", "Song", "Artist", "Album", SourceId.NETEASE.label)
        val cache = LyricsSearchSessionCache()
        val inspection = CandidateLyricsResult.Found(LyricResult("Song", "Artist", "[00:01]line", source = "netease"))
        val first = cache.open(target, refresh = false) {
            LyricsSearchSession("Song Artist", this,
                search = { publish -> publish(listOf(row)) },
                inspect = { inspection })
        }
        withTimeout(5_000) { first.progress.first { it.searched && !it.recognizing } }
        val reopened = cache.open(target.copy(), refresh = false) { error("duplicate search") }
        assertSame(first, reopened)
        assertEquals(inspection, reopened.progress.value.inspections[row.inspectionKey()])
    }

    @Test
    fun emptySearchIsReusedUntilItExpires() = runBlocking {
        var now = 0L
        val cache = LyricsSearchSessionCache(clock = { now })
        fun create() = LyricsSearchSession("Song Artist", this, search = {}, inspect = { error("unexpected candidate") })
        val first = cache.open(song, false, ::create)
        withTimeout(5_000) { first.progress.first { it.searched } }
        now = 59_000_000_000L
        assertSame(first, cache.open(song, false) { error("duplicate empty search") })
        now = 60_000_000_000L
        assertNotSame(first, cache.open(song, false, ::create))
    }

    @Test
    fun differentRecordingOrSourceSettingsAndExplicitRefreshUseDifferentSessions() = runBlocking {
        val cache = LyricsSearchSessionCache()
        fun create() = LyricsSearchSession("Song Artist", this, search = {}, inspect = { error("unexpected candidate") })
        val first = cache.open(song, false, ::create)
        assertNotSame(first, cache.open(song.copy(durationMs = 240_000), false, ::create))
        assertNotSame(first, cache.open(song.copy(sources = listOf(SourceId.NETEASE)), false, ::create))
        assertNotSame(first, cache.open(song.copy(ttmlFirst = true), false, ::create))
        assertNotSame(first, cache.open(song, true, ::create))
    }
}
