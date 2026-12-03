package io.github.andrealtb.coloroslyrics.provider.universal

import org.json.JSONObject

internal object UniversalMetadataOverlayPolicy {
    private const val UNIVERSAL_REMARK = "[ColorLyricBuiltin]"
    private const val UNIVERSAL_PROVIDER =
        "shop.terramoor.github.io.builtinlyrics"

    fun shouldPreserveExisting(existingLyricInfo: String?, force: Boolean): Boolean {
        if (force || existingLyricInfo == null) return false
        return !existingLyricInfo.contains(UNIVERSAL_REMARK) &&
            !existingLyricInfo.contains(UNIVERSAL_PROVIDER)
    }

    /**
     * Labels Color lyric's own payload with the title and artist of the track it is published for.
     *
     * A source may match the recording under another catalogue title ("Song (Edit)", a Japanese
     * store's "Song (クリーン・ヴァージョン)", "It’s" for "It's"). SystemUI compares `songName` with the
     * playing title and drops payloads that differ, so it must name the playing track.
     */
    fun forTrack(payload: String, title: String?, artist: String?): String {
        if (title.isNullOrBlank() || !payload.contains(UNIVERSAL_REMARK) && !payload.contains(UNIVERSAL_PROVIDER)) return payload
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return payload
        val sameArtist = artist.isNullOrBlank() || json.optString("artist") == artist
        if (json.optString("songName") == title && sameArtist) return payload
        json.put("songName", title)
        if (!artist.isNullOrBlank()) json.put("artist", artist)
        return json.toString()
    }
}
