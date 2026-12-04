package io.github.andrealtb.coloroslyrics.provider.universal

import org.json.JSONObject
import io.github.andrealtb.coloroslyrics.provider.universal.api.LyricsSourceAggregator.SourceId
import io.github.andrealtb.coloroslyrics.provider.universal.api.WordTimedLyricConverter

/** Direct-player results must not masquerade as network results after changing modes. */
internal object UniversalCacheSourcePolicy {
    const val KIND_KEY = "colorLyricCacheKind"
    const val PLAYER = "player"
    const val NETWORK = "network"
    private const val POLICY_KEY = "colorLyricSearchPolicy"

    data class SearchPolicy(val sources: List<SourceId>, val wordTiming: Boolean, val ttmlFirst: Boolean) {
        private val suffix = "$wordTiming:$ttmlFirst:${sources.joinToString(",") { it.name }}"
        private val stamp = "4:$suffix"

        fun record(json: JSONObject) { json.put(POLICY_KEY, stamp) }

        fun accepts(raw: String): Boolean {
            if (!canUse(raw, directMode = false)) return false
            val json = JSONObject(raw)
            val cachedStamp = json.optString(POLICY_KEY)
            val safeOldWord = cachedStamp in setOf("2:$suffix", "3:$suffix") &&
                WordTimedLyricConverter.hasRealWordTiming(json.optString("rawLyric"))
            if (json.optBoolean("noLyric") || (cachedStamp != stamp && !safeOldWord)) return false
            val source = json.optString("source")
            return sources.any {
                when (it) {
                    SourceId.APPLE_MUSIC -> source in setOf("universal/apple-music", "apple-music/official",
                        "universal/better_lyrics", "universal/paxsenix/apple_music")
                    else -> source == "universal/${it.name.lowercase()}"
                }
            }
        }
    }

    fun canUse(payload: String, directMode: Boolean): Boolean {
        if (directMode) return true
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return false
        return when (json.optString(KIND_KEY)) {
            PLAYER -> false
            NETWORK -> true
            else -> {
                val source = json.optString("source")
                if (source.startsWith("player/")) false
                else json.optString("provider") == "shop.terramoor.github.io.builtinlyrics" ||
                    json.optString("remark").contains("[ColorLyricBuiltin]")
            }
        }
    }
}

internal object CachedTrackVersion {
    fun keyPart(value: String): String = "${value.length}:$value"

    fun key(album: String?, durationMs: Long?): String =
        keyPart(album.orEmpty().trim().lowercase()) + "|${durationMs ?: 0L}"

    fun matches(album: String?, durationMs: Long?, savedAlbum: String?, savedDurationMs: Long?): Boolean {
        if (!album.isNullOrBlank() && !savedAlbum.isNullOrBlank() &&
            !album.trim().equals(savedAlbum.trim(), ignoreCase = true)) return false
        if (durationMs == null || durationMs <= 0L || savedDurationMs == null || savedDurationMs <= 0L) return false
        return kotlin.math.abs(durationMs - savedDurationMs) <= 1_000L
    }

    fun matches(payload: JSONObject, album: String?, durationMs: Long?): Boolean =
        matches(album, durationMs, payload.optString("album"), payload.optLong("durationMs"))
}
