package shop.terramoor.github.io.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import io.github.suqi8.coui.kmp.basic.ExpandableGroupHeader
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SliderDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import shop.terramoor.github.io.R
import shop.terramoor.github.io.settings.TerraMoorApp.Connection
import kotlin.math.roundToInt

internal enum class TuningSection(@StringRes val titleRes: Int? = null, val depth: Int = 1) {
    HOME(depth = 0),
    LYRICS_LAYOUT(R.string.section_text_tuning),
    COLOR_BACKGROUND(R.string.tuning_color_background),
    CAPSULE_LAYOUT(R.string.tuning_capsule_layout),
    PLAYBACK(R.string.tuning_playback),
    HDR(R.string.hdr_settings, depth = 2);

    fun parent(): TuningSection = if (this == HDR) PLAYBACK else HOME
}

@Composable
internal fun TuningOverviewPage(
    modifier: Modifier,
    bottomClearance: Dp,
    state: TerraMoorApp.State,
    app: TerraMoorApp,
    pageVisible: Boolean,
    onOpenSection: (TuningSection) -> Unit,
) {
    val ready = state.connection == Connection.READY
    var showResetConfirmation by rememberSaveable { mutableStateOf(false) }
    if (pageVisible && showResetConfirmation) {
        val dismiss = { showResetConfirmation = false }
        SettingsDialog(
            onDismissRequest = dismiss,
            title = stringResource(R.string.tuning_restore_style),
            message = stringResource(R.string.reset_tuning_confirmation),
            dismissAction = DialogButtonBarAction(stringResource(android.R.string.cancel), onClick = dismiss),
            confirmAction = DialogButtonBarAction(
                stringResource(R.string.reset_tuning_confirm),
                enabled = ready,
                onClick = {
                    if (showResetConfirmation && ready) {
                        dismiss()
                        app.resetTuning()
                    }
                },
            ),
            destructive = true,
        )
    }
    SettingsList(modifier, bottomClearance) {
        SettingsPreferenceGroup(null) {
            val sections = listOf(
                TuningSection.LYRICS_LAYOUT,
                TuningSection.COLOR_BACKGROUND,
                TuningSection.CAPSULE_LAYOUT,
                TuningSection.PLAYBACK,
            )
            sections.forEach { section ->
                item(section) {
                    ArrowPreference(
                        title = stringResource(requireNotNull(section.titleRes)),
                        startAction = { TuningSectionIcon(section) },
                        onClick = { onOpenSection(section) },
                    )
                }
            }
        }
        SettingsPreferenceGroup(null) {
            item {
                BasicComponent(
                    title = stringResource(R.string.tuning_restore_style),
                    enabled = ready,
                    onClick = { showResetConfirmation = true },
                )
            }
        }
    }
}

@Composable
private fun TuningSectionIcon(section: TuningSection) {
    // Keep a shared row footprint; compensate for each glyph's optical bounds.
    val modifier = Modifier.size(24.dp)
    val tint = COUITheme.colorScheme.primary
    when (section) {
        TuningSection.COLOR_BACKGROUND -> Box(modifier, contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_tuning_color_background), null, Modifier.size(22.dp), tint = tint)
        }
        TuningSection.LYRICS_LAYOUT -> Icon(painterResource(R.drawable.ic_tuning_lyrics_layout), null, modifier, tint = tint)
        TuningSection.CAPSULE_LAYOUT -> Icon(painterResource(R.drawable.ic_tuning_capsule_layout), null, modifier, tint = tint)
        TuningSection.PLAYBACK -> Icon(painterResource(R.drawable.ic_tuning_playback), null, modifier, tint = tint)
        TuningSection.HOME, TuningSection.HDR -> Unit
    }
}

