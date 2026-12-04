package io.github.andrealtb.coloroslyrics.provider.universal

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class AiTranslationQueue<Key : Any>(private val onChanged: () -> Unit = {}) : AutoCloseable {
    private val worker = ThreadPoolExecutor(10, 10, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue()) { runnable ->
        Thread(runnable, "ColorLyric-AI").apply { isDaemon = true }
    }
    private val pending = LinkedHashSet<Key>()

    fun snapshot(): List<Key> = synchronized(pending) { pending.toList() }

    fun submit(key: Key, translate: () -> Unit): Boolean {
        if (!synchronized(pending) { pending.add(key) }) return false
        try {
            worker.execute {
                try {
                    translate()
                } finally {
                    synchronized(pending) { pending.remove(key) }
                    onChanged()
                }
            }
        } catch (_: RejectedExecutionException) {
            synchronized(pending) { pending.remove(key) }
            return false
        }
        onChanged()
        return true
    }

    override fun close() {
        worker.shutdown()
    }

    /** Stops taking work and drops queued translations; running requests finish (hot reload). */
    fun cancel() {
        worker.shutdown()
        worker.queue.clear()
        synchronized(pending) { pending.clear() }
    }
}
