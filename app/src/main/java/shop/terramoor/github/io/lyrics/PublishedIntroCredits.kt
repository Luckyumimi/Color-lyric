package shop.terramoor.github.io.lyrics

import org.json.JSONObject

/**
 * Removes the opening title and credit rows (`Song - Artist`, `Lyrics by：…`) from a `lyricInfo`
 * payload before it is published, so every reader starts at the first sung line: the capsule, the
 * Bridge's lock-screen lyrics and the system's own lyric page. The cache keeps the provider's text.
 *
 * The rows are found the same way the capsule finds them ([IntroLyricCredits]); every timed lane
 * then drops the lines that start before the first kept line.
 */
internal object PublishedIntroCredits {
    private val timedLanes = listOf(
        "lyric", "rawLyric", "pronunciationLyric",
        "translationLyric", "translatedLyric", "translateLyric", "transLyric",
        "lyricTranslation", "translationLrc", "transLrc", "translation",
    )
    private val leadingStamps = Regex("""^(?:\[\d{1,4}:\d{2}(?:[.:]\d{1,3})?])+""")
    private val stamp = Regex("""\[(\d{1,4}):(\d{2})(?:[.:](\d{1,3}))?]""")

    /** Returns the start of the first sung line when rows were removed, otherwise null. */
    fun strip(json: JSONObject): Long? {
        if (json.optBoolean("noLyric")) return null
        val timeline = LyricPayload.parse(json.toString(), null, false) ?: return null
        val first = timeline.lines.firstOrNull { it.text.isNotBlank() } ?: return null
        val kept = timeline.withoutIntroCredits.lines.firstOrNull { it.text.isNotBlank() } ?: return null
        if (kept.startMs <= first.startMs) return null
        for (key in timedLanes) {
            val lane = json.opt(key) as? String ?: continue
            if (lane.isNotBlank()) json.put(key, dropBefore(lane, kept.startMs))
        }
        return kept.startMs
    }

    /** Drops the timestamps before [cutMs], and lines left without one. Tags such as `[ti:]` stay. */
    internal fun dropBefore(lane: String, cutMs: Long): String = lane.lineSequence().mapNotNull { line ->
        val stamps = leadingStamps.find(line.trimStart())?.value ?: return@mapNotNull line
        val kept = stamp.findAll(stamps).filter { millis(it) >= cutMs }.joinToString("") { it.value }
        if (kept.isEmpty()) null else kept + line.trimStart().substring(stamps.length)
    }.joinToString("\n")

    private fun millis(match: MatchResult): Long {
        val (minutes, seconds, fraction) = match.destructured
        return (minutes.toLong() * 60 + seconds.toLong()) * 1000 + fraction.padEnd(3, '0').toLong()
    }
}
