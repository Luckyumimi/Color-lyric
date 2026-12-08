package shop.terramoor.github.io.settings

import android.content.SharedPreferences
import org.json.JSONObject
import java.io.InputStream

internal object CapsuleBackup {
    private const val FORMAT = "terramoor.settings"
    private const val VERSION = 20
    private const val MAX_BYTES = 16 * 1024
    const val TRANSLATION_HELP_HIDDEN = "translation_help_hidden"

    data class Snapshot(val settings: CapsuleSettings, val translationHelpHidden: Boolean?)

    fun encode(settings: CapsuleSettings, translationHelpHidden: Boolean = false): String {
        val data = JSONObject()
            .put(CapsuleSettings.ENABLED, settings.enabled)
            .put(CapsuleSettings.DOUBLE_LINE, settings.doubleLine)
            .put(CapsuleSettings.SECOND_ROW_CONTENT, settings.secondRowContent.name)
            .put(CapsuleSettings.SWAP_TRANSLATION, settings.swapTranslation)
            .put(CapsuleSettings.WORD_LYRICS, settings.wordLyrics)
            .put(CapsuleSettings.WORD_LIFT, settings.wordLift)
            .put(CapsuleSettings.LYRIC_BOLD, settings.lyricBold)
            .put(CapsuleSettings.JAPANESE_LYRIC_FONT, settings.japaneseLyricFont)
            .put(CapsuleSettings.CAMERA_WORD_AVOIDANCE, settings.cameraWordAvoidance)
            .put(CapsuleSettings.INTRO_DOTS, settings.introDots)
            .put(CapsuleSettings.NATIVE_MEDIA_PACKAGES, settings.nativeMediaPackages.sorted().joinToString(","))
            .put(CapsuleSettings.MISSING_PRONUNCIATION_MODE, settings.missingPronunciationMode.name)
            .put(CapsuleSettings.MISSING_TRANSLATION_MODE, settings.missingTranslationMode.name)
            .put(CapsuleSettings.FALLBACK_SINGLE_LINE_EXPAND, settings.fallbackSingleLineExpand)
            .put(CapsuleSettings.ARTWORK, settings.artwork)
            .put(CapsuleSettings.LYRIC_TINT_ENABLED, settings.lyricTintEnabled)
            .put(CapsuleSettings.LYRIC_TINT_MODE, settings.lyricTintMode.name)
            .put(CapsuleSettings.SHOW_COVER, settings.showCover)
            .put(CapsuleSettings.SHOW_WAVEFORM, settings.showWaveform)
            .put(CapsuleSettings.BORDER_PROGRESS, settings.borderProgress)
            .put(CapsuleSettings.BORDER_PROGRESS_FOLLOW_TINT, settings.borderProgressFollowTint)
            .put(CapsuleSettings.BORDER_PROGRESS_KEEP_NATIVE_ON_DARK, settings.borderProgressKeepNativeOnDark)
            .put(CapsuleSettings.BORDER_PROGRESS_START, settings.borderProgressStart.name)
            .put(CapsuleSettings.BORDER_PROGRESS_HDR, settings.borderProgressHdr)
            .put(CapsuleSettings.LYRIC_ALIGNMENT, settings.lyricAlignment.name)
            .put(CapsuleSettings.CAMERA_FADE, settings.cameraFade)
            .put(CapsuleSettings.TRUE_FULL_SCREEN, settings.trueFullScreen)
            .put(CapsuleSettings.HDR_LYRIC_HIGHLIGHT, settings.hdrLyricHighlight)
            .put(CapsuleSettings.HDR_SECOND_ROW, settings.hdrSecondRow)
            .put(CapsuleSettings.HDR_FIRST_ROW, settings.hdrFirstRow)
            .put(CapsuleSettings.HDR_TRACK_INFO, settings.hdrTrackInfo)
            .put(CapsuleSettings.HDR_BACKGROUND, settings.hdrBackground)
            .put(CapsuleSettings.HDR_COUNTDOWN, settings.hdrCountdown)
            .put(CapsuleSettings.MOTION, settings.motion.name)
            .put(CapsuleSettings.NO_LYRICS, settings.noLyricsMode.name)
            .put(CapsuleSettings.PAUSE_BEHAVIOR, settings.pauseBehavior.name)
            .put(CapsuleSettings.PAUSE_TRACK_INFO_SCROLL, settings.pauseTrackInfoScroll)
            .put(CapsuleSettings.COS16_AOD_LYRICS, settings.cos16AodLyrics)
            .put(CapsuleSettings.COS16_AOD_UNLOCK_WHITELIST, settings.cos16AodUnlockWhitelist)
        CapsuleTuning.entries.forEach { data.put(it.key, settings[it]) }
        val appPreferences = JSONObject().put(TRANSLATION_HELP_HIDDEN, translationHelpHidden)
        return JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("settings", data).put("app_preferences", appPreferences).toString(2)
    }

