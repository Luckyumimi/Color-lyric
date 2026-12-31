package io.github.andrealtb.coloroslyrics.provider.universal.cache

import io.github.andrealtb.coloroslyrics.provider.universal.UniversalLyricPayloadPolicy
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsConfig
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsTranslator
import org.json.JSONObject

internal data class CachedAiTranslation(val key: String, val payload: JSONObject, val text: String?) {
    companion object {
        fun find(
            cache: LyricCacheDatabase, key: String, config: AiLyricsConfig, language: String,
            lines: List<AiLyricsTranslator.Line>, title: String, artist: String,
        ): CachedAiTranslation? {
            fun result(storedKey: String, payload: JSONObject): CachedAiTranslation? {
                if (payload.optBoolean(LyricCacheDatabase.ALREADY_TARGET_LANGUAGE)) {
                    return CachedAiTranslation(storedKey, payload, null)
                }
                val text = AiLyricsTranslator.retimeCachedTranslation(lines, payload.optString("translationLyric"))
                    ?: return null
                return CachedAiTranslation(storedKey, payload, text)
            }

            cache.getTranslationResult(key)?.let { result(key, it) }?.let { return it }
            val legacyKey = AiLyricsTranslator.legacyCacheKey(config, language, lines)
            cache.getTranslationResult(legacyKey)?.let { result(legacyKey, it) }?.let { return it }
            // Old entries with original lyrics can be matched across timing changes. Recompute the
            // old key to verify the endpoint, prompt, model and language without storing secrets.
            return cache.findLegacyTranslation(title, artist) { storedKey, payload ->
                val oldLines = AiLyricsTranslator.lines(
                    UniversalLyricPayloadPolicy.stripWordTiming(payload.optString("lyric")),
                )
                if (oldLines.size != lines.size || lines.indices.any { oldLines[it].text != lines[it].text } ||
                    storedKey != AiLyricsTranslator.legacyCacheKey(config, language, oldLines)) {
                    null
                } else result(storedKey, payload)
            }
        }
    }
}
