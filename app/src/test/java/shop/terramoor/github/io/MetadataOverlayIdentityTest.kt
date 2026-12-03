package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.UniversalMetadataOverlayPolicy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MetadataOverlayIdentityTest {
    private val matched = JSONObject()
        .put("songName", "Cake By the Ocean (クリーン・ヴァージョン)").put("artist", "DNCE")
        .put("lyric", "[00:08.27]Oh, no").put("remark", "[ColorLyricBuiltin]").toString()

    @Test
    fun builtinPayloadNamesThePlayingTrack() {
        val published = JSONObject(UniversalMetadataOverlayPolicy.forTrack(matched, "Cake By The Ocean", "DNCE"))
        assertEquals("Cake By The Ocean", published.getString("songName"))
        assertEquals("DNCE", published.getString("artist"))
        assertEquals("[00:08.27]Oh, no", published.getString("lyric"))
    }

    @Test
    fun matchingOrForeignPayloadsAreLeftAlone() {
        val same = JSONObject(matched).put("songName", "Cake By The Ocean").toString()
        assertSame(same, UniversalMetadataOverlayPolicy.forTrack(same, "Cake By The Ocean", "DNCE"))
        val foreign = JSONObject(matched).apply { remove("remark") }.toString()
        assertSame(foreign, UniversalMetadataOverlayPolicy.forTrack(foreign, "Cake By The Ocean", "DNCE"))
        assertSame(matched, UniversalMetadataOverlayPolicy.forTrack(matched, null, "DNCE"))
    }
}