    fun decode(input: InputStream): CapsuleSettings = decodeSnapshot(input).settings

    fun decodeSnapshot(input: InputStream): Snapshot {
        val bytes = input.readNBytes(MAX_BYTES + 1)
        require(bytes.size <= MAX_BYTES)
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val version = root.opt("version") as? Int
        require(root.opt("format") == FORMAT && version != null && version in 1..VERSION)
        val data = root.getJSONObject("settings")
        fun flag(key: String) = data.get(key) as? Boolean ?: error("Invalid setting")
        val tuning = CapsuleTuning.entries.associateWith { option ->
            if (version == 7 && option == CapsuleTuning.TINT_STRENGTH) {
                return@associateWith CapsuleSettings.migrateTintStrength(
                    data.getInt(CapsuleSettings.LEGACY_FIRST_ROW_TINT), data.getInt(CapsuleSettings.LEGACY_SECOND_ROW_TINT),
                )
            }
            if (version < option.since) return@associateWith option.default
            if (version < 3 && option == CapsuleTuning.ISLAND_WIDTH) return@associateWith 202 // Historical width for backups before v3.
            // Older backups and settings broadcasts may omit sliders added without a version bump.
            if (!data.has(option.key) && (option == CapsuleTuning.HDR_LYRIC_BRIGHTNESS ||
                    option == CapsuleTuning.LYRIC_DELAY || option == CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS ||
                    option == CapsuleTuning.CAMERA_CLEARANCE)) {
                return@associateWith option.default
            }
            if (option == CapsuleTuning.LYRIC_DELAY) return@associateWith option.normalize(data.getInt(option.key))
            // Backups created before the blur limit was lowered may contain values up to 24.
            if (option == CapsuleTuning.BLUR) {
                val value = (data.get(option.key) as? Int)?.takeIf { it in 0..24 } ?: error("Invalid tuning")
                return@associateWith option.normalize(value)
            }
            (data.get(option.key) as? Int)?.takeIf { it in option.range && option.normalize(it) == it }
                ?: error("Invalid tuning")
        }
        val lyrics = if (version < 6) {
            CapsuleSettings(doubleLine = flag(CapsuleSettings.LEGACY_TRANSLATION), wordLyrics = false, introDots = false)
        } else CapsuleSettings(
            doubleLine = flag(CapsuleSettings.DOUBLE_LINE),
            secondRowContent = SecondRowContent.valueOf(data.getString(CapsuleSettings.SECOND_ROW_CONTENT)),
            swapTranslation = if (version >= 12) flag(CapsuleSettings.SWAP_TRANSLATION) else false,
            wordLyrics = version >= 13 && flag(CapsuleSettings.WORD_LYRICS),
            wordLift = data.opt(CapsuleSettings.WORD_LIFT) as? Boolean ?: true,
            lyricBold = version < 16 || flag(CapsuleSettings.LYRIC_BOLD),
            japaneseLyricFont = version >= 15 && flag(CapsuleSettings.JAPANESE_LYRIC_FONT),
            cameraWordAvoidance = version >= 13 && flag(CapsuleSettings.CAMERA_WORD_AVOIDANCE),
            introDots = version >= 13 && flag(CapsuleSettings.INTRO_DOTS),
            nativeMediaPackages = decodeNativeMediaPackages(data.optString(CapsuleSettings.NATIVE_MEDIA_PACKAGES)),
            missingPronunciationMode = MissingTranslationMode.entries.firstOrNull {
                it.name == data.optString(CapsuleSettings.MISSING_PRONUNCIATION_MODE)
            } ?: MissingTranslationMode.SINGLE_LINE,
            missingTranslationMode = MissingTranslationMode.valueOf(data.getString(CapsuleSettings.MISSING_TRANSLATION_MODE)),
            fallbackSingleLineExpand = flag(CapsuleSettings.FALLBACK_SINGLE_LINE_EXPAND),
        )
        val storedTintMode = if (version >= 7) data.getString(CapsuleSettings.LYRIC_TINT_MODE)
            else CapsuleSettings.LEGACY_WHITE_TINT
        val legacyTintDisabled = version < 9 && storedTintMode == CapsuleSettings.LEGACY_WHITE_TINT
        val settings = lyrics.copy(
            enabled = flag(CapsuleSettings.ENABLED),
            artwork = flag(CapsuleSettings.ARTWORK),
            lyricTintEnabled = if (version >= 9) flag(CapsuleSettings.LYRIC_TINT_ENABLED) else !legacyTintDisabled,
            lyricTintMode = if (legacyTintDisabled) LyricTintMode.OKLCH
                else LyricTintMode.fromStored(storedTintMode) ?: error("Invalid lyric tint mode"),
            showCover = if (version < 5) true else flag(CapsuleSettings.SHOW_COVER),
            showWaveform = if (version < 5) true else flag(CapsuleSettings.SHOW_WAVEFORM),
            borderProgress = data.opt(CapsuleSettings.BORDER_PROGRESS) as? Boolean ?: false,
            borderProgressFollowTint = data.opt(CapsuleSettings.BORDER_PROGRESS_FOLLOW_TINT) as? Boolean ?: false,
            borderProgressKeepNativeOnDark = data.opt(CapsuleSettings.BORDER_PROGRESS_KEEP_NATIVE_ON_DARK) as? Boolean ?: false,
            borderProgressStart = if (data.has(CapsuleSettings.BORDER_PROGRESS_START)) {
                BorderProgressStart.valueOf(data.getString(CapsuleSettings.BORDER_PROGRESS_START))
            } else BorderProgressStart.TOP_CENTER,
            borderProgressHdr = data.opt(CapsuleSettings.BORDER_PROGRESS_HDR) as? Boolean ?: false,
            lyricAlignment = if (version < 3) LyricAlignment.CENTER
            else LyricAlignment.valueOf(data.getString(CapsuleSettings.LYRIC_ALIGNMENT)),
            cameraFade = flag(CapsuleSettings.CAMERA_FADE),
            trueFullScreen = data.opt(CapsuleSettings.TRUE_FULL_SCREEN) as? Boolean ?: lyrics.trueFullScreen,
            hdrLyricHighlight = data.opt(CapsuleSettings.HDR_LYRIC_HIGHLIGHT) as? Boolean ?: lyrics.hdrLyricHighlight,
            hdrSecondRow = data.opt(CapsuleSettings.HDR_SECOND_ROW) as? Boolean ?: lyrics.hdrSecondRow,
            hdrFirstRow = data.opt(CapsuleSettings.HDR_FIRST_ROW) as? Boolean ?: lyrics.hdrFirstRow,
            hdrTrackInfo = data.opt(CapsuleSettings.HDR_TRACK_INFO) as? Boolean ?: lyrics.hdrTrackInfo,
            hdrBackground = data.opt(CapsuleSettings.HDR_BACKGROUND) as? Boolean ?: lyrics.hdrBackground,
            hdrCountdown = data.opt(CapsuleSettings.HDR_COUNTDOWN) as? Boolean ?: lyrics.hdrCountdown,
            motion = LineMotion.fromStored(data.getString(CapsuleSettings.MOTION)) ?: error("Invalid line motion"),
            noLyricsMode = NoLyricsMode.valueOf(data.getString(CapsuleSettings.NO_LYRICS)),
            pauseBehavior = if (version >= 14) PauseBehavior.valueOf(data.getString(CapsuleSettings.PAUSE_BEHAVIOR))
            else lyrics.pauseBehavior,
            pauseTrackInfoScroll = data.opt(CapsuleSettings.PAUSE_TRACK_INFO_SCROLL) as? Boolean ?: false,
            cos16AodLyrics = if (version >= 17) flag(CapsuleSettings.COS16_AOD_LYRICS) else true,
            cos16AodUnlockWhitelist = if (version >= 17) flag(CapsuleSettings.COS16_AOD_UNLOCK_WHITELIST) else true,
            tuning = tuning,
        )
        val helpHidden = if (version < 10) null else {
            root.getJSONObject("app_preferences").get(TRANSLATION_HELP_HIDDEN) as? Boolean
                ?: error("Invalid app preference")
        }
        return Snapshot(settings, helpHidden)
    }
}

