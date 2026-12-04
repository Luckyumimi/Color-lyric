package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator
import io.github.andrealtb.coloroslyrics.provider.universal.api.SearchCandidate
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSource
import io.github.andrealtb.coloroslyrics.provider.universal.api.TrackQuery
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QQMusicSourceTest {
    private val candidate = SearchCandidate("track|42", "Song", "Artist", "Album", "QQ音乐")
    private val placeholder = """{"lyric":"0","qrc":1}"""
    private val timed = """{"lyric":"[00:02.00]First line\n[00:04.00]Next line"}"""

    @Test fun manualSearchRetriesQqWithTitleWhenCombinedQueryIsEmpty() {
        val queries = mutableListOf<String>()
        val source = object : LyricsSource {
            override val name = "qq"
            override fun fetchLyrics(query: TrackQuery): LyricResult? = null
            override fun searchCandidates(query: String): List<SearchCandidate> {
                queries += query
                return if (query == "Song") listOf(candidate) else emptyList()
            }
        }
        val result = LyricsSourceAggregator(qqSource = source).searchCandidates(
            LyricsSourceAggregator.SourceId.QQ, "Song Artist", "Song")
        assertEquals(listOf("Song Artist", "Song"), queries)
        assertEquals(listOf(candidate), result)
    }

    @Test fun recentSearchRetriesQqWhenCombinedResultsFailDurationFilter() {
        val queries = mutableListOf<String>()
        val source = object : LyricsSource {
            override val name = "qq"
            override fun fetchLyrics(query: TrackQuery): LyricResult? = null
            override fun searchCandidates(query: String): List<SearchCandidate> {
                queries += query
                return listOf(candidate.copy(durationMs = if (query == "Song") 180_000L else 240_000L))
            }
        }
        val result = LyricsSourceAggregator(qqSource = source).searchCandidates(
            LyricsSourceAggregator.SourceId.QQ, "Song Artist", "Song") { it.durationMs <= 190_000L }
        assertEquals(listOf("Song Artist", "Song"), queries)
        assertEquals(180_000L, result.single().durationMs)
    }

    @Test fun usableFirstResponseSkipsFallback() = verify(listOf(timed), listOf(11 to 1), "First line")

    @Test fun placeholderFallsBackToDesktop() =
        verify(listOf(placeholder, timed), listOf(11 to 1, 19 to 1), "First line")

    @Test fun emptyWordTimedResponsesFallBackToPlainLrc() =
        verify(listOf(placeholder, "{}", timed), listOf(11 to 1, 19 to 1, 19 to 0), "First line")

    @Test fun exhaustingAllModesDoesNotReturnPlaceholderLyrics() =
        verify(List(3) { placeholder }, listOf(11 to 1, 19 to 1, 19 to 0), null)

    private fun verify(responses: List<String>, expected: List<Pair<Int, Int>>, lyricText: String?) {
        val attempts = mutableListOf<Pair<Int, Int>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val buffer = Buffer()
            checkNotNull(request.body).writeTo(buffer)
            val body = JSONObject(buffer.readUtf8())
            val param = body.getJSONObject("req_0").getJSONObject("param")
            val crypt = param.getInt("crypt")
            assertEquals(crypt, param.getInt("qrc"))
            assertEquals("track", param.getString("songMID"))
            val response = responses[attempts.size]
            attempts += body.getJSONObject("comm").getInt("ct") to crypt
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("fixture").body("""{"req_0":{"code":0,"data":$response}}""".toResponseBody()).build()
        }.build()
        val lyric = LyricsSourceAggregator(client = client).fetchByCandidate(candidate)
        assertEquals(expected, attempts)
        if (lyricText == null) assertNull(lyric)
        else assertEquals(true, lyric?.lyric?.contains(lyricText))
    }
}
