package shop.terramoor.github.io.settings

import android.content.SharedPreferences
import kotlin.math.roundToInt

internal enum class CapsuleTuning(
    val key: String, val range: IntRange, val default: Int, val step: Int = 1, val since: Int = 1,
) {
    FIRST_ROW_SIZE("title_size", 9..14, 12),
    SECOND_ROW_SIZE("translation_size", 7..11, 8),
    FIRST_ROW_OPACITY("title_opacity", 50..100, 100, 5),
    SECOND_ROW_OPACITY("translation_opacity", 40..100, 80, 5),
    ISLAND_WIDTH("island_width", 156..202, 170, 2),
    CAMERA_CLEARANCE("camera_clearance", 0..8, 0, since = 20),
    BLUR("artwork_blur", 0..10, 5),
    ARTWORK_DIM("artwork_dim", 0..80, 0, 5),
    TINT_STRENGTH("tint_strength", 25..100, 100, 25, since = 8),
    TEXTURE_BRIGHTNESS("texture_brightness", 0..100, 70, since = 11),
    BORDER_PROGRESS_BRIGHTNESS("border_progress_brightness", 0..100, 65, since = 18),
    TEXTURE_CONTRAST("texture_contrast", 0..200, 100, since = 11),
    TEXTURE_SATURATION("texture_saturation", 0..200, 200, since = 11),
    TEXTURE_BLUR("texture_blur", 0..100, 100, since = 11),
    HDR_LYRIC_BRIGHTNESS("hdr_lyric_brightness", 100..400, 150, 10),
    LYRIC_DELAY("lyric_delay_ms", -3000..3000, 0, 100);

    fun normalize(value: Int): Int {
        val bounded = value.coerceIn(range)
        if (this != TINT_STRENGTH && this != HDR_LYRIC_BRIGHTNESS && this != LYRIC_DELAY) return bounded
        return range.first + ((bounded - range.first) / step.toDouble()).roundToInt() * step
    }
}

internal enum class LyricAlignment { CENTER, LEFT }
internal enum class BorderProgressStart { TOP_CENTER, LEFT_CENTER }
internal enum class LineMotion {
    NONE, UP, FADE;

    companion object {
        fun fromStored(value: String?): LineMotion? =
            if (value == "DOWN") UP else entries.firstOrNull { it.name == value }
    }
}
/** [NATIVE] hands the capsule back to the system when a track still has no timed lyrics after a short wait. */
internal enum class NoLyricsMode { EMPTY, TRACK, NATIVE }
internal enum class PauseBehavior { KEEP_CURRENT, RESTORE_NATIVE }
internal enum class SecondRowContent { TRANSLATION, LYRIC, PRONUNCIATION }
internal enum class LyricSwitchMode { AFTER_END, AT_NEXT_START }
internal enum class MissingTranslationMode { SINGLE_LINE, DOUBLE_LYRICS }
internal enum class LyricTintMode {
    MEDIAN_CUT, WALLPAPER, OKLCH, TEXTURE, GRADIENT;

    companion object {
        fun fromStored(value: String?): LyricTintMode? = when (value) {
            "MEDIAN_CUT", "WALLPAPER", "OKLCH" -> OKLCH
            "TEXTURE" -> TEXTURE
            "GRADIENT" -> GRADIENT
            else -> null
        }
    }
}