internal fun SharedPreferences.Editor.writeLyricSettings(settings: CapsuleSettings) {
    putBoolean(CapsuleSettings.DOUBLE_LINE, settings.doubleLine)
    putString(CapsuleSettings.SECOND_ROW_CONTENT, settings.secondRowContent.name)
    putBoolean(CapsuleSettings.SWAP_TRANSLATION, settings.swapTranslation)
    putBoolean(CapsuleSettings.WORD_LYRICS, settings.wordLyrics)
    putBoolean(CapsuleSettings.WORD_LIFT, settings.wordLift)
    putBoolean(CapsuleSettings.LYRIC_BOLD, settings.lyricBold)
    putBoolean(CapsuleSettings.JAPANESE_LYRIC_FONT, settings.japaneseLyricFont)
    putBoolean(CapsuleSettings.CAMERA_WORD_AVOIDANCE, settings.cameraWordAvoidance)
    putBoolean(CapsuleSettings.INTRO_DOTS, settings.introDots)
    putString(CapsuleSettings.NATIVE_MEDIA_PACKAGES, settings.nativeMediaPackages.sorted().joinToString(","))
    putString(CapsuleSettings.MISSING_PRONUNCIATION_MODE, settings.missingPronunciationMode.name)
    putString(CapsuleSettings.MISSING_TRANSLATION_MODE, settings.missingTranslationMode.name)
    putBoolean(CapsuleSettings.FALLBACK_SINGLE_LINE_EXPAND, settings.fallbackSingleLineExpand)
    remove(CapsuleSettings.LEGACY_TRANSLATION)
}

