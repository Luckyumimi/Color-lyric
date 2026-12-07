package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.CachedTrackVersion
import io.github.andrealtb.coloroslyrics.provider.universal.NoLyricPolicy
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalCacheSourcePolicy
import io.github.andrealtb.coloroslyrics.provider.universal.UniversalLyricPayloadPolicy
import io.github.andrealtb.coloroslyrics.provider.universal.api.CandidateLyricsResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricResult
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricLookupPolicyTest {
    @Test
    fun onlyUserConfirmedNegativeUsesTheManualNoLyricsTag() {
        val confirmed = NoLyricPolicy.payloadJson("Song", "Artist", NoLyricPolicy.REASON_USER)
        val miss = NoLyricPolicy.payloadJson("Song", "Artist", NoLyricPolicy.REASON_MISS)
        assertEquals(NoLyricPolicy.USER_SOURCE, UniversalLyricPayloadPolicy.sourceWithTiming(JSONObject(confirmed)))
        assertFalse(UniversalLyricPayloadPolicy.sourceWithTiming(JSONObject(miss)) == NoLyricPolicy.USER_SOURCE)
        assertFalse(UniversalLyricPayloadPolicy.sourceWithTiming(
            JSONObject(confirmed).put("noLyric", false),
        ) == NoLyricPolicy.USER_SOURCE)
    }

    @Test
    fun emptyOrFailedLookupIsNotProofOfNoLyrics() {
        val entry = LyricResult("Song", "Artist", "[00:01]line", source = "universal/qq")
        assertEquals(CandidateLyricsResult.Unconfirmed, CandidateLyricsResult.classify("", null))
        assertEquals(CandidateLyricsResult.Unconfirmed, CandidateLyricsResult.classify("LRC", entry.copy(lyric = "")))
        assertEquals(CandidateLyricsResult.NoLyrics, CandidateLyricsResult.classify("LRC", entry.copy(lyric = "First line\nSecond line\nThird line")))
        assertEquals(CandidateLyricsResult.NoLyrics, CandidateLyricsResult.classify("instrumental", null))
        assertEquals(CandidateLyricsResult.NoLyrics, CandidateLyricsResult.classify("LRC", entry.copy(lyric = "[00:01]Instrumental")))
        assertEquals(CandidateLyricsResult.Unconfirmed, CandidateLyricsResult.classify("LRC", entry.copy(lyric = "[00:01]written by Test")))
        assertEquals(CandidateLyricsResult.Found(entry), CandidateLyricsResult.classify("", entry))
    }

    @Test
    fun automaticResultOnlyReplaysUnderItsOriginalSearchPolicy() {
        val policy = UniversalCacheSourcePolicy.SearchPolicy(listOf(SourceId.QQ, SourceId.NETEASE), false, false)
        val json = JSONObject().put(UniversalCacheSourcePolicy.KIND_KEY, UniversalCacheSourcePolicy.NETWORK)
            .put("source", "universal/qq")
        assertFalse(policy.accepts(json.toString()))
        policy.record(json)
        val cached = json.toString()
        assertTrue(policy.accepts(cached))
        assertFalse(policy.copy(sources = listOf(SourceId.NETEASE)).accepts(cached))
        assertFalse(policy.copy(sources = policy.sources.reversed()).accepts(cached))
        assertFalse(policy.copy(wordTiming = true).accepts(cached))
        assertFalse(policy.copy(ttmlFirst = true).accepts(cached))
        assertFalse(policy.accepts(json.put("source", "universal/kugou").toString()))
    }

    @Test
    fun oldAutomaticLineCacheIsNotReplayedButRealWordTimingIsKept() {
        val policy = UniversalCacheSourcePolicy.SearchPolicy(listOf(SourceId.QQ), true, false)
        val json = JSONObject().put(UniversalCacheSourcePolicy.KIND_KEY, UniversalCacheSourcePolicy.NETWORK)
            .put("source", "universal/qq")
        policy.record(json)
        json.put("colorLyricSearchPolicy", json.optString("colorLyricSearchPolicy").replaceFirst("4:", "2:"))
        json.put("lyric", "[00:01]First")
        assertFalse(policy.accepts(json.toString()))
        json.put("rawLyric", "[00:01.000]<00:01.000>Fi<00:01.500>rst<00:02.000>")
        assertTrue(policy.accepts(json.toString()))
    }

    @Test
    fun externalTimedCacheIsReusableAcrossSearchSourceChanges() {
        val policy = UniversalCacheSourcePolicy.SearchPolicy(listOf(SourceId.QQ), true, true)
        val cached = JSONObject()
            .put(UniversalCacheSourcePolicy.KIND_KEY, UniversalCacheSourcePolicy.EXTERNAL)
            .put("source", UniversalCacheSourcePolicy.EXTERNAL_SUPER_LYRIC_SOURCE)
            .put("noLyric", false)

        assertTrue(policy.accepts(cached.toString()))
        assertTrue(policy.copy(sources = listOf(SourceId.NETEASE), wordTiming = false, ttmlFirst = false)
            .accepts(cached.toString()))
        assertFalse(policy.accepts(cached.put("source", "universal/qq").toString()))
        assertFalse(policy.accepts(cached.put("source", UniversalCacheSourcePolicy.EXTERNAL_LYRIC_INFO_SOURCE)
            .put("noLyric", true).toString()))
    }

    @Test
    fun recordingMatchRequiresKnownDurationAndRejectsDifferentAlbums() {
        assertTrue(CachedTrackVersion.matches(" Studio ", 180_000L, "studio", 181_000L))
        assertFalse(CachedTrackVersion.matches("Studio", 180_000L, "Live", 180_000L))
        assertFalse(CachedTrackVersion.matches(null, 180_000L, null, 181_001L))
        assertFalse(CachedTrackVersion.matches("Studio", 180_000L, "Studio", null))
    }
}
