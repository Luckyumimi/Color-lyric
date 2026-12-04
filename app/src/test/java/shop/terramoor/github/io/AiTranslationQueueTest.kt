package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.AiTranslationQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AiTranslationQueueTest {
    @Test fun queuedSongsKeepTheirOwnResultWhenPlaybackMovesOn() {
        AiTranslationQueue<Int>().use { queue ->
            val unblock = CountDownLatch(1)
            val allCompleted = CountDownLatch(16)
            val saved = ConcurrentLinkedQueue<Int>()
            try {
                for (song in 1..16) assertTrue(queue.submit(song) {
                    if (song == 1) check(unblock.await(4, TimeUnit.SECONDS))
                    saved.add(song)
                    allCompleted.countDown()
                })
                assertFalse(queue.submit(1) { error("Duplicate pending request") })
            } finally {
                unblock.countDown()
            }
            assertTrue(allCompleted.await(4, TimeUnit.SECONDS))
            assertEquals((1..16).toList(), saved.toList())
        }
    }

    @Test fun cancelDropsQueuedSongsButLetsTheRunningOneFinish() {
        val queue = AiTranslationQueue<Int>()
        val started = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val saved = ConcurrentLinkedQueue<Int>()
        assertTrue(queue.submit(1) {
            started.countDown()
            check(unblock.await(4, TimeUnit.SECONDS))
            saved.add(1)
            finished.countDown()
        })
        assertTrue(started.await(4, TimeUnit.SECONDS))
        for (song in 2..5) assertTrue(queue.submit(song) { saved.add(song) })
        queue.cancel()
        assertTrue(queue.snapshot().isEmpty())
        assertFalse(queue.submit(6) { saved.add(6) })
        unblock.countDown()
        assertTrue(finished.await(4, TimeUnit.SECONDS))
        Thread.sleep(100)
        assertEquals(listOf(1), saved.toList())
    }
}
