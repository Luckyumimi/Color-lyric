package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.ExternalLyricsFallbackPolicy
import io.github.andrealtb.coloroslyrics.provider.universal.session.TrackDescriptor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLyricsFallbackPolicyTest {
    private val track = TrackDescriptor(
        userId = 0, ownerPackage = "player", sessionInstanceId = "session", hostMediaId = "song",
        title = "Song", artist = "Artist", album = null, durationMs = 180_000L, metadataRevision = 1,
        trackGeneration = 3, titlePolluted = false, rawTitle = "Song", playbackState = 3, playing = true,
    )

    @Test fun rejectsLateResultsFromAnotherSongOrSession() {
        assertFalse(ExternalLyricsFallbackPolicy.sameTrack(track, track.copy(trackGeneration = 4)))
        assertFalse(ExternalLyricsFallbackPolicy.sameTrack(track, track.copy(sessionInstanceId = "new")))
        assertFalse(ExternalLyricsFallbackPolicy.sameTrack(track, track.copy(ownerPackage = "other")))
        assertFalse(ExternalLyricsFallbackPolicy.sameTrack(track, track.copy(title = "Other")))
        assertFalse(ExternalLyricsFallbackPolicy.sameTrack(track, track.copy(artist = "Other")))
    }

    @Test fun remainsEligibleAfterPlaybackOrMetadataUpdates() {
        assertTrue(ExternalLyricsFallbackPolicy.sameTrack(track, track.copy(positionMs = 80_000L, metadataRevision = 4)))
        assertTrue(ExternalLyricsFallbackPolicy.sameTrack(track.copy(artist = null), track))
    }
    @Test fun acceptsTimedFallbackPayloadDespiteItsBuiltinMarker() {
        val fetched = org.json.JSONObject().put("songName", "Song").put("artist", "Artist")
            .put("remark", "[ColorLyricBuiltin]").put("lyric", "[00:02]first line\n[00:04]second line")
        assertTrue(ExternalLyricsFallbackPolicy.hasTimedLyrics(fetched.toString(), track))
        assertFalse(ExternalLyricsFallbackPolicy.hasTimedLyrics(fetched.toString(), track.copy(title = "Other")))
        assertFalse(ExternalLyricsFallbackPolicy.hasTimedLyrics(fetched.put("noLyric", true).toString(), track))
    }
}
