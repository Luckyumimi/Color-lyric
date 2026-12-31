package shop.terramoor.github.io.systemui

/** How long a new track may wait for timed lyrics before the capsule goes back to the system. */
private const val NO_LYRICS_NATIVE_DELAY_MS = 4_000L

/**
 * How much longer a track without timed lyrics keeps the lyric pill; 0 restores the native capsule now.
 * [searchedPackages] is null when lyrics may still arrive for any player.
 */
internal fun noLyricsWaitMs(packageName: String, searchedPackages: Set<String>?, elapsedMs: Long): Long =
    if (searchedPackages != null && packageName !in searchedPackages) 0L
    else (NO_LYRICS_NATIVE_DELAY_MS - elapsedMs).coerceAtLeast(0L)
