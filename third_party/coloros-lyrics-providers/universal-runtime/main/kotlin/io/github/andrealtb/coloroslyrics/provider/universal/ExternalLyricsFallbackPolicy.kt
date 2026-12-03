package io.github.andrealtb.coloroslyrics.provider.universal

import io.github.andrealtb.coloroslyrics.provider.universal.session.TrackDescriptor
import shop.terramoor.github.io.lyrics.LyricPayload

internal object ExternalLyricsFallbackPolicy {
    fun hasTimedLyrics(payload: String?, track: TrackDescriptor): Boolean =
        LyricPayload.inspect(payload, track.title, false, track.artist).timeline != null

    fun sameTrack(original: TrackDescriptor, selected: TrackDescriptor): Boolean =
        selected.sessionInstanceId == original.sessionInstanceId &&
            selected.trackGeneration == original.trackGeneration &&
            selected.ownerPackage == original.ownerPackage &&
            selected.title == original.title &&
            (original.artist.isNullOrBlank() || selected.artist == original.artist)
}
