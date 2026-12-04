package shop.terramoor.github.io.lyrics.provider

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import io.github.andrealtb.coloroslyrics.provider.universal.session.TrackDescriptor
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import shop.terramoor.github.io.lyrics.LyricPayload

internal const val ORIGINAL_LYRICON_PACKAGE = "io.github.proify.lyricon"

/** Sends the current built-in result to the original Lyricon Central in SystemUI. */
internal class LyriconOutput(context: Context, private val modulePackage: String) {
    // The system context may not have an Application. The SDK uses this to register its boot receiver.
    private val context = context.applicationContext ?: object : ContextWrapper(context) {
        override fun getApplicationContext(): Context = this
    }
    private val updates = Channel<Update?>(Channel.CONFLATED)
    private var provider: LyriconProvider? = null
    private var lastUpdate: Update? = null
    private var packageCheckAt = Long.MIN_VALUE
    private var lyriconInstalled = false

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (update in updates) {
                try {
                    publish(update)
                } catch (failure: Exception) {
                    closeProvider()
                    Log.w("Color lyric", "Lyricon output failed", failure)
                } catch (failure: LinkageError) {
                    closeProvider()
                    Log.w("Color lyric", "Lyricon provider ABI mismatch", failure)
                }
            }
        }
    }

    fun submit(update: Update?) { updates.trySend(update) }

    /** Withdraws the current song from Lyricon and ends the output worker (hot reload). */
    fun close() {
        updates.trySend(null)
        updates.close()
    }

    private fun publish(update: Update?) {
        if (update == null || !hasOriginalLyricon()) {
            closeProvider()
            return
        }
        val previous = lastUpdate
        val sameSong = previous != null && previous.track.sessionInstanceId == update.track.sessionInstanceId &&
            previous.track.trackGeneration == update.track.trackGeneration && previous.payload == update.payload &&
            previous.title == update.title && previous.artist == update.artist && previous.track.durationMs == update.track.durationMs
        val current = provider
        val samePlayer = current?.providerInfo?.playerPackageName == update.track.ownerPackage
        val output = if (sameSong && samePlayer) requireNotNull(current) else {
            val song = update.toLyriconSong()
            if (song == null) {
                closeProvider()
                return
            }
            if (!samePlayer) closeProvider()
            val target = provider ?: LyriconFactory.createProvider(
                context = context,
                providerPackageName = modulePackage,
                playerPackageName = update.track.ownerPackage,
                processName = "system_server",
            ).also { provider = it }
            target.player.setSong(song)
            target.player.setDisplayTranslation(true)
            target.player.setDisplayRoma(true)
            target
        }
        if (!sameSong || !samePlayer || previous?.playback != update.playback) {
            output.player.setPlaybackState(update.playback)
        }
        if (!samePlayer) output.register()
        lastUpdate = update
    }

    private fun hasOriginalLyricon(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (packageCheckAt == Long.MIN_VALUE || now - packageCheckAt >= 30_000) {
            lyriconInstalled = try {
                context.packageManager.getApplicationInfo(ORIGINAL_LYRICON_PACKAGE, 0).enabled
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
            packageCheckAt = now
        }
        return lyriconInstalled
    }

    private fun closeProvider() {
        val active = provider
        provider = null
        lastUpdate = null
        if (active != null) {
            runCatching { active.player.setPlaybackState(false) }
            runCatching { active.player.setSong(null) }
            runCatching { active.destroy() }
        }
    }

    data class Update(
        val track: TrackDescriptor,
        val title: String,
        val artist: String,
        val payload: String,
        val playback: PlaybackState,
    )
}

internal fun LyriconOutput.Update.toLyriconSong(): Song? =
    toLyriconSong(track, title, artist, payload)

internal fun toLyriconSong(track: TrackDescriptor, title: String, artist: String, payload: String): Song? {
    val duration = track.durationMs?.coerceAtLeast(0) ?: 0
    val lines = LyricPayload.parse(payload, title, titleChanged = true, artist = artist)?.lines ?: return null
    val lyrics = lines.mapIndexedNotNull { index, line ->
        if (line.text.isBlank()) return@mapIndexedNotNull null
        val begin = line.startMs
        val next = lines.getOrNull(index + 1)?.startMs?.takeIf { it > begin }
        val end = line.endMs?.takeIf { it > begin } ?: next ?: duration.takeIf { it > begin } ?: (begin + 3_000)
        val words = line.words.mapIndexedNotNull wordLoop@ { wordIndex, word ->
            val wordEnd = word.endMs ?: line.words.getOrNull(wordIndex + 1)?.startMs ?: end
            if (word.from !in line.text.indices || word.until !in (word.from + 1)..line.text.length || wordEnd <= word.startMs) {
                return@wordLoop null
            }
            LyricWord(begin = word.startMs, end = wordEnd, duration = wordEnd - word.startMs,
                text = line.text.substring(word.from, word.until))
        }
        RichLyricLine(begin = begin, end = end, duration = end - begin, text = line.text,
            words = words.takeIf { it.isNotEmpty() }, translation = line.translation, roma = line.pronunciation)
    }
    if (lyrics.isEmpty()) return null
    return Song(id = "${track.ownerPackage}:${track.sessionInstanceId}:${track.trackGeneration}", name = title,
        artist = artist, duration = duration, lyrics = lyrics)
}