internal data class CapsuleSettings(
    val enabled: Boolean = true,
    val doubleLine: Boolean = true,
    val secondRowContent: SecondRowContent = SecondRowContent.TRANSLATION,
    val swapTranslation: Boolean = false,
    val wordLyrics: Boolean = true,
    val wordLift: Boolean = true,
    val lyricBold: Boolean = true,
    val japaneseLyricFont: Boolean = false,
    val customLyricFontId: String? = null,
    val cameraWordAvoidance: Boolean = false,
    val introDots: Boolean = true,
    val nativeMediaPackages: Set<String> = emptySet(),
    val missingPronunciationMode: MissingTranslationMode = MissingTranslationMode.SINGLE_LINE,
    val missingTranslationMode: MissingTranslationMode = MissingTranslationMode.SINGLE_LINE,
    val fallbackSingleLineExpand: Boolean = true,
    val artwork: Boolean = true,
    val lyricTintEnabled: Boolean = true,
    val lyricTintMode: LyricTintMode = LyricTintMode.GRADIENT,
    val showCover: Boolean = true,
    val showWaveform: Boolean = true,
    val borderProgress: Boolean = false,
    val borderProgressFollowTint: Boolean = false,
    val borderProgressKeepNativeOnDark: Boolean = false,
    val borderProgressStart: BorderProgressStart = BorderProgressStart.TOP_CENTER,
    val borderProgressHdr: Boolean = false,
    val lyricAlignment: LyricAlignment = LyricAlignment.LEFT,
    val cameraFade: Boolean = true,
    val trueFullScreen: Boolean = false,
    val hdrLyricHighlight: Boolean = false,
    val hdrSecondRow: Boolean = false,
    val hdrFirstRow: Boolean = true,
    val hdrTrackInfo: Boolean = false,
    val hdrBackground: Boolean = false,
    val hdrCountdown: Boolean = false,
    val motion: LineMotion = LineMotion.UP,
    val noLyricsMode: NoLyricsMode = DEFAULT_NO_LYRICS_MODE,
    val pauseBehavior: PauseBehavior = PauseBehavior.KEEP_CURRENT,
    val pauseTrackInfoScroll: Boolean = false,
    val cos16AodLyrics: Boolean = true,
    val cos16AodUnlockWhitelist: Boolean = true,
    private val tuning: Map<CapsuleTuning, Int> = emptyMap(),
) {

    fun withTuning(values: Map<CapsuleTuning, Int>): CapsuleSettings = copy(tuning = tuning + values)

    operator fun get(option: CapsuleTuning): Int = tuning[option] ?: option.default

    fun effectiveFirstRowSize(missingTranslationSingleLine: Boolean): Int =
        (get(CapsuleTuning.FIRST_ROW_SIZE) + if (missingTranslationSingleLine && fallbackSingleLineExpand) 2 else 0)
            .coerceAtMost(CapsuleTuning.FIRST_ROW_SIZE.range.last)

    val secondRowSizeRange: IntRange
        get() = CapsuleTuning.SECOND_ROW_SIZE.range.let { it.first..minOf(it.last, 23 - get(CapsuleTuning.FIRST_ROW_SIZE)) }

    val effectiveSecondRowSize: Int
        get() = get(CapsuleTuning.SECOND_ROW_SIZE).coerceIn(secondRowSizeRange)

    companion object {
        const val GROUP = "capsule"
        const val ENABLED = "enabled"
        const val LEGACY_TRANSLATION = "translation"
        const val DOUBLE_LINE = "double_line"
        const val SECOND_ROW_CONTENT = "second_row_content"
        const val SWAP_TRANSLATION = "swap_translation"
        const val WORD_LYRICS = "word_lyrics"
        const val WORD_LIFT = "word_lift"
        const val LYRIC_BOLD = "lyric_bold"
        const val JAPANESE_LYRIC_FONT = "japanese_lyric_font"
        const val CUSTOM_LYRIC_FONT_ID = "custom_lyric_font_id"
        const val CAMERA_WORD_AVOIDANCE = "camera_word_avoidance"
        const val INTRO_DOTS = "intro_dots"
        const val NATIVE_MEDIA_PACKAGES = "native_media_packages"
        const val MISSING_PRONUNCIATION_MODE = "missing_pronunciation_mode"
        const val MISSING_TRANSLATION_MODE = "missing_translation_mode"
        const val FALLBACK_SINGLE_LINE_EXPAND = "fallback_single_line_expand"
        const val ARTWORK = "artwork"
        const val LYRIC_TINT_ENABLED = "lyric_tint_enabled"
        const val LYRIC_TINT_MODE = "lyric_tint_mode"
        const val LEGACY_WHITE_TINT = "WHITE"
        const val LEGACY_FIRST_ROW_TINT = "first_row_tint"
        const val LEGACY_SECOND_ROW_TINT = "second_row_tint"
        val retiredTintKeys = listOf(LEGACY_FIRST_ROW_TINT, LEGACY_SECOND_ROW_TINT,
            "tint_saturation", "tint_lightness", "tint_hue", "tint_contrast")

        fun migrateTintStrength(first: Int, second: Int): Int = CapsuleTuning.TINT_STRENGTH.normalize(
            ((first.coerceIn(0..100) + second.coerceIn(0..100)) / 2.0).roundToInt(),
        )
        // Preserve the original default blend with the native capsule surface.
        const val ARTWORK_BACKGROUND_ALPHA = 191
        const val SHOW_COVER = "show_cover"
        const val SHOW_WAVEFORM = "show_waveform"
        const val BORDER_PROGRESS = "border_progress"
        const val BORDER_PROGRESS_FOLLOW_TINT = "border_progress_follow_tint"
        const val BORDER_PROGRESS_KEEP_NATIVE_ON_DARK = "border_progress_keep_native_on_dark"
        const val BORDER_PROGRESS_START = "border_progress_start"
        const val BORDER_PROGRESS_HDR = "border_progress_hdr"
        const val LYRIC_ALIGNMENT = "lyric_alignment"
        const val CAMERA_FADE = "camera_fade"
        const val TRUE_FULL_SCREEN = "true_full_screen"
        const val HDR_LYRIC_HIGHLIGHT = "hdr_lyric_highlight"
        const val HDR_SECOND_ROW = "hdr_second_row"
        const val HDR_FIRST_ROW = "hdr_first_row"
        const val HDR_TRACK_INFO = "hdr_track_info"
        const val HDR_BACKGROUND = "hdr_background"
        const val HDR_COUNTDOWN = "hdr_countdown"
        const val MOTION = "line_motion"
        const val NO_LYRICS = "no_lyrics_mode"
        const val PAUSE_BEHAVIOR = "pause_behavior"
        const val PAUSE_TRACK_INFO_SCROLL = "pause_track_info_scroll"
        const val COS16_AOD_LYRICS = "cos16_aod_lyrics"
        const val COS16_AOD_UNLOCK_WHITELIST = "cos16_aod_unlock_whitelist"
        private val DEFAULT_NO_LYRICS_MODE = NoLyricsMode.TRACK

        private val defaults = CapsuleSettings()
        fun read(prefs: SharedPreferences): CapsuleSettings {
            val storedTintMode = prefs.getString(LYRIC_TINT_MODE, null)
            return defaults.copy(
                enabled = prefs.getBoolean(ENABLED, defaults.enabled),
                doubleLine = if (prefs.contains(DOUBLE_LINE)) prefs.getBoolean(DOUBLE_LINE, defaults.doubleLine)
                    else prefs.getBoolean(LEGACY_TRANSLATION, defaults.doubleLine),
                secondRowContent = prefs.enumValue(SECOND_ROW_CONTENT, defaults.secondRowContent),
                swapTranslation = prefs.getBoolean(SWAP_TRANSLATION, defaults.swapTranslation),
                wordLyrics = prefs.getBoolean(WORD_LYRICS, defaults.wordLyrics),
                wordLift = prefs.getBoolean(WORD_LIFT, defaults.wordLift),
                lyricBold = prefs.getBoolean(LYRIC_BOLD, defaults.lyricBold),
                japaneseLyricFont = prefs.getBoolean(JAPANESE_LYRIC_FONT, defaults.japaneseLyricFont),
                customLyricFontId = prefs.getString(CUSTOM_LYRIC_FONT_ID, null)?.takeIf(::isCustomFontId),
                cameraWordAvoidance = prefs.getBoolean(CAMERA_WORD_AVOIDANCE, defaults.cameraWordAvoidance),
                introDots = prefs.getBoolean(INTRO_DOTS, defaults.introDots),
                nativeMediaPackages = decodeNativeMediaPackages(prefs.getString(NATIVE_MEDIA_PACKAGES, null)),
                missingPronunciationMode = prefs.enumValue(MISSING_PRONUNCIATION_MODE, defaults.missingPronunciationMode),
                missingTranslationMode = prefs.enumValue(MISSING_TRANSLATION_MODE, defaults.missingTranslationMode),
                fallbackSingleLineExpand = prefs.getBoolean(FALLBACK_SINGLE_LINE_EXPAND, defaults.fallbackSingleLineExpand),
                artwork = prefs.getBoolean(ARTWORK, defaults.artwork),
                lyricTintEnabled = prefs.getBoolean(LYRIC_TINT_ENABLED,
                    defaults.lyricTintEnabled && storedTintMode != LEGACY_WHITE_TINT),
                lyricTintMode = if (storedTintMode == LEGACY_WHITE_TINT) LyricTintMode.OKLCH
                    else LyricTintMode.fromStored(storedTintMode) ?: defaults.lyricTintMode,
                showCover = prefs.getBoolean(SHOW_COVER, defaults.showCover),
                showWaveform = prefs.getBoolean(SHOW_WAVEFORM, defaults.showWaveform),
                borderProgress = prefs.getBoolean(BORDER_PROGRESS, defaults.borderProgress),
                borderProgressFollowTint = prefs.getBoolean(BORDER_PROGRESS_FOLLOW_TINT, defaults.borderProgressFollowTint),
                borderProgressKeepNativeOnDark = prefs.getBoolean(BORDER_PROGRESS_KEEP_NATIVE_ON_DARK, defaults.borderProgressKeepNativeOnDark),
                borderProgressStart = prefs.enumValue(BORDER_PROGRESS_START, defaults.borderProgressStart),
                borderProgressHdr = prefs.getBoolean(BORDER_PROGRESS_HDR, defaults.borderProgressHdr),
                lyricAlignment = prefs.enumValue(LYRIC_ALIGNMENT, defaults.lyricAlignment),
                cameraFade = prefs.getBoolean(CAMERA_FADE, defaults.cameraFade),
                trueFullScreen = prefs.getBoolean(TRUE_FULL_SCREEN, defaults.trueFullScreen),
                hdrLyricHighlight = prefs.getBoolean(HDR_LYRIC_HIGHLIGHT, defaults.hdrLyricHighlight),
                hdrSecondRow = prefs.getBoolean(HDR_SECOND_ROW, defaults.hdrSecondRow),
                hdrFirstRow = prefs.getBoolean(HDR_FIRST_ROW, defaults.hdrFirstRow),
                hdrTrackInfo = prefs.getBoolean(HDR_TRACK_INFO, defaults.hdrTrackInfo),
                hdrBackground = prefs.getBoolean(HDR_BACKGROUND, defaults.hdrBackground),
                hdrCountdown = prefs.getBoolean(HDR_COUNTDOWN, defaults.hdrCountdown),
                motion = LineMotion.fromStored(prefs.getString(MOTION, null)) ?: defaults.motion,
                noLyricsMode = prefs.enumValue(NO_LYRICS, defaults.noLyricsMode),
                pauseBehavior = prefs.enumValue(PAUSE_BEHAVIOR, defaults.pauseBehavior),
                pauseTrackInfoScroll = prefs.getBoolean(PAUSE_TRACK_INFO_SCROLL, defaults.pauseTrackInfoScroll),
                cos16AodLyrics = prefs.getBoolean(COS16_AOD_LYRICS, defaults.cos16AodLyrics),
                cos16AodUnlockWhitelist = prefs.getBoolean(COS16_AOD_UNLOCK_WHITELIST, defaults.cos16AodUnlockWhitelist),
                tuning = CapsuleTuning.entries.associateWith { option ->
                    if (option == CapsuleTuning.TINT_STRENGTH && !prefs.contains(option.key) &&
                        (prefs.contains(LEGACY_FIRST_ROW_TINT) || prefs.contains(LEGACY_SECOND_ROW_TINT))) {
                        migrateTintStrength(prefs.getInt(LEGACY_FIRST_ROW_TINT, 60), prefs.getInt(LEGACY_SECOND_ROW_TINT, 45))
                    } else option.normalize(prefs.getInt(option.key, option.default))
                },
            )
        }

        private inline fun <reified T : Enum<T>> SharedPreferences.enumValue(key: String, fallback: T): T {
            val value = getString(key, null)
            return enumValues<T>().firstOrNull { it.name == value } ?: fallback
        }
    }
}
