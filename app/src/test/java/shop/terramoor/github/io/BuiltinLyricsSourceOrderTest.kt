package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSource
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator
import io.github.andrealtb.coloroslyrics.provider.universal.api.TrackQuery
import io.github.andrealtb.coloroslyrics.provider.universal.LyricsSourceConfigStore
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricFormats
import io.github.andrealtb.coloroslyrics.provider.universal.api.NetEaseSource
import io.github.andrealtb.coloroslyrics.provider.universal.api.SongMatchScorer
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import shop.terramoor.github.io.settings.LyricsProviderMode
import org.junit.Test

class BuiltinLyricsSourceOrderTest {
    @Test
    fun defaultAndStoredOrderAndDisablesAreKept() {
        assertEquals(listOf("QQ", "NETEASE", "KUGOU", "APPLE_MUSIC"), LyricsSourceConfigStore.defaults)
        assertEquals(listOf("QQ", "APPLE_MUSIC"), LyricsSourceConfigStore.decode("[\"QQ\",\"APPLE_MUSIC\"]"))
        assertEquals(emptyList<String>(), LyricsSourceConfigStore.decode("[]"))
    }
    @Test
    fun downloadedSourceCanBeStoredWithoutChangingFreshDefaults() {
        assertEquals(listOf("LRCLIB", "LYRICSPLUS", "QQ"), LyricsSourceConfigStore.decode("[\"LRCLIB\",\"LYRICSPLUS\",\"QQ\"]"))
        assertEquals(LyricsSourceConfigStore.defaults, LyricsSourceConfigStore.decode("invalid"))
    }

    private class Source(
        override val name: String,
        private val result: LyricResult?,
        private val calls: MutableList<String>,
    ) : LyricsSource {
        override fun fetchLyrics(query: TrackQuery): LyricResult? { calls += name; return result }
    }

    @Test
    fun fallbackUsesFirstSyncedResultEvenWhenLaterSourceHasWordTiming() {
        val calls = mutableListOf<String>()
        val line = LyricResult("Song", "Artist", "[00:01]First\n[00:03]Second", source = "line")
        val words = line.copy(source = "words", rawLyric =
            "[00:01.000]<00:01.000>Fi<00:01.500>rst<00:02.000>\n[00:03.000]Second")
        val aggregator = LyricsSourceAggregator(
            qqSource = Source("qq", line.copy(lyric = "0"), calls), netEaseSource = Source("netease", line, calls),
            kugouSource = Source("kugou", words, calls), appleMusicSource = Source("apple", null, calls),
        )
        val query = TrackQuery("Song", "Artist")
        val ordered = listOf(LyricsSourceAggregator.SourceId.QQ, LyricsSourceAggregator.SourceId.NETEASE,
            LyricsSourceAggregator.SourceId.KUGOU, LyricsSourceAggregator.SourceId.APPLE_MUSIC)
        assertEquals("line", aggregator.fetchFirst(query, ordered).result?.source)
        assertEquals(listOf("qq", "netease"), calls)
        calls.clear()
        assertEquals("line", aggregator.fetchFirst(query, ordered, preferTtml = true).result?.source)
        assertEquals(listOf("qq", "netease"), calls)
    }

    @Test
    fun automaticSearchMatchesNeteaseUsingTitleAlbumAndDuration() {
        val calls = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls += request.url.encodedPath
            val body = when (request.url.encodedPath) {
                "/api/cloudsearch/pc" -> """{"result":{"songs":[{"id":32358976,"name":"A.I.U","dt":237986,"al":{"name":"文学少女インセイン"},"ar":[{"name":"烏屋茶房"}]}]}}"""
                "/api/song/lyric/v1" -> {
                    assertEquals("32358976", request.url.queryParameter("id"))
                    """{"lrc":{"lyric":"[00:02.00]First line\n[00:04.00]Next line"}}"""
                }
                else -> throw IOException("Fixture has no EAPI response")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("fixture").body(body.toResponseBody()).build()
        }.build()
        val aggregator = LyricsSourceAggregator(
            qqSource = Source("qq", null, calls),
            netEaseSource = NetEaseSource(client),
            appleMusicSource = Source("apple", null, calls),
        )
        val report = aggregator.fetchFirst(
            TrackQuery("A.I.U", "カラスヤサボウ", "文学少女インセイン", durationMs = 237_986),
            listOf(LyricsSourceAggregator.SourceId.QQ, LyricsSourceAggregator.SourceId.NETEASE,
                LyricsSourceAggregator.SourceId.APPLE_MUSIC),
        )
        assertEquals("universal/netease", report.result?.source)
        assertEquals(LyricFormats.LRC, report.result?.format)
        assertEquals("32358976", report.result?.sourceTrackId)
        assertEquals("qq", calls.first())
        assertEquals("/api/song/lyric/v1", calls.last())
        assertEquals(2, report.attemptCount)
    }

    @Test
    fun sameTitleAndDurationStillRejectAnUnrelatedArtist() {
        assertEquals(0.0, SongMatchScorer.calculate("A.I.U", "カラスヤサボウ", 237_986,
            "A.I.U", "Effi Naviri", 237_986), 0.0)
    }

    @Test
    fun latePlayerLyricsStopTheNextOnlineSource() {
        val calls = mutableListOf<String>()
        val unused = Source("unused", null, calls)
        val aggregator = LyricsSourceAggregator(qqSource = Source("qq", null, calls),
            netEaseSource = unused, kugouSource = unused, appleMusicSource = unused)
        val report = aggregator.fetchFirst(TrackQuery("Song", "Artist"),
            listOf(LyricsSourceAggregator.SourceId.QQ, LyricsSourceAggregator.SourceId.NETEASE),
            shouldContinue = { calls.isEmpty() })
        assertEquals(listOf("qq"), calls)
        assertEquals("superseded", report.reason)
        assertNull(report.result)
    }

    @Test
    fun restoresSupportedExternalModesAndMigratesDisabledLyricInfo() {
        assertEquals(LyricsProviderMode.SUPER_LYRIC, LyricsProviderMode.fromId("super_lyric"))
        assertEquals(LyricsProviderMode.LYRICON, LyricsProviderMode.fromId("lyricon"))
        assertEquals(LyricsProviderMode.LYRIC_INFO, LyricsProviderMode.fromId("lyric_info"))
        assertEquals(true, LyricsProviderMode.LYRIC_INFO.selectable)
        assertEquals(LyricsProviderMode.BUILTIN, LyricsProviderMode.fromId(null))
    }
}
