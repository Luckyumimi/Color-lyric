package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.LyricsSourceConfigStore
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSnapshotUi
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricFormats
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import io.github.andrealtb.coloroslyrics.provider.universal.api.TrackQuery
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunityLyricsSourceTest {
    @Test
    fun lyricsPlusCatalogRowsCanFetchLyricsThroughAggregator() {
        val aggregator = aggregator { path ->
            when (path) {
                "/v1/songlist/search" -> 200 to """{"results":[{"sourceId":"lemon","title":"Lemon","artist":"Kenshi Yonezu","album":"Lemon","durationMs":255000}]}"""
                "/v2/lyrics/get" -> 200 to """{"type":"Line","lyrics":[{"time":1000,"duration":2000,"text":"First line"}]}"""
                else -> error(path)
            }
        }
        val row = aggregator.searchCandidates(SourceId.LYRICSPLUS, "Lemon").single()
        assertEquals("LyricsPlus", row.source)
        assertEquals(255_000L, row.durationMs)
        assertEquals("universal/lyricsplus", aggregator.fetchByCandidate(row)?.source)
    }

    @Test
    fun amllBetaSearchUnwrapsHitsAndFetchesRawTtml() {
        val aggregator = aggregator { path ->
            when (path) {
                "/api/v1/search" -> 200 to """
                    {"code":200,"data":{"hits":[{
                        "rawLyricFile":"1759567287182-111688524-DahZ5La9.ttml",
                        "musicNames":["Lemon"],
                        "artists":["米津玄師"],
                        "albums":["Lemon"],
                        "lineCount":54
                    }]}}"""
                "/api/v1/lyrics/raw-lyrics/1759567287182-111688524-DahZ5La9.ttml" ->
                    200 to ttml("4:15.000", "4:00.000")
                else -> error(path)
            }
        }
        val row = aggregator.searchCandidates(SourceId.AMLL_BETA, "Lemon").single()
        assertEquals("AMLL TTML DB Beta", row.source)
        assertEquals("Lemon", row.title)
        assertEquals("米津玄師", row.artist)
        assertEquals(LyricFormats.TTML, row.formatHint)
        assertEquals("universal/amll_beta", aggregator.fetchByCandidate(row)?.source)
    }

    @Test
    fun communitySourcesAreOptInAndSurvivePreferenceReload() {
        val sources = listOf("UNISON", "LRC_RED", "KARALYR", "AMLL", "AMLL_BETA", "LUNABEAT")
        assertEquals(sources, LyricsSourceConfigStore.decode(LyricsSourceConfigStore.encode(sources)))
        assertEquals(emptyList<String>(), LyricsSourceConfigStore.defaults.intersect(sources.toSet()).toList())
        assertEquals("180000", UniversalSnapshotUi.parse("durationMs=180000\n")["durationMs"])
    }

    @Test
    fun unisonReturnsTimedLyricsAndAttributionThroughManualSearch() {
        val aggregator = aggregator { path ->
            when (path) {
                "/lyrics/search" -> 200 to """{"data":[{"id":7,"song":"Song","artist":"Artist","duration":180,"format":"lrc"}]}"""
                "/lyrics/7" -> 200 to """{"data":{"videoId":"abc123","format":"lrc","lyrics":"[00:02.00]Some lyrics\n[00:05.00]More lyrics","submitter":{"displayName":"Curator","keyId":"curator123"}}}"""
                else -> error(path)
            }
        }
        val row = aggregator.searchCandidates(SourceId.UNISON, "Song Artist").single()
        assertEquals(180_000L, row.durationMs)
        val lyric = checkNotNull(aggregator.fetchByCandidate(row))
        assertEquals("Curator", lyric.creditName)
        assertEquals("https://unison.betterlyrics.org/song/abc123", lyric.sourceUrl)
        assertEquals(LyricFormats.LRC, lyric.format)
    }

    @Test
    fun redFallsBackToLrcAndRejectsWrongDurationBeforeDownloading() {
        val paths = mutableListOf<String>()
        val aggregator = aggregator { path ->
            paths += path
            when (path) {
                "/search.json" -> 200 to """{"hits":[{"isrc":"USQX91300108","title":"Song","artist":"Artist","duration":180}]}"""
                "/s/USQX91300108.ttml" -> 404 to ""
                "/s/USQX91300108.lrc" -> 200 to "[00:02.00]Some lyrics\n[00:05.00]More lyrics"
                else -> error(path)
            }
        }
        val source = aggregator.source(SourceId.LRC_RED)
        assertNull(source.fetchLyrics(TrackQuery("Song", "Artist", durationMs = 120_000)))
        assertEquals(listOf("/search.json"), paths)
        assertEquals(LyricFormats.LRC, source.fetchLyrics(TrackQuery("Song", "Artist", durationMs = 180_000))?.format)
        assertEquals(listOf("/search.json", "/search.json", "/s/USQX91300108.ttml", "/s/USQX91300108.lrc"), paths)
    }

    @Test
    fun redUsesLongerListingWhenItsLyricsStateTheTrackLength() {
        // lrc.red lists the explicit recording with trailing silence (3:55); its TTML states 3:39.
        val paths = mutableListOf<String>()
        val aggregator = aggregator { path ->
            paths += path
            when (path) {
                "/search.json" -> 200 to CAKE_SEARCH
                "/s/USUM71514637.ttml" -> 200 to ttml("3:39.196", "3:31.036")
                "/s/USUM71514636.ttml" -> 200 to ttml("3:39.142", "3:28.444")
                else -> error(path)
            }
        }
        val lyric = aggregator.source(SourceId.LRC_RED)
            .fetchLyrics(TrackQuery("Cake By The Ocean", "DNCE", "DNCE", durationMs = 219_146))
        assertEquals("USUM71514637", lyric?.sourceTrackId)
        assertEquals(listOf("/search.json", "/s/USUM71514637.ttml"), paths)
    }

    @Test
    fun redSkipsLongerListingWhenItsLyricsAreLongerToo() {
        val aggregator = aggregator { path ->
            when (path) {
                "/search.json" -> 200 to CAKE_SEARCH
                "/s/USUM71514637.ttml" -> 200 to ttml("3:54.920", "3:50.000")
                "/s/USUM71514636.ttml" -> 200 to ttml("3:39.142", "3:28.444")
                else -> error(path)
            }
        }
        val lyric = aggregator.source(SourceId.LRC_RED)
            .fetchLyrics(TrackQuery("Cake By The Ocean", "DNCE", "DNCE", durationMs = 219_146))
        assertEquals("USUM71514636", lyric?.sourceTrackId)
    }

    private fun aggregator(fixture: (String) -> Pair<Int, String>): LyricsSourceAggregator = LyricsSourceAggregator(
        client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val (status, body) = fixture(request.url.encodedPath)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status)
                .message("fixture").body(body.toResponseBody()).build()
        }.build(),
    )

    private companion object {
        val CAKE_SEARCH = """{"hits":[
            {"isrc":"USUM71514637","title":"Cake By The Ocean","artist":"DNCE","album":"DNCE","duration":234.92},
            {"isrc":"USUM71514636","title":"Cake By the Ocean (クリーン・ヴァージョン)","artist":"DNCE","album":"DNCE","duration":218.44},
            {"isrc":"USUM71608951","title":"Cake By The Ocean (Live)","artist":"DNCE","album":"DNCE","duration":292.76}]}"""

        fun ttml(length: String, lastLine: String) =
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xml:lang="en">""" +
                """<body dur="$length"><div><p begin="0:08.275" end="0:08.835">Oh, no</p>""" +
                """<p begin="$lastLine" end="3:33.496">We'll eat cake by the ocean</p></div></body></tt>"""
    }
}
