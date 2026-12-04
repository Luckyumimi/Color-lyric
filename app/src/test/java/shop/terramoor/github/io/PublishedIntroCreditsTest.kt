package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.UniversalLyricPayloadPolicy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import shop.terramoor.github.io.lyrics.PublishedIntroCredits

class PublishedIntroCreditsTest {
    private fun payload(title: String, artist: String, lyric: String, raw: String? = null, translation: String? = null) =
        JSONObject().put("songName", title).put("artist", artist).put("lyric", lyric.trimIndent())
            .apply { raw?.let { put("rawLyric", it.trimIndent()) } }
            .apply { translation?.let { put("translationLyric", it.trimIndent()) } }

    @Test fun qqHeaderAndCreditsLeaveEveryLane() {
        val json = payload("Night Drive - Remastered 2009", "The Lanterns", """
            [ti:Night Drive]
            [00:00.459]Night Drive (Remastered 2009) - The Lanterns
            [00:01.942]Lyrics by：A. Writer/B. Writer
            [00:02.830]Composed by：A. Writer
            [00:03.830]Produced by：C. Producer
            [00:10.950]Headlights on the empty road
            [00:14.100]Radio low
        """, raw = """
            [00:00.459]<00:00.459>Night <00:00.800>Drive<00:01.000>
            [00:01.942]<00:01.942>Lyrics by：A. Writer<00:02.500>
            [00:10.950]<00:10.950>Headlights <00:11.500>on<00:12.000>
            [00:14.100]<00:14.100>Radio <00:14.500>low<00:15.000>
        """, translation = """
            [00:00.459]//
            [00:10.950]空路上的车灯
        """)

        assertEquals(10_950L, PublishedIntroCredits.strip(json))
        assertEquals("[ti:Night Drive]\n[00:10.950]Headlights on the empty road\n[00:14.100]Radio low",
            json.getString("lyric"))
        assertEquals("[00:10.950]<00:10.950>Headlights <00:11.500>on<00:12.000>\n" +
            "[00:14.100]<00:14.100>Radio <00:14.500>low<00:15.000>", json.getString("rawLyric"))
        assertEquals("[00:10.950]空路上的车灯", json.getString("translationLyric"))
    }

    @Test fun kugouCreditsSpreadOverTheIntroAreRemovedForSpotifyVersionTitles() {
        val json = payload("Waiting Room - Single Version", "Mara Vey", """
            [00:00.000]Waiting Room - Mara Vey
            [00:16.480]Written by：D. Writer/E. Writer
            [00:32.977]Clock on the wall keeps time
            [00:35.847]Nobody calls my name
        """)

        assertEquals(32_977L, PublishedIntroCredits.strip(json))
        assertEquals("[00:32.977]Clock on the wall keeps time\n[00:35.847]Nobody calls my name", json.getString("lyric"))
    }

    @Test fun lyricsWithoutCreditsStayUntouched() {
        val json = payload("Waiting Room", "Mara Vey", """
            [00:00.400]Waiting room - that's where I stay
            [00:04.000]Nobody calls my name
        """)
        val before = json.toString()

        assertNull(PublishedIntroCredits.strip(json))
        assertEquals(before, json.toString())
    }

    @Test fun repeatedTimestampsKeepOnlyTheSungOnes() {
        assertEquals("[00:20.000]Chorus\nVerse\n[ar:X]",
            PublishedIntroCredits.dropBefore("[00:01.00][00:20.000]Chorus\n[00:02.5]Credit\nVerse\n[ar:X]", 10_000L))
    }

    @Test fun publishPolicyRemovesCreditsFromTheBridgeLane() {
        val json = payload("Waiting Room - 2021 Remaster", "Mara Vey", """
            [00:00.000]Waiting Room - Mara Vey
            [00:00.300]Lyrics by：D. Writer
            [00:00.600]Composed by：E. Writer
            [00:05.000]Clock on the wall keeps time
        """, raw = """
            [00:00.000]<00:00.000>Waiting Room - Mara Vey<00:00.300>
            [00:00.300]<00:00.300>Lyrics by：D. Writer<00:00.600>
            [00:00.600]<00:00.600>Composed by：E. Writer<00:01.000>
            [00:05.000]<00:05.000>Clock <00:05.400>on the wall<00:06.000>
        """)

        UniversalLyricPayloadPolicy.apply(json, wordTiming = true, rawLyric = true, translation = true)

        assertEquals("[00:05.000]Clock on the wall keeps time", json.getString("lyric"))
        assertEquals("[00:05.000]<00:05.000>Clock <00:05.400>on the wall<00:06.000>", json.getString("rawLyric"))
    }
}