internal fun SharedPreferences.Editor.writeSettings(settings: CapsuleSettings) {
    putBoolean(CapsuleSettings.ENABLED, settings.enabled)
    writeLyricSettings(settings)
    putBoolean(CapsuleSettings.ARTWORK, settings.artwork)
    putBoolean(CapsuleSettings.LYRIC_TINT_ENABLED, settings.lyricTintEnabled)
    putString(CapsuleSettings.LYRIC_TINT_MODE, settings.lyricTintMode.name)
    putBoolean(CapsuleSettings.SHOW_COVER, settings.showCover)
    putBoolean(CapsuleSettings.SHOW_WAVEFORM, settings.showWaveform)
    putBoolean(CapsuleSettings.BORDER_PROGRESS, settings.borderProgress)
    putBoolean(CapsuleSettings.BORDER_PROGRESS_FOLLOW_TINT, settings.borderProgressFollowTint)
    putBoolean(CapsuleSettings.BORDER_PROGRESS_KEEP_NATIVE_ON_DARK, settings.borderProgressKeepNativeOnDark)
    putString(CapsuleSettings.BORDER_PROGRESS_START, settings.borderProgressStart.name)
    putBoolean(CapsuleSettings.BORDER_PROGRESS_HDR, settings.borderProgressHdr)
    remove("camera_shape") // Retired in version 4.
    remove("camera_fade_radius")
    remove("single_line_switch_mode")
    remove("double_line_switch_mode")
    remove("intro_dot_size")
    putString(CapsuleSettings.LYRIC_ALIGNMENT, settings.lyricAlignment.name)
    putBoolean(CapsuleSettings.CAMERA_FADE, settings.cameraFade)
    putBoolean(CapsuleSettings.TRUE_FULL_SCREEN, settings.trueFullScreen)
    putBoolean(CapsuleSettings.HDR_LYRIC_HIGHLIGHT, settings.hdrLyricHighlight)
    putBoolean(CapsuleSettings.HDR_SECOND_ROW, settings.hdrSecondRow)
    putBoolean(CapsuleSettings.HDR_FIRST_ROW, settings.hdrFirstRow)
    putBoolean(CapsuleSettings.HDR_TRACK_INFO, settings.hdrTrackInfo)
    putBoolean(CapsuleSettings.HDR_BACKGROUND, settings.hdrBackground)
    putBoolean(CapsuleSettings.HDR_COUNTDOWN, settings.hdrCountdown)
    putString(CapsuleSettings.MOTION, settings.motion.name)
    putString(CapsuleSettings.NO_LYRICS, settings.noLyricsMode.name)
    putString(CapsuleSettings.PAUSE_BEHAVIOR, settings.pauseBehavior.name)
    putBoolean(CapsuleSettings.PAUSE_TRACK_INFO_SCROLL, settings.pauseTrackInfoScroll)
    putBoolean(CapsuleSettings.COS16_AOD_LYRICS, settings.cos16AodLyrics)
    putBoolean(CapsuleSettings.COS16_AOD_UNLOCK_WHITELIST, settings.cos16AodUnlockWhitelist)
    CapsuleSettings.retiredTintKeys.forEach { remove(it) }
    CapsuleTuning.entries.forEach { putInt(it.key, settings[it]) }
}
