package shop.terramoor.github.io.systemui

import org.junit.Assert.assertEquals
import org.junit.Test

class NoLyricsWaitTest {
    @Test
    fun onlyAPlayerKnownToBeUnsearchedSkipsTheWait() {
        val searched = setOf("music")
        assertEquals(0L, noLyricsWaitMs("video", searched, 0L))
        assertEquals(0L, noLyricsWaitMs("video", emptySet(), 0L))
        assertEquals(3_000L, noLyricsWaitMs("music", searched, 1_000L))
        assertEquals(0L, noLyricsWaitMs("music", searched, 5_000L))
    }

    @Test
    fun anUnknownListKeepsTheWaitForEveryPlayer() {
        assertEquals(4_000L, noLyricsWaitMs("video", null, 0L))
        assertEquals(0L, noLyricsWaitMs("video", null, 4_000L))
    }
}