@Composable
internal fun TuningCategoryPage(
    modifier: Modifier,
    bottomClearance: Dp,
    state: TerraMoorApp.State,
    app: TerraMoorApp,
    pageVisible: Boolean,
    translationHelpHidden: Boolean,
    onHideTranslationHelp: () -> Unit,
    customFontBusy: Boolean,
    onChooseCustomFont: () -> Unit,
    onClearCustomFont: () -> Unit,
    section: TuningSection,
    onOpenHdr: () -> Unit,
) {
    val haptic = rememberCouiHaptic()
    val settings = state.settings
    val ready = state.connection == Connection.READY
    DisposableEffect(app, pageVisible) {
        onDispose { if (pageVisible) app.finishTuning() }
    }
    var showTranslationHelp by rememberSaveable { mutableStateOf(false) }
    var showCustomFontActions by rememberSaveable { mutableStateOf(false) }
    val manageCustomFont = {
        if (settings.customLyricFontId == null) onChooseCustomFont()
        else showCustomFontActions = true
    }
    if (pageVisible && section == TuningSection.LYRICS_LAYOUT && showCustomFontActions) {
        val dismiss = { showCustomFontActions = false }
        SettingsDialog(
            onDismissRequest = dismiss,
            title = stringResource(R.string.custom_lyric_font),
            dismissAction = DialogButtonBarAction(stringResource(R.string.custom_lyric_font_restore), onClick = {
                dismiss()
                onClearCustomFont()
            }),
            confirmAction = DialogButtonBarAction(stringResource(R.string.custom_lyric_font_change), onClick = {
                dismiss()
                onChooseCustomFont()
            }),
        )
    }
    if (pageVisible && section == TuningSection.LYRICS_LAYOUT && showTranslationHelp && !translationHelpHidden) {
        TranslationHelpDialog(
            onDismiss = { showTranslationHelp = false },
            onHide = {
                showTranslationHelp = false
                onHideTranslationHelp()
            },
        )
    }
    Column(modifier) {
        SettingsList(
            Modifier.weight(1f).fillMaxWidth().imePadding(),
            bottomClearance,
        ) {
            val slider: @Composable (CapsuleTuning, Int, Int, Boolean) -> Unit = { option, title, format, enabled ->
                val range = if (option == CapsuleTuning.SECOND_ROW_SIZE) settings.secondRowSizeRange else option.range
                TuningSlider(option, title, format, settings[option].coerceIn(range), range, enabled,
                    onChange = { next ->
                        if (next != settings[option].coerceIn(range)) {
                            app.previewTuning(option, next)
                            haptic(CouiHapticEffect.Strength)
                        }
                    },
                    onFinish = app::finishTuning,
                    canReset = enabled,
                    showReset = settings[option] != option.default,
                    onReset = {
                        haptic(CouiHapticEffect.Strength)
                        app.reset(option)
                    },
                )
            }
            if (section == TuningSection.LYRICS_LAYOUT) SettingsPreferenceGroup(null) {
                item(R.string.double_line_lyrics) {
                    TactileSwitchPreference(
                        checked = settings.doubleLine,
                        onCheckedChange = { app.set(CapsuleSettings.DOUBLE_LINE, it) },
                        title = stringResource(R.string.double_line_lyrics),
                        enabled = ready,
                    )
                }
                item(R.string.lyric_alignment) {
                    TuningDropdown(
                        title = stringResource(R.string.lyric_alignment),
                        items = listOf(stringResource(R.string.lyric_align_center), stringResource(R.string.lyric_align_left)),
                        selectedIndex = settings.lyricAlignment.ordinal,
                        enabled = ready,
                        onSelectedIndexChange = { app.setLyricAlignment(LyricAlignment.entries[it]) },
                    )
                }
                animatedPreferenceRows("doubleLineOptions", settings.doubleLine) {
                    item(R.string.second_row_content) {
                        TuningDropdown(
                            title = stringResource(R.string.second_row_content),
                            items = listOf(
                                stringResource(R.string.second_row_translation),
                                stringResource(R.string.second_row_lyric),
                                stringResource(R.string.second_row_pronunciation),
                            ),
                            selectedIndex = settings.secondRowContent.ordinal,
                            enabled = ready,
                            onSelectedIndexChange = { app.setSecondRowContent(SecondRowContent.entries[it]) },
                        )
                    }

                    animatedPreferenceRows(
                        "secondRowOptions",
                        settings.secondRowContent == SecondRowContent.TRANSLATION ||
                            settings.secondRowContent == SecondRowContent.PRONUNCIATION,
                    ) {
                        if (settings.secondRowContent == SecondRowContent.TRANSLATION) {
                            item(R.string.swap_translation) {
                                TactileSwitchPreference(
                                    checked = settings.swapTranslation,
                                    onCheckedChange = { app.set(CapsuleSettings.SWAP_TRANSLATION, it) },
                                    title = stringResource(R.string.swap_translation),
                                    enabled = ready,
                                )
                            }
                        }
                        val pronunciation = settings.secondRowContent == SecondRowContent.PRONUNCIATION
                        val fallbackTitle = if (pronunciation) R.string.missing_pronunciation_mode else R.string.missing_translation_mode
                        val fallbackMode = if (pronunciation) settings.missingPronunciationMode else settings.missingTranslationMode
                        item(fallbackTitle) {
                            TuningDropdown(
                                title = stringResource(fallbackTitle),
                                items = listOf(
                                    stringResource(R.string.missing_translation_single),
                                    stringResource(R.string.missing_translation_double_lyrics),
                                ),
                                selectedIndex = fallbackMode.ordinal,
                                enabled = ready,
                                titleAction = if (pronunciation || translationHelpHidden) null else {
                                    { TranslationHelpButton { showTranslationHelp = true } }
                                },
                                onSelectedIndexChange = {
                                    val mode = MissingTranslationMode.entries[it]
                                    if (pronunciation) app.setMissingPronunciationMode(mode) else app.setMissingTranslationMode(mode)
                                },
                            )
                        }
                        animatedPreferenceRows(
                            "singleLineFallback",
                            fallbackMode == MissingTranslationMode.SINGLE_LINE,
                        ) {
                            item(R.string.fallback_single_line_expand) {
                                TactileSwitchPreference(
                                    checked = settings.fallbackSingleLineExpand,
                                    onCheckedChange = { app.set(CapsuleSettings.FALLBACK_SINGLE_LINE_EXPAND, it) },
                                    title = stringResource(R.string.fallback_single_line_expand),
                                    enabled = ready,
                                )
                            }
                        }
                    }
                }
                item(R.string.tune_text_details) {
                    ExpandablePreferenceRows(R.string.tune_text_details) {
                        item(R.string.lyric_japanese_font) {
                            TactileSwitchPreference(
                                checked = settings.japaneseLyricFont,
                                onCheckedChange = { app.set(CapsuleSettings.JAPANESE_LYRIC_FONT, it) },
                                title = stringResource(R.string.lyric_japanese_font),
                                enabled = ready && !customFontBusy,
                                onLongClick = manageCustomFont,
                            )
                        }
                        item(R.string.custom_lyric_font) {
                            BasicComponent(
                                title = stringResource(R.string.custom_lyric_font),
                                summary = if (settings.japaneseLyricFont && settings.customLyricFontId != null) {
                                    stringResource(R.string.custom_lyric_font_active)
                                } else null,
                                enabled = ready && !customFontBusy,
                                onClick = {
                                    haptic(CouiHapticEffect.Strength)
                                    manageCustomFont()
                                },
                            )
                        }
                        item(R.string.lyric_bold) {
                            TactileSwitchPreference(
                                checked = settings.lyricBold,
                                onCheckedChange = { app.set(CapsuleSettings.LYRIC_BOLD, it) },
                                title = stringResource(R.string.lyric_bold),
                                enabled = ready,
                            )
                        }
                        item(R.string.tune_first_row_size) {
                            slider(CapsuleTuning.FIRST_ROW_SIZE, R.string.tune_first_row_size, R.string.value_dp, ready)
                        }
                        item(R.string.tune_first_row_opacity) {
                            slider(CapsuleTuning.FIRST_ROW_OPACITY, R.string.tune_first_row_opacity, R.string.value_percent, ready)
                        }
                        animatedPreferenceRows("secondRowSliders", settings.doubleLine) {
                            item(R.string.tune_second_row_size) {
                                slider(CapsuleTuning.SECOND_ROW_SIZE, R.string.tune_second_row_size, R.string.value_dp, ready)
                            }
                            item(R.string.tune_second_row_opacity) {
                                slider(CapsuleTuning.SECOND_ROW_OPACITY, R.string.tune_second_row_opacity, R.string.value_percent, ready)
                            }
                        }
                    }
                }
            }
            if (section == TuningSection.COLOR_BACKGROUND) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsPreferenceGroup(null) {
                    item {
                        TactileSwitchPreference(
                            checked = settings.artwork,
                            onCheckedChange = { app.set(CapsuleSettings.ARTWORK, it) },
                            title = stringResource(R.string.artwork_background),
                            summary = stringResource(R.string.artwork_background_summary),
                            enabled = ready,
                        )
                    }
                    animatedPreferenceRows("artworkOptions", settings.artwork) {
                        item(R.string.tune_blur) {
                            slider(CapsuleTuning.BLUR, R.string.tune_blur, R.string.value_number, ready)
                        }
                        item(R.string.tune_artwork_dim) {
                            slider(CapsuleTuning.ARTWORK_DIM, R.string.tune_artwork_dim, R.string.value_percent, ready)
                        }
                    }
                }
                SettingsPreferenceGroup(null) {
                    item {
                        TactileSwitchPreference(
                            checked = settings.lyricTintEnabled,
                            onCheckedChange = { app.set(CapsuleSettings.LYRIC_TINT_ENABLED, it) },
                            title = stringResource(R.string.lyric_tint_enabled),
                            enabled = ready,
                        )
                    }
                    animatedPreferenceRows("tintOptions", settings.lyricTintEnabled) {
                        val modes = listOf(
                            LyricTintMode.OKLCH to R.string.lyric_tint_oklch,
                            LyricTintMode.GRADIENT to R.string.lyric_tint_gradient,
                            LyricTintMode.TEXTURE to R.string.lyric_tint_texture,
                        )
                        item {
                            TuningDropdown(
                                title = stringResource(R.string.lyric_tint_mode),
                                items = modes.map { stringResource(it.second) },
                                selectedIndex = modes.indexOfFirst { it.first == settings.lyricTintMode },
                                enabled = ready,
                                onSelectedIndexChange = { app.setLyricTintMode(modes[it].first) },
                            )
                        }
                        item {
                            slider(CapsuleTuning.TINT_STRENGTH, R.string.tune_tint_strength, R.string.value_percent, ready)
                        }
                        animatedPreferenceRows(
                            "textureOptions",
                            settings.lyricTintMode == LyricTintMode.TEXTURE,
                        ) {
                            item(R.string.tune_texture_brightness) {
                                slider(CapsuleTuning.TEXTURE_BRIGHTNESS, R.string.tune_texture_brightness, R.string.value_percent, ready)
                            }
                        }
                    }
                }
            }
            if (section == TuningSection.CAPSULE_LAYOUT) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsPreferenceGroup(null) {
                    item(R.string.tune_island_width) {
                        slider(CapsuleTuning.ISLAND_WIDTH, R.string.tune_island_width, R.string.value_dp, ready)
                    }
                    item {
                        TactileSwitchPreference(
                            checked = settings.showCover,
                            onCheckedChange = { app.set(CapsuleSettings.SHOW_COVER, it) },
                            title = stringResource(R.string.show_cover),
                            enabled = ready,
                        )
                    }
                    item {
                        TactileSwitchPreference(
                            checked = settings.showWaveform,
                            onCheckedChange = { app.set(CapsuleSettings.SHOW_WAVEFORM, it) },
                            title = stringResource(R.string.show_waveform),
                            enabled = ready,
                        )
                    }
                }
                SettingsPreferenceGroup(null) {
                    item {
                        TactileSwitchPreference(
                            checked = settings.trueFullScreen,
                            onCheckedChange = { app.set(CapsuleSettings.TRUE_FULL_SCREEN, it) },
                            title = stringResource(R.string.tuning_true_full_screen),
                            summary = stringResource(R.string.tuning_true_full_screen_summary),
                            enabled = ready,
                        )
                    }
                    item {
                        TactileSwitchPreference(
                            checked = settings.cameraWordAvoidance,
                            onCheckedChange = { app.set(CapsuleSettings.CAMERA_WORD_AVOIDANCE, it) },
                            title = stringResource(R.string.lyric_camera_word_avoidance),
                            enabled = ready && !settings.trueFullScreen,
                        )
                    }
                    item(R.string.tune_camera_clearance) {
                        slider(CapsuleTuning.CAMERA_CLEARANCE, R.string.tune_camera_clearance,
                            R.string.value_dp, ready && !settings.trueFullScreen)
                    }
                    item {
                        TactileSwitchPreference(
                            title = stringResource(R.string.tuning_camera_fade),
                            checked = settings.cameraFade,
                            enabled = ready && !settings.trueFullScreen,
                            onCheckedChange = { app.set(CapsuleSettings.CAMERA_FADE, it) },
                        )
                    }
                }
            }
            if (section == TuningSection.PLAYBACK) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsPreferenceGroup(null) {
                    item {
                        TactileSwitchPreference(
                            checked = settings.wordLyrics,
                            onCheckedChange = { app.set(CapsuleSettings.WORD_LYRICS, it) },
                            title = stringResource(R.string.lyric_word_highlight),
                            summary = stringResource(R.string.lyric_word_search_summary),
                            enabled = ready,
                        )
                    }
                    item(R.string.lyric_word_lift) {
                        // Keep the switch attached to the surrounding CardListGroup for its divider.
                        ExpandableGroupContent(expanded = settings.wordLyrics) {
                            TactileSwitchPreference(
                                title = stringResource(R.string.lyric_word_lift),
                                checked = settings.wordLift,
                                enabled = ready,
                                onCheckedChange = { app.set(CapsuleSettings.WORD_LIFT, it) },
                            )
                        }
                    }
                    item(R.string.hdr_settings) {
                        HubNavigation(stringResource(R.string.hdr_settings), onClick = onOpenHdr)
                    }
                    item {
                        TactileSwitchPreference(
                            checked = settings.introDots,
                            onCheckedChange = { app.set(CapsuleSettings.INTRO_DOTS, it) },
                            title = stringResource(R.string.lyric_intro_dots),
                            enabled = ready,
                            summary = stringResource(R.string.lyric_intro_dots_summary),
                        )
                    }
                    val motionOptions = listOf(
                        LineMotion.NONE to R.string.motion_none,
                        LineMotion.UP to R.string.motion_up,
                        LineMotion.FADE to R.string.motion_fade,
                    )
                    item {
                        TuningDropdown(
                            title = stringResource(R.string.section_motion),
                            items = motionOptions.map { stringResource(it.second) },
                            selectedIndex = motionOptions.indexOfFirst { it.first == settings.motion },
                            enabled = ready,
                            onSelectedIndexChange = { app.setMotion(motionOptions[it].first) },
                        )
                    }
                }
                SettingsPreferenceGroup(null) {
                    item {
                        TactileSwitchPreference(
                            checked = settings.borderProgress,
                            onCheckedChange = { app.set(CapsuleSettings.BORDER_PROGRESS, it) },
                            title = stringResource(R.string.border_progress),
                            enabled = ready,
                        )
                    }
                    animatedPreferenceRows("borderProgressOptions", settings.borderProgress) {
                        item(R.string.border_progress_follow_tint) {
                            TactileSwitchPreference(
                                checked = settings.borderProgressFollowTint,
                                onCheckedChange = { app.set(CapsuleSettings.BORDER_PROGRESS_FOLLOW_TINT, it) },
                                title = stringResource(R.string.border_progress_follow_tint),
                                enabled = ready,
                            )
                        }
                        item(R.string.border_progress_keep_native_on_dark) {
                            TactileSwitchPreference(
                                checked = settings.borderProgressKeepNativeOnDark,
                                onCheckedChange = { app.set(CapsuleSettings.BORDER_PROGRESS_KEEP_NATIVE_ON_DARK, it) },
                                title = stringResource(R.string.border_progress_keep_native_on_dark),
                                enabled = ready,
                            )
                        }
                        val startOptions = listOf(
                            BorderProgressStart.TOP_CENTER to R.string.border_progress_start_top,
                            BorderProgressStart.LEFT_CENTER to R.string.border_progress_start_left,
                        )
                        item(R.string.border_progress_start) {
                            TuningDropdown(
                                title = stringResource(R.string.border_progress_start),
                                items = startOptions.map { stringResource(it.second) },
                                selectedIndex = startOptions.indexOfFirst { it.first == settings.borderProgressStart },
                                enabled = ready,
                                onSelectedIndexChange = { app.setBorderProgressStart(startOptions[it].first) },
                            )
                        }
                        item(R.string.border_progress_brightness) {
                            slider(CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS,
                                R.string.border_progress_brightness, R.string.value_percent, ready)
                        }
                    }
                }
                NativeMediaFallbackGroup {
                    item {
                        TuningDropdown(
                            title = stringResource(R.string.section_no_lyrics),
                            items = listOf(stringResource(R.string.no_lyrics_empty), stringResource(R.string.no_lyrics_track),
                                stringResource(R.string.pause_restore_native)),
                            selectedIndex = NoLyricsMode.entries.indexOf(settings.noLyricsMode),
                            enabled = ready,
                            onSelectedIndexChange = { app.setNoLyrics(NoLyricsMode.entries[it]) },
                        )
                    }
                    item {
                        TuningDropdown(
                            title = stringResource(R.string.pause_behavior),
                            items = listOf(stringResource(R.string.pause_keep_current), stringResource(R.string.pause_restore_native)),
                            selectedIndex = settings.pauseBehavior.ordinal,
                            enabled = ready,
                            onSelectedIndexChange = { app.setPauseBehavior(PauseBehavior.entries[it]) },
                        )
                    }
                    item(R.string.pause_track_info_scroll) {
                        TactileSwitchPreference(
                            title = stringResource(R.string.pause_track_info_scroll),
                            checked = settings.pauseTrackInfoScroll,
                            enabled = ready,
                            onCheckedChange = { app.set(CapsuleSettings.PAUSE_TRACK_INFO_SCROLL, it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun HdrSettingsPage(modifier: Modifier, bottomClearance: Dp, state: TerraMoorApp.State, app: TerraMoorApp) {
    val settings = state.settings
    val ready = state.connection == Connection.READY
    val haptic = rememberCouiHaptic()
    DisposableEffect(app) { onDispose { app.finishTuning() } }
    SettingsList(modifier, bottomClearance) {
        SettingsPreferenceGroup(stringResource(R.string.hdr_settings)) {
            item {
                TactileSwitchPreference(title = stringResource(R.string.tuning_hdr_lyric_highlight),
                    checked = settings.hdrLyricHighlight, enabled = ready,
                    onCheckedChange = { app.set(CapsuleSettings.HDR_LYRIC_HIGHLIGHT, it) })
            }
            animatedPreferenceRows("hdrSettingsOptions", settings.hdrLyricHighlight) {
                val options = listOf(
                    Triple(R.string.hdr_first_row, CapsuleSettings.HDR_FIRST_ROW, settings.hdrFirstRow),
                    Triple(R.string.hdr_second_row, CapsuleSettings.HDR_SECOND_ROW, settings.hdrSecondRow),
                    Triple(R.string.hdr_track_info, CapsuleSettings.HDR_TRACK_INFO, settings.hdrTrackInfo),
                    Triple(R.string.hdr_background, CapsuleSettings.HDR_BACKGROUND, settings.hdrBackground),
                    Triple(R.string.hdr_countdown, CapsuleSettings.HDR_COUNTDOWN, settings.hdrCountdown),
                    Triple(R.string.border_progress_hdr, CapsuleSettings.BORDER_PROGRESS_HDR, settings.borderProgressHdr),
                )
                options.forEach { (title, key, checked) ->
                    item(key) {
                        TactileSwitchPreference(title = stringResource(title), checked = checked,
                            enabled = ready, onCheckedChange = { app.set(key, it) })
                    }
                }
                item(R.string.tuning_hdr_lyric_brightness) {
                    val option = CapsuleTuning.HDR_LYRIC_BRIGHTNESS
                    TuningSlider(option, R.string.tuning_hdr_lyric_brightness, R.string.tuning_hdr_lyric_brightness_value,
                        settings[option], option.range, ready,
                        onChange = { app.previewTuning(option, it); haptic(CouiHapticEffect.Strength) },
                        onFinish = app::finishTuning, canReset = ready, showReset = settings[option] != option.default,
                        onReset = { haptic(CouiHapticEffect.Strength); app.reset(option) })
                }
            }
        }
    }
}

@Composable
internal fun ExpandablePreferenceRows(@StringRes title: Int, content: CardListGroupScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        ExpandableGroupHeader(
            title = stringResource(title),
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.pressDownHaptic(),
        )
        AnimatedPreferenceRows(expanded, content)
    }
}

private fun CardListGroupScope.animatedPreferenceRows(
    key: String,
    expanded: Boolean,
    content: CardListGroupScope.() -> Unit,
) {
    item(key) { AnimatedPreferenceRows(expanded, content) }
}

@Composable
private fun AnimatedPreferenceRows(expanded: Boolean, content: CardListGroupScope.() -> Unit) {
    ExpandableGroupContent(expanded = expanded) {
        // CardListGroup emits multiple sibling rows. Measure them as one vertical stack.
        Column {
            CardListGroup(content = content)
        }
    }
}

@Composable
internal fun TuningSlider(
    option: CapsuleTuning,
    @StringRes title: Int,
    @StringRes format: Int,
    value: Int,
    range: IntRange,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    onFinish: () -> Unit,
    canReset: Boolean,
    showReset: Boolean,
    onReset: () -> Unit,
) {
    val continuousBrightness = option == CapsuleTuning.TEXTURE_BRIGHTNESS ||
        option == CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS
    val continuousDelay = option == CapsuleTuning.LYRIC_DELAY
    var sliderValue by remember(option) { mutableFloatStateOf(value.toFloat()) }
    var lastSent by remember(option) { mutableIntStateOf(value) }
    LaunchedEffect(value, option) {
        if (value != lastSent) {
            sliderValue = value.toFloat()
            lastSent = value
        }
    }
    val sliderMin = if (option == CapsuleTuning.TEXTURE_BRIGHTNESS) 1f else range.first.toFloat()
    SliderPreference(
        title = stringResource(title),
        endActions = {
            // Keep the title row the same size while the value crosses its default.
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (showReset) {
                    val colors = COUITheme.colorScheme
                    IconButton(
                        onClick = onReset,
                        enabled = canReset,
                        backgroundColor = Color.Transparent,
                        minWidth = 28.dp,
                        minHeight = 28.dp,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_restore_rounded),
                            contentDescription = stringResource(R.string.reset_slider, stringResource(title)),
                            tint = if (canReset) colors.labelTertiary else colors.disabledNeutral,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Text(
                text = if (option == CapsuleTuning.HDR_LYRIC_BRIGHTNESS) {
                    stringResource(format, value / 100f)
                } else stringResource(format, value.coerceAtLeast(sliderMin.toInt())),
                fontSize = COUITheme.textStyles.bodyS.fontSize,
                color = if (enabled) COUITheme.colorScheme.labelSecondary else COUITheme.colorScheme.disabledNeutral,
            )
        },
        value = (if (continuousDelay) sliderValue else value.toFloat()).coerceAtLeast(sliderMin),
        valueRange = sliderMin..range.last.toFloat(),
        steps = if (continuousBrightness || continuousDelay) 0
            else ((range.last - range.first) / option.step - 1).coerceAtLeast(0),
        showKeyPoints = option != CapsuleTuning.HDR_LYRIC_BRIGHTNESS && option != CapsuleTuning.LYRIC_DELAY,
        keyPoints = when (option) {
            CapsuleTuning.TEXTURE_BRIGHTNESS -> listOf(1f, 25f, 50f, 75f, 100f)
            CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS -> listOf(0f, 25f, 50f, 75f, 100f)
            else -> null
        },
        material = true,
        enabled = enabled,
        onValueChange = {
            if (continuousDelay) sliderValue = it
            val next = option.normalize(it.roundToInt()).coerceIn(range)
            if (continuousDelay) lastSent = next
            onChange(next)
        },
        onValueChangeFinished = {
            if (continuousDelay) sliderValue = option.normalize(sliderValue.roundToInt()).toFloat()
            onFinish()
        },
        hapticEffect = SliderDefaults.SliderHapticEffect.None,
    )
}
