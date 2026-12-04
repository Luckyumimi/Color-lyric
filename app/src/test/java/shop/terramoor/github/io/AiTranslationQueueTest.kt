package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.AiTranslationQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AiTranslationQueueTest {
    @Test fun queuedSongsKeepTheirOwnResultWhenPlaybackMovesOn() {
        AiTranslationQueue<Int>().use { queue ->
            val unblock = CountDownLatch(1)
            val allCompleted = CountDownLatch(16)
            val started = CountDownLatch(10)
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val saved = ConcurrentLinkedQueue<Int>()
            try {
                for (song in 1..16) assertTrue(queue.submit(song) {
                    val running = active.incrementAndGet()
                    peak.updateAndGet { maxOf(it, running) }
                    started.countDown()
                    check(unblock.await(4, TimeUnit.SECONDS))
                    saved.add(song)
                    active.decrementAndGet()
                    allCompleted.countDown()
                })
                assertTrue(started.await(4, TimeUnit.SECONDS))
                assertFalse(queue.submit(1) { error("Duplicate pending request") })
            } finally {
                unblock.countDown()
            }
            assertTrue(allCompleted.await(4, TimeUnit.SECONDS))
            assertEquals((1..16).toSet(), saved.toSet())
            assertEquals(10, peak.get())
        }
    }

    @Test fun cancelDropsQueuedSongsButLetsTheRunningOnesFinish() {
        val queue = AiTranslationQueue<Int>()
        val started = CountDownLatch(10)
        val unblock = CountDownLatch(1)
        val finished = CountDownLatch(10)
        val saved = ConcurrentLinkedQueue<Int>()
        for (song in 1..10) assertTrue(queue.submit(song) {
                started.countDown()
                check(unblock.await(4, TimeUnit.SECONDS))
                saved.add(song)
                finished.countDown()
            })
        assertTrue(started.await(4, TimeUnit.SECONDS))
        for (song in 11..15) assertTrue(queue.submit(song) { saved.add(song) })
        queue.cancel()
        assertTrue(queue.snapshot().isEmpty())
        assertFalse(queue.submit(16) { saved.add(16) })
        unblock.countDown()
        assertTrue(finished.await(4, TimeUnit.SECONDS))
        assertEquals((1..10).toSet(), saved.toSet())
    }
}
