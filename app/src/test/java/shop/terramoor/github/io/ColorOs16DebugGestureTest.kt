package shop.terramoor.github.io

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import shop.terramoor.github.io.settings.ColorOs16DebugGesture

class ColorOs16DebugGestureTest {
    @Test
    fun togglesOnEveryFifthConsecutiveTap() {
        val gesture = ColorOs16DebugGesture()
        repeat(2) { sequence ->
            val start = sequence * 500L
            repeat(4) { assertFalse(gesture.tap(start + it * 100L)) }
            assertTrue(gesture.tap(start + 400L))
        }
    }

    @Test
    fun tooLongBetweenTapsStartsAnewSequence() {
        val gesture = ColorOs16DebugGesture()
        repeat(4) { assertFalse(gesture.tap(it * 100L)) }
        repeat(4) { assertFalse(gesture.tap(2_000L + it * 100L)) }
        assertTrue(gesture.tap(2_400L))
    }
}
