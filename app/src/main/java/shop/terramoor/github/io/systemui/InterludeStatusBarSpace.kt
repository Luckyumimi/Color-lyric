package shop.terramoor.github.io.systemui

/** Retains the native reservation only while this capsule owns the compact interlude. */
internal class InterludeStatusBarSpace {
    private var originalWidth: Int? = null
    private var publishedWidth: Int? = null

    fun update(compact: Boolean, targetWidth: Int?, fullWidth: Int?, readWidth: () -> Int,
               publish: (Int, String) -> Unit): Int? {
        val previous = originalWidth
        if (!compact && previous == null) return null
        val current = readWidth()
        if (!compact) {
            val restored = previous.takeIf { current == publishedWidth }
            if (restored != null) publish(restored, "terramoor_interlude_end")
            originalWidth = null
            publishedWidth = null
            return restored
        }

        val viewport = targetWidth?.takeIf { it > 0 } ?: return null
        // Remember the newest native width. Zero means the system released the reservation.
        if (current <= 0 || current != publishedWidth && current <= viewport) {
            originalWidth = null
            publishedWidth = null
            return null
        }
        val native = if (current == publishedWidth) originalWidth ?: current else current
        // Preserve the OEM margin outside the full-size capsule.
        val margin = fullWidth?.let { (native - it).coerceAtLeast(0) } ?: 0
        val target = (viewport + margin).coerceAtMost(native)
        if (current == target) return null
        originalWidth = native
        publish(target, "terramoor_interlude")
        publishedWidth = target
        return target
    }
}
