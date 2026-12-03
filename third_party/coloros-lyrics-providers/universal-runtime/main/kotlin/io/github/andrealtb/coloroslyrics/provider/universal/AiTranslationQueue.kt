package io.github.andrealtb.coloroslyrics.provider.universal

import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

internal class AiTranslationQueue<Key : Any>(private val onChanged: () -> Unit = {}) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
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
}
