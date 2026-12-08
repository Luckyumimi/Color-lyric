package shop.terramoor.github.io

import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import shop.terramoor.github.io.lyrics.provider.CentralLyricsListener
import shop.terramoor.github.io.lyrics.provider.ExternalLyricsPublication

@RunWith(Parameterized::class)
class CentralLyricsListenerTest(private val standalone: Boolean) {
    @Test fun bothCentralContractsPublishReplayAndClearTheCurrentSong() {
        val delivered = ArrayList<Pair<String?, ExternalLyricsPublication?>>()
        val listener = CentralLyricsListener { _, provider, publication -> delivered += provider to publication }
        if (standalone) {
            listener.onActiveProviderChanged(io.github.proify.lyricon.subscriber.ProviderInfo("provider", "player"))
        } else {
            listener.onActiveProviderChanged(io.github.proify.lyricon.provider.ProviderInfo("provider", "player"))
        }
        listener.onSongChanged(Song(name = "Song", artist = "Artist", duration = 5_000,
            lyrics = listOf(RichLyricLine(begin = 1_000, end = 3_000, text = "Lyrics"))))
        assertEquals("provider", delivered.last().first)
        val publication = requireNotNull(delivered.last().second)
        assertEquals("player", publication.playerPackage)
        assertEquals("Song", publication.track.title)
        assertEquals("Lyrics", publication.lines.single().text)
        assertEquals(1_000L, publication.lines.single().begin)
        listener.replay()
        assertEquals(publication, delivered.last().second)
        listener.onSongChanged(null)
        assertNull(delivered.last().second)
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "standalone={0}")
        fun contracts() = listOf(arrayOf(false), arrayOf(true))
    }
}
