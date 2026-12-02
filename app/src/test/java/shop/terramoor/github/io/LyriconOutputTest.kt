package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.session.PlaybackStates
import io.github.andrealtb.coloroslyrics.provider.universal.session.TrackDescriptor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import shop.terramoor.github.io.lyrics.provider.toLyriconSong

class LyriconOutputTest {
    private val track = TrackDescriptor(
        userId = 0, ownerPackage = "player", sessionInstanceId = "session", hostMediaId = null,
        title = "Song", artist = "Artist", album = null, durationMs = 5_000,
        metadataRevision = 1, trackGeneration = 2, titlePolluted = false, rawTitle = "Song",
        playbackState = PlaybackStates.PLAYING, playing = true,
    )

    @Test fun exportsWordTimingWithSeparateTranslationAndPronunciation() {
        val payload = JSONObject().put("songName", "Song").put("artist", "Artist")
            .put("rawLyric", "[00:01.000]<00:01.000>光<00:01.500>る<00:02.000>")
            .put("translationLyric", "[00:01.000]Shine")
            .put("pronunciationLyric", "[00:01.000]hikaru")
        val song = requireNotNull(toLyriconSong(track, "Song", "Artist", payload.toString()))
        val line = song.lyrics.orEmpty().single()
        assertEquals("player:session:2", song.id)
        assertEquals("光る", line.text)
        assertEquals("Shine", line.translation)
        assertEquals("hikaru", line.roma)
        assertEquals(listOf("光", "る"), line.words.orEmpty().map { it.text })
        assertEquals(listOf(1_000L, 1_500L), line.words.orEmpty().map { it.begin })
        assertEquals(listOf(1_500L, 2_000L), line.words.orEmpty().map { it.end })
    }

    @Test fun rejectsPriorSongAndExplicitNoLyrics() {
        val prior = JSONObject().put("songName", "Previous").put("lyric", "[00:01.000]Previous lyrics")
        assertNull(toLyriconSong(track, "Song", "Artist", prior.toString()))
        val miss = JSONObject().put("songName", "Song").put("noLyric", true)
        assertNull(toLyriconSong(track, "Song", "Artist", miss.toString()))
    }
}
