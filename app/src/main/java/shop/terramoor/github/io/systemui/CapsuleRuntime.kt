package shop.terramoor.github.io.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import io.github.libxposed.api.XposedInterface.HookHandle
import shop.terramoor.github.io.diagnostics.DiagnosticLog
import shop.terramoor.github.io.lyrics.LyricPayload
import shop.terramoor.github.io.lyrics.CapsuleLyricModeSync
import shop.terramoor.github.io.lyrics.MiguMediaIdentity
import shop.terramoor.github.io.lyrics.LyricFrame
import shop.terramoor.github.io.lyrics.LyricPresentation
import shop.terramoor.github.io.lyrics.PlaybackClock
import shop.terramoor.github.io.lyrics.Timeline
import shop.terramoor.github.io.settings.CapsuleSettings
import shop.terramoor.github.io.settings.CapsuleSettingsUpdate
import shop.terramoor.github.io.settings.CapsuleTuning
import shop.terramoor.github.io.settings.NoLyricsMode
import shop.terramoor.github.io.settings.PauseBehavior
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Owns a single capsule and session, with all UI and callback state confined to the main thread. */
internal class CapsuleRuntime(
    private val host: NativeContract.Host,
    private val diagnostics: DiagnosticLog,
    private val modulePackage: String,
    private val remotePreferences: () -> SharedPreferences,
    private val installPlugin: (NativeContract.Plugin, CapsuleRuntime) -> List<HookHandle>,
) {
    private val main = Handler(Looper.getMainLooper())
    private var preferences: SharedPreferences? = null
    private var preferenceAttempts = 0
    private var settingsUpdateRegistered = false
    private var lyricModeRegistered = false
    private var superLyricOnly = false
    /** See [CapsuleLyricModeSync.State.searchedPackages]. */
    private var searchedPackages: Set<String>? = null
    /** The player whose capsule went native only because it is not searched. */
    private var unsearchedNativePlayer: String? = null
    private var receivedCommittedSettings = false
    private var settings = CapsuleSettings(enabled = false)
    private var tintDrawFrame: String? = null
    private var hostView: ViewGroup? = null
    private var observer: ViewTreeObserver? = null
    private var root: ViewGroup? = null
    private var plugin: NativeContract.Plugin? = null
    private var pluginHooks = emptyList<HookHandle>()
    private var viewportHookInstalled = false
    private var rejectedLoader = WeakReference<ClassLoader>(null)
    private var mediaController = WeakReference<Any>(null)
    private var dispatched: StatusBarNotification? = null
    private var media: NativeContract.Media? = null
    private var mediaOwnerBlocked = false
    private var mediaMissingSince: Long? = null
    private var destroyedToken: MediaSession.Token? = null
    private var session: Session? = null
    private val pauseTimeout = CapsulePauseTimeout<NativeContract.PauseOwner>()
    private val tintArtworkSelection = TintArtworkSelection<Pair<MediaSession.Token, Track>, Bitmap>()
    private var labels: CapsuleLabels? = null
    private var closingMedia: ClosingMedia? = null
    private var mediaCardScene: MediaCardScene? = null
    private var boundsAnimationBinding: CapsuleLabels? = null
    private var appReturnScene: Pair<ViewGroup, Long>? = null
    private var appReturnSizedCapsule: ViewGroup? = null
    private var interludeHandoffPendingUntil: Long? = null
    private var nativeDrawableWidthOwner: ViewGroup? = null
    private var lastNativeDrawableWidth: Int? = null
    private var realtimeMediaWave: CapsuleRealtimeMediaWave? = null
    private val interludeStatusBarSpace = InterludeStatusBarSpace()
    private val centeredMedia = WeakHashMap<ViewGroup, String>()
    private val strokeIntensityByCapsule = WeakHashMap<View, Float>()
    private var nativeBorderProgress: CapsuleBorderProgress? = null
    private var borderShadow: CapsuleBorderShadow? = null
    private var updatingBorderShadow = false
    private val centerLocation = IntArray(2)
    private var renderedShown: Boolean? = null
    private var layoutChanged = false
    private var scheduledTick: LyricBoundaryTick? = null
    private var status: String? = null
    private val stageMessages = mutableMapOf<String, String>()
    val isCos16Mode: Boolean get() = host.isSeedlingMediaMode
    private var aodTitleView = WeakReference<android.widget.TextView>(null)
    private var aodArtistView = WeakReference<android.widget.TextView>(null)
    private val aodOverlay by lazy { AodLyricOverlay { onMain("AOD attached") { renderAodOnly() } } }
    private val originalCapsuleMetrics = WeakHashMap<ViewGroup, Pair<Int, Int>>()

    private val refresh = Runnable { protect("Capsule update") { refreshTarget(forceRender = true) } }
    private val tick = Runnable {
        scheduledTick = null
        protect("Lyric rendering", ::render)
    }
    private val connect = Runnable { protect("Preferences reconnect", ::loadPreferences) }
    private val retryMedia = Runnable { protect("Media handoff") { readMedia(); postRefresh() } }
    private val noLyricsCheck = Runnable { protect("No lyrics restore") { render() } }
    private var pauseRestorePending = false
    private val restorePausedNative = Runnable {
        pauseRestorePending = false
        protect("Paused capsule restore") {
            val binding = labels ?: return@protect
            val watch = session ?: return@protect
            if (settings.enabled && settings.pauseBehavior == PauseBehavior.RESTORE_NATIVE &&
                watch.isPaused && !binding.nativeWhilePaused) {
                restoreNativeCapsule(binding, "Using native media capsule while paused")
            }
        }
    }
    private val finishDisabledObservation = Runnable {
        if (!settings.enabled) protect("Disable lyrics") { stopObservation() }
    }
    private val closeMediaTimeout = Runnable {
        protect("Media close cleanup") {
            if (closingMedia != null) {
                clearLabels()
                postRefresh()
            }
        }
    }
    private val globalLayout = ViewTreeObserver.OnGlobalLayoutListener { if (settings.enabled) layoutChanged = true }
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        val refreshPending = main.hasCallbacks(refresh)
        if (refreshPending || layoutChanged) {
            if (refreshPending) main.removeCallbacks(refresh)
            protect("Capsule update") { refreshTarget(forceRender = refreshPending) }
        }
        if (closingMedia != null) {
            var keepLayout = false
            protect("Media close layout") {
                keepLayout = hasClosingLayout()
                if (!keepLayout) clearLabels()
            }
            if (keepLayout) return@OnPreDrawListener true
        }
        val binding = labels
        if (binding != null && keepNativeDuringAppReturn(binding)) {
            if (binding.hasNativeTakeover) binding.finishNativeTakeover()
            binding.enforceNativeVisibility()
            return@OnPreDrawListener true
        }
        if (binding?.hasNativeReturn == true) {
            protect("Native media return") {
                if (!ownsNativeReturn(binding, continuing = true)) binding.restoreForPause()
                if (!binding.hasCompactViewport) restoreNativeDrawableWidth(binding.target.capsule)
            }
            if (labels?.hasNativeReturn == true) return@OnPreDrawListener true
        }
        if (!settings.enabled) {
            main.removeCallbacks(finishDisabledObservation)
            main.post(finishDisabledObservation)
            return@OnPreDrawListener true
        }
        binding?.enforceNativeVisibility()
        if (binding != null && (renderedShown != binding.target.capsule.isShown ||
                !binding.nativeWhilePaused && (settings.artwork || settings.lyricTintEnabled) &&
                session?.artworkChanged(binding.target.artwork) == true)) {
            protect("Capsule visibility or artwork", ::render)
        }
        if (labels?.hasNativeTakeover == true) {
            protect("Native media takeover") { labels?.let(::prepareNativeTakeover) }
            if (labels?.hasNativeTakeover == true) return@OnPreDrawListener true
            updateRealtimeMediaWave()
        }
        val viewportBinding = labels?.takeIf { it.hasInterludeViewport }
        if (viewportBinding != null) {
            protect("Capsule viewport") { prepareViewport(viewportBinding) }
        } else {
            restoreNativeDrawableWidth(labels?.target?.capsule)
            updateInterludeStatusBarSpace(compact = false)
        }
        val animatingBounds = binding?.takeIf { it.hasNativeBoundsAnimation }
        if (animatingBounds !== boundsAnimationBinding) {
            if (animatingBounds != null) {
                trace("native/bounds", "WAITING_FOR_NATIVE_LAYOUT")
            } else if (binding != null && binding === boundsAnimationBinding) {
                protect("Capsule sizing after native layout") { binding.maintainNativeSizing() }
                trace("native/bounds", "SETTLED")
            }
            boundsAnimationBinding = animatingBounds
        }
        // OEM refreshes can measure the old content width before we request its
        // replacement. Keep the last complete frame until that layout has run.
        labels?.hasPendingContentLayout != true
    }
    private val applyPreferences = Runnable {
        if (!receivedCommittedSettings) protect("Preferences", ::readPreferences)
    }
    private val onPreferences = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        trace("preferences", "CHANGE_RECEIVED")
        main.removeCallbacks(applyPreferences)
        main.post(applyPreferences)
    }

    private fun readPreferences() = applySettings(
        preferences?.let(CapsuleSettings::read) ?: CapsuleSettings(enabled = false),
    )

    private fun applySettings(next: CapsuleSettings) {
        val previous = settings
        settings = next.forRendering()
        diagnostics.note("Settings read, changed=${settings != previous}, $settings")
        trace("tint/settings", "module=${settings.enabled}, enabled=${settings.lyricTintEnabled}, " +
            "algorithm=${settings.lyricTintMode}, strength=${settings[CapsuleTuning.TINT_STRENGTH]}, " +
            "background=${settings.artwork}, firstOpacity=${settings[CapsuleTuning.FIRST_ROW_OPACITY]}, " +
            "secondOpacity=${settings[CapsuleTuning.SECOND_ROW_OPACITY]}")
        if (settings == previous) return
        updateRealtimeMediaWave()
        if (settings[CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS] !=
            previous[CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS] ||
            settings.borderProgressStart != previous.borderProgressStart) {
            labels?.target?.capsule?.invalidate()
        }
        if (settings.introDots != previous.introDots) session?.lastLoggedLine = null
        main.removeCallbacks(finishDisabledObservation)
        if (!settings.enabled) {
            if (isCos16Mode) aodOverlay.restoreNative()
            val binding = labels
            if (binding != null && ownsNativeReturn(binding)) {
                restoreNativeCapsule(binding, "Lyrics disabled")
                if (binding.hasNativeReturn) {
                    main.removeCallbacks(refresh)
                    clearMediaRetry()
                    val cleanupDelay = (500 * ValueAnimator.getDurationScale()).toLong().coerceAtLeast(500L)
                    main.postDelayed(finishDisabledObservation, cleanupDelay)
                    return
                }
            }
            stopObservation()
            setStatus("Lyrics disabled")
            return
        }
        if (isCos16Mode && !settings.cos16AodLyrics) {
            aodOverlay.restoreNative()
        }
        if (!previous.enabled) startObservation()
        if (previous.nativeMediaPackages != next.nativeMediaPackages &&
            session?.controller?.packageName in next.nativeMediaPackages
        ) {
            if (isCos16Mode) {
                labels?.target?.capsule?.let(::restoreCapsuleMetrics)
                aodOverlay.restoreNative()
            }
            releaseSession()
        }
        if (!previous.enabled || previous.nativeMediaPackages != next.nativeMediaPackages) readMedia()
        postRefresh()
        hostView?.invalidate()
    }

    fun isCos16AodEnabled(): Boolean = isCos16Mode && settings.enabled && settings.cos16AodLyrics

    fun isCos16AodWhitelistUnlocked(): Boolean = isCos16AodEnabled() && settings.cos16AodUnlockWhitelist

    fun shouldKeepAodDozeActive(): Boolean = isCos16AodEnabled() && aodOverlay.isActivelyPlaying

    fun bindAodMediaLayout(layout: ViewGroup, nativeRoot: View?) = onMain("AOD layout bind") {
        if (!isCos16Mode) return@onMain
        loadPreferences()
        aodOverlay.bind(layout, nativeRoot)
        ensureSessionForCos16Aod()
        renderAodOnly()
    }

    fun onAodMediaLayoutVisible(layout: ViewGroup, nativeRoot: View?) = onMain("AOD layout visible") {
        if (!isCos16Mode) return@onMain
        loadPreferences()
        aodOverlay.bind(layout, nativeRoot)
        ensureSessionForCos16Aod()
        renderAodOnly()
    }

    fun onAodRootVisibilityChanged(visible: Boolean) = onMain("AOD visibility") {
        if (!isCos16Mode) return@onMain
        if (visible) {
            loadPreferences()
            ensureSessionForCos16Aod()
            renderAodOnly()
        } else {
            aodOverlay.onAodHidden()
        }
    }

    private fun updateRealtimeMediaWave() {
        val binding = labels
        val watch = session
        val managed = watch != null && settings.enabled && !mediaOwnerBlocked && closingMedia == null
        val showWave = settings.showWaveform.takeIf { managed }
        val active = showWave == true && settings.realtimeMediaWave
        val playing = watch?.isPlaying == true
        val paused = watch?.isPaused == true
        val visible = binding?.target?.capsule?.isShown == true && !binding.hasNativeReturn &&
            !binding.hasNativeTakeover && !binding.nativeWhilePaused
        if (binding?.setWaveformState(showWave, playing, paused, visible) == true) {
            diagnostics.note("Capsule waveform state: show=$showWave, paused=$paused, realtime=$active")
        }
        if (!active || watch == null) {
            realtimeMediaWave?.update(null, false, false, false)
            return
        }
        val context = resolveAppContext() ?: hostView?.context ?: binding?.target?.capsule?.context
        if (context == null) {
            realtimeMediaWave?.update(null, false, false, false)
            return
        }
        try {
            val wave = realtimeMediaWave ?: CapsuleRealtimeMediaWave(context, main, { levels ->
                labels?.updateRealtimeWave(levels)
            }, diagnostics).also { realtimeMediaWave = it }
            wave.update(watch.controller.packageName, active, playing, visible)
        } catch (failure: Throwable) {
            if (!isExpectedFailure(failure)) throw failure
            report("Realtime media waveform", failure)
        }
    }

    fun bindAodMediaViews(
        player: ViewGroup?,
        playerContainer: View?,
        albumView: ImageView?,
        title: android.widget.TextView?,
        artist: android.widget.TextView?,
    ) = onMain("AOD media bind") {
        if (!isCos16Mode) return@onMain
        loadPreferences()
        if (player != null) {
            aodOverlay.bind(player, playerContainer, albumView)
        }
        if (title != null) aodTitleView = WeakReference(title)
        if (artist != null) aodArtistView = WeakReference(artist)
        ensureSessionForCos16Aod()
        renderAodOnly()
    }

    private fun resolveAppContext(): android.content.Context? =
        hostView?.context?.applicationContext ?: runCatching {
            val at = Class.forName("android.app.ActivityThread")
            at.getMethod("currentApplication").invoke(null) as? android.content.Context
        }.getOrNull()

    private fun restoreCapsuleMetrics(capsule: ViewGroup) {
        val orig = originalCapsuleMetrics[capsule] ?: return
        val (origWidth, origMinWidth) = orig
        if (capsule.minimumWidth != origMinWidth) capsule.minimumWidth = origMinWidth
        val params = capsule.layoutParams
        if (params != null && params.width != origWidth) params.width = origWidth
    }

    fun prepareCapsuleMeasure(instance: Any) {
        if (!isCos16Mode) return
        val capsule = instance as? ViewGroup ?: return
        if (!settings.enabled) {
            restoreCapsuleMetrics(capsule)
            return
        }
        val active = media?.takeUnless { it.token == destroyedToken } ?: run {
            restoreCapsuleMetrics(capsule)
            return
        }
        val watch = session ?: return
        if (watch.token != active.token) return
        if (watch.usesNativeCapsule) {
            restoreCapsuleMetrics(capsule)
            return
        }
        val contract = plugin ?: return
        if (!contract.hasOwner(capsule, active.key)) return
        val normalWidth = capsuleWidthPixels(settings[CapsuleTuning.ISLAND_WIDTH], capsule.resources.displayMetrics.density)
        if (capsule !in originalCapsuleMetrics) {
            val rawWidth = capsule.layoutParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT
            val origWidth = if (rawWidth >= normalWidth) ViewGroup.LayoutParams.WRAP_CONTENT else rawWidth
            val origMinWidth = if (capsule.minimumWidth >= normalWidth) 0 else capsule.minimumWidth
            originalCapsuleMetrics[capsule] = origWidth to origMinWidth
        }
        if (capsule.minimumWidth != normalWidth) capsule.minimumWidth = normalWidth
        val params = capsule.layoutParams
        if (params != null && params.width != normalWidth) params.width = normalWidth
    }

    private fun ensureSessionForCos16Aod() {
        if (!isCos16Mode || !settings.enabled || mediaOwnerBlocked || session != null) return
        val appCtx = resolveAppContext() ?: return
        val candidate = media?.takeUnless { it.token == destroyedToken }
        if (candidate != null) {
            val controller = runCatching { MediaController(appCtx, candidate.token) }.getOrNull()
            if (controller != null && controller.packageName == candidate.owner) {
                val watch = Session(candidate.token, controller)
                session = watch
                controller.registerCallback(watch, main)
                watch.metadataChanged(controller.metadata)
                watch.playbackChanged(controller.playbackState)
                return
            }
        }
        val msm = runCatching {
            appCtx.getSystemService(android.media.session.MediaSessionManager::class.java)
        }.getOrNull() ?: return
        val controllers = runCatching { msm.getActiveSessions(null) }.getOrNull().orEmpty()
        val chosen = controllers.firstOrNull { c ->
            c.sessionToken != destroyedToken &&
                c.playbackState?.state == PlaybackState.STATE_PLAYING &&
                !c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        } ?: controllers.firstOrNull { c ->
            c.sessionToken != destroyedToken &&
                !c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        } ?: return
        if (chosen.packageName in settings.nativeMediaPackages) return
        val watch = Session(chosen.sessionToken, chosen)
        session = watch
        chosen.registerCallback(watch, main)
        watch.metadataChanged(chosen.metadata)
        watch.playbackChanged(chosen.playbackState)
    }

    private fun updateAodOverlay(
        watch: Session?,
        timeline: Timeline?,
        index: Int,
        mainText: String?,
        translationText: String?,
        countdown: shop.terramoor.github.io.lyrics.LyricCountdown? = null,
        positionMs: Long = 0L,
        nextLineDelayMs: Long? = null,
    ) {
        if (!isCos16Mode) return
        val playing = watch != null && !watch.isPaused
        val enabled = isCos16AodEnabled() && watch != null &&
            !watch.usesNativeCapsule
        val nextLine = if (countdown == null && timeline != null && index >= 0) {
            ((index + 1) until timeline.lines.size)
                .asSequence()
                .mapNotNull { timeline.lines[it].text.trim().takeIf(String::isNotEmpty) }
                .firstOrNull()
        } else null
        aodOverlay.update(
            enabled = enabled,
            playing = playing,
            alignment = settings.lyricAlignment,
            songTitle = watch?.aodSongTitle(),
            songArtist = watch?.aodSongArtist(),
            artwork = watch?.aodArtwork(),
            main = mainText,
            translation = translationText,
            next = nextLine,
            countdown = countdown,
            positionMs = positionMs,
            nextLineDelayMs = nextLineDelayMs,
        )
    }

    private fun renderAodOnly() {
        if (!isCos16Mode) return
        val watch = session
        val timeline = watch?.timeline
        if (!isCos16AodEnabled() || watch == null || timeline == null) {
            aodOverlay.restoreNative()
            return
        }
        val presentation = LyricPresentation(timeline, settings)
        val clock = watch.playbackClock().copy(lyricDelayMs = settings[CapsuleTuning.LYRIC_DELAY].toLong())
        val now = SystemClock.elapsedRealtime()
        val uptime = SystemClock.uptimeMillis()
        val position = clock.position(now)
        val index = if (watch.hasPlaybackPosition) presentation.indexAt(position) else -1
        val trackRows = { watch.trackInfo()?.rows }
        val frame = if (watch.hasPlaybackPosition) {
            presentation.introAt(position, trackRows) ?: presentation.frameAt(index, watch.duration, trackRows)
        } else null
        val current = presentation.lines.getOrNull(index)
        val first = current?.text?.trim()?.takeIf { it.isNotEmpty() }
        val second = current?.translation?.trim()?.takeIf { it.isNotEmpty() }
        val countdown = frame?.countdown

        val nextStart = presentation.nextBoundary(index)
        val wakeupTarget = when {
            countdown != null -> countdown.endMs
            nextStart != null -> nextStart
            else -> null
        }
        val nextDelay = if (clock.moving && wakeupTarget != null) clock.delayTo(position, wakeupTarget) else null

        updateAodOverlay(watch, timeline, index, first, second, countdown, position, nextDelay)

        val titleTv = aodTitleView.get()?.takeIf { it.isAttachedToWindow }
        if (titleTv != null && first != null && titleTv.text?.toString() != first) {
            titleTv.text = first
        }
        val artistTv = aodArtistView.get()?.takeIf { it.isAttachedToWindow }
        if (artistTv != null && second != null && artistTv.text?.toString() != second) {
            artistTv.text = second
        }

        val aodActive = aodOverlay.isActive || titleTv != null
        if (aodActive && clock.moving && wakeupTarget != null && nextDelay != null) {
            val alarmDelay = minOf(nextDelay, AodLyricOverlay.STEADY_DOZE_HOLD_MAX_MS - 3_000L)
            aodOverlay.scheduleDozeWakeup(alarmDelay, main) { protect("AOD lyric tick", ::render) }
            val planned = LyricBoundaryTick.plan(clock, wakeupTarget, now, uptime)
            setLyricTick(planned)
        } else {
            aodOverlay.cancelDozeWakeup()
        }
    }

    fun hostChanged(instance: Any) = onMain("Capsule host") {
        val view = host.view(instance)
        val displayId = view.display?.displayId
        if (displayId != Display.DEFAULT_DISPLAY) {
            trace("host", "NOT_ON_PRIMARY_DISPLAY, id=$displayId, attached=${view.isAttachedToWindow}")
            return@onMain
        }
        if (hostView !== view) {
            stopObservation(releaseMedia = false)
            hostView = view
            trace("host", "ATTACHED, children=${view.childCount}")
        }
        loadPreferences()
        startObservation()
        postRefresh()
    }

    fun hostDetached(instance: Any) = onMain("Capsule detach") {
        if (hostView === host.view(instance)) {
            realtimeMediaWave?.update(null, false, false, false)
            stopObservation(releaseMedia = false)
            hostView = null
            trace("host", "DETACHED")
            main.removeCallbacks(connect)
        }
    }

    fun pluginRemoved(instance: Any) = onMain("Capsule plugin detach") {
        if (hostView === host.view(instance)) {
            detachPlugin()
            diagnostics.note("Native capsule plugin detached")
            postRefresh()
        }
    }

    fun mediaChanged(instance: Any, sent: Boolean, notification: StatusBarNotification?) = onMain("Media notification") {
        trace("media callback", "sent=$sent, route=${if (notification == null) "controller" else "dispatch"}")
        if (sent || mediaController.get() === instance || mediaController.get() == null) {
            mediaController = WeakReference(instance)
            dispatched = notification
            if (isCos16Mode) loadPreferences()
            if (settings.enabled) {
                readMedia()
                if (isCos16Mode) ensureSessionForCos16Aod()
                postRefresh()
            }
        }
    }

    fun mediaReleased(instance: Any) = onMain("Media release") {
        if (mediaController.get() === instance) {
            mediaController.clear()
            dispatched = null
            trace("media callback", "CONTROLLER_RELEASED")
            mediaOwnerBlocked = false
            clearMediaRetry()
            val keepClosingLayout = retainClosingLayout(media)
            media = null
            if (!keepClosingLayout) destroyedToken = null
            releaseSession(keepClosingLayout = keepClosingLayout)
        }
    }

    fun containerLaidOut(container: Any) {
        val currentRoot = root ?: return
        if (settings.enabled && plugin?.belongs(container, currentRoot) == true) layoutChanged = true
    }

    fun viewportHookInstalled() {
        viewportHookInstalled = true
    }

    fun nativeWidthAnimationStarted(instance: Any) {
        if (closingMedia?.binding?.target?.capsule === instance) return
        val binding = labels?.takeIf { it.target.capsule === instance } ?: return
        binding.deferNativeTakeover()
        interludeHandoffPendingUntil = if (binding.hasCompactViewport && binding.hasInterludeViewport) {
            SystemClock.elapsedRealtime() + CARD_SCENE_MS
        } else null
        updateInterludeStatusBarSpace(compact = false)
        // Width callbacks can arrive one frame before the media-card scene callback.
        // Keep an already compact interlude viewport through that gap to avoid a full-width flash.
        if (currentMediaCardScene(binding) == null && !binding.hasCompactViewport) binding.suspendViewport()
    }

    fun nativeWidthAnimationEnded(instance: Any) {
        labels?.takeIf { it.hasNativeTakeover && it.target.capsule === instance }
            ?.target?.capsule?.postInvalidateOnAnimation()
    }

    fun beginMediaCardScene(container: ViewGroup, name: String) {
        if (Looper.myLooper() != main.looper || !settings.enabled) return
        val currentRoot = root ?: return
        val contract = plugin ?: return
        if (!contract.belongs(container, currentRoot)) return
        if (appReturnScene?.first === container) appReturnScene = null
        if (!isCos16Mode && name in APP_RETURN_SCENES) {
            appReturnScene = container to (SystemClock.elapsedRealtime() + CARD_SCENE_MS)
            appReturnSizedCapsule = null
            trace("native/app-return", "$name BEGIN")
            prepareAppReturnSizing(container)
        }
        if (!viewportHookInstalled) return
        if (labels?.target?.capsule?.parent === container) updateInterludeStatusBarSpace(compact = false)
        mediaCardScene = null
        if (name !in INTERLUDE_HANDOFF_SCENES) return
        val active = media ?: return
        if (session?.token != active.token || !contract.isSingleLane(container)) return
        // During card dismissal the OEM may lay out a replacement capsule after this callback.
        // Scope the handoff to the container and media owner, not to the old instance of CapsuleView.
        val scene = MediaCardScene(container, active.token, active.key, name, SystemClock.elapsedRealtime() + CARD_SCENE_MS)
        mediaCardScene = scene
        interludeHandoffPendingUntil = null
        if (labels?.hasInterludeViewport == true) trace("card/viewport", "$name BEGIN")
    }

    fun endMediaCardScene(container: ViewGroup) {
        if (Looper.myLooper() != main.looper) return
        if (appReturnScene?.first === container) {
            appReturnScene = null
            appReturnSizedCapsule = null
            labels?.takeIf { it.target.capsule.parent === container }?.target?.capsule?.let {
                trace("native/app-return/size", "END actual=${it.width}, measured=${it.measuredWidth}, minimum=${it.minimumWidth}")
                it.postInvalidateOnAnimation()
            }
            trace("native/app-return", "END")
        }
        val scene = mediaCardScene?.takeIf { it.container === container } ?: return
        scene.ended = true
        interludeHandoffPendingUntil = null
        if (labels?.hasInterludeViewport == true) trace("card/viewport", "${scene.name} END")
    }

    private fun keepNativeDuringAppReturn(binding: CapsuleLabels): Boolean {
        val (container, expiresAt) = appReturnScene ?: return false
        if (SystemClock.elapsedRealtime() >= expiresAt) {
            appReturnScene = null
            appReturnSizedCapsule = null
            return false
        }
        return binding.target.capsule.parent === container
    }

    private fun currentMediaCardScene(binding: CapsuleLabels): MediaCardScene? {
        val scene = mediaCardScene ?: return null
        val active = media
        if (active?.token != scene.token || session?.token != scene.token || active.key != scene.key ||
            SystemClock.elapsedRealtime() >= scene.expiresAt) {
            mediaCardScene = null
            return null
        }
        return scene.takeIf { binding.target.capsule.parent === it.container &&
            binding.hasInterludeViewport && !binding.nativeWhilePaused }
    }

    private fun isInterludeHandoffPending(binding: CapsuleLabels): Boolean {
        val deadline = interludeHandoffPendingUntil ?: return false
        if (SystemClock.elapsedRealtime() >= deadline || !binding.hasCompactViewport || !binding.hasInterludeViewport) {
            interludeHandoffPendingUntil = null
            return false
        }
        return true
    }

    private fun prepareNativeTakeover(binding: CapsuleLabels) {
        val capsule = binding.target.capsule
        val contract = plugin ?: return
        val key = media?.takeIf { it.token == session?.token }?.key
        if (key == null || !contract.hasOwner(capsule, key)) {
            clearLabels()
            return
        }
        if (!capsule.isShown || !contract.supportsInterludeViewport(capsule)) {
            binding.finishNativeTakeover()
            return
        }
        val ready = capsule.isLaidOut && !capsule.isLayoutRequested && capsule.width > 0 && capsule.height > 0 &&
            capsule.width == capsule.measuredWidth && capsule.height == capsule.measuredHeight
        val nativeAnimating = binding.hasNativeBoundsAnimation || contract.isAnimatingWidth(capsule)
        if (nativeAnimating) binding.deferNativeTakeover()
        binding.prepareNativeTakeover(ready, nativeAnimating)
    }

    private fun prepareViewport(binding: CapsuleLabels) {
        val contract = plugin
        val active = media
        val capsule = binding.target.capsule
        val scene = currentMediaCardScene(binding)
        val pendingHandoff = isInterludeHandoffPending(binding)
        val ownsViewport = viewportHookInstalled && contract != null && active != null &&
            session?.token == active.token && contract.hasOwner(capsule, active.key) &&
            contract.supportsInterludeViewport(capsule)
        val hasDrawingBounds = capsule.isShown && capsule.isHardwareAccelerated && capsule.isLaidOut &&
            capsule.width > 0 && capsule.height > 0 && isAlignedWithCutout(capsule)
        val nativeBoundsStable = hasDrawingBounds &&
            capsule.width == capsule.measuredWidth && capsule.height == capsule.measuredHeight &&
            capsule.scaleX == 1f && capsule.scaleY == 1f && capsule.translationX == 0f &&
            contract?.isAnimatingWidth(capsule) == false
        val settled = nativeBoundsStable && !capsule.isLayoutRequested
        // Hidden or zero-sized frames are part of the native animation. Keep the current
        // outline until the next drawable frame rather than restarting from full width.
        if (scene != null && ownsViewport && !hasDrawingBounds) {
            updateInterludeStatusBarSpace(compact = false)
            return
        }
        val retainCompactViewport = binding.hasCompactViewport && binding.hasInterludeViewport
        val canCompact = ownsViewport && (settled || scene != null && hasDrawingBounds || retainCompactViewport || pendingHandoff)
        val applied = binding.prepareViewport(SystemClock.elapsedRealtime(), canCompact, resumeInterlude = scene != null,
            animatedWidth = if (scene != null) contract?.animatedDrawingWidth(capsule) else null)
        if (contract != null && scene == null && !pendingHandoff && settled && applied) {
            syncNativeDrawableWidth(contract, capsule, binding.viewportWidth)
        } else if (!applied) {
            restoreNativeDrawableWidth(capsule)
        }
        // An icon-area relayout may be requested by our preceding width notification.
        // Keep the reservation in sync while the capsule itself still has stable bounds.
        val reserveStatusBarSpace = scene == null && !pendingHandoff && ownsViewport && nativeBoundsStable &&
            applied && capsule.windowVisibility == View.VISIBLE && binding.hasCompactViewport
        updateInterludeStatusBarSpace(
            compact = reserveStatusBarSpace,
            width = binding.viewportWidth.takeIf { reserveStatusBarSpace },
            fullWidth = capsule.width,
        )
        if (scene != null && applied) sampleCoverAnchor(scene, binding)
        if (scene?.ended == true && applied && settled) {
            mediaCardScene = null
            interludeHandoffPendingUntil = null
            syncNativeDrawableWidth(contract, capsule, binding.viewportWidth)
            trace("card/viewport", "${scene.name} RESUMED ${binding.viewportWidth}px/${capsule.width}px, " +
                "peak=${scene.peakDrawnWidth}px, widestUnclipped=${scene.widestUnclipped}px, " +
                "coverSamples=${scene.coverSamples}, coverError=${scene.maxCoverError.roundToInt()}px")
        }
    }

    private fun syncNativeDrawableWidth(contract: NativeContract.Plugin, capsule: ViewGroup, desired: Int) {
        if (desired <= 0 || desired > capsule.measuredWidth || contract.isAnimatingWidth(capsule)) return
        val foreground = capsule.foreground ?: return
        val bounds = foreground.bounds
        if (nativeCapsuleDrawableMatches(capsule.measuredWidth, capsule.measuredHeight, desired,
                contract.drawableWidth(capsule), bounds.left, bounds.top, bounds.right, bounds.bottom)) {
            nativeDrawableWidthOwner = capsule
            lastNativeDrawableWidth = desired
            return
        }
        if (contract.setDrawableWidth(capsule, desired)) {
            nativeDrawableWidthOwner = capsule
            lastNativeDrawableWidth = desired
            trace("interlude/native-width", "SET=$desired")
        }
    }

    // View.onDrawForeground can reset the bounds after OnPreDraw, even when the OEM width is unchanged.
    fun beforeNativeForegroundDraw(drawable: Any) {
        if (Looper.myLooper() != main.looper) return
        val binding = labels ?: return
        val capsule = binding.target.capsule
        if (drawable !== capsule.foreground || nativeDrawableWidthOwner !== capsule ||
            !binding.hasInterludeViewport || !binding.hasCompactViewport || binding.nativeWhilePaused ||
            !capsule.isShown || capsule.isLayoutRequested || capsule.width != capsule.measuredWidth ||
            capsule.height != capsule.measuredHeight || currentMediaCardScene(binding) != null ||
            isInterludeHandoffPending(binding)) return
        val contract = plugin ?: return
        if (contract.isAnimatingWidth(capsule)) return
        val foreground = capsule.foreground ?: return
        val bounds = foreground.bounds
        val desired = binding.viewportWidth
        if (nativeCapsuleDrawableMatches(capsule.measuredWidth, capsule.measuredHeight, desired,
                contract.drawableWidth(capsule), bounds.left, bounds.top, bounds.right, bounds.bottom)) return
        if (contract.setDrawableWidth(capsule, desired)) {
            lastNativeDrawableWidth = desired
            trace("interlude/foreground", "REAPPLIED=${desired}px")
        }
    }

    /** Observes the native stroke visibility callback resolved by its unique signature. */
    fun nativeStrokeUpdated(instance: Any, intensity: Float) {
        val capsule = instance as? View ?: return
        strokeIntensityByCapsule[capsule] = intensity
        if (intensity <= 0.13f) {
            if (capsule === labels?.target?.capsule) {
                borderShadow?.detach()
                borderShadow = null
            }
            return
        }
    }

    private fun isLightBackground(capsule: View): Boolean =
        (strokeIntensityByCapsule[capsule] ?: 0f) > 0.13f

    private fun isDarkBackground(capsule: View): Boolean =
        strokeIntensityByCapsule[capsule]?.let { it <= 0.13f } == true

    fun prepareNativeForegroundDraw(drawable: Any): (() -> Unit)? {
        beforeNativeForegroundDraw(drawable)
        val binding = labels ?: return null
        val capsule = binding.target.capsule
        if (!settings.enabled || !settings.borderProgress || binding.nativeWhilePaused || binding.hasNativeTakeover ||
            !capsule.isShown || drawable !== capsule.foreground || keepNativeDuringAppReturn(binding)) return null
        val candidate = media ?: return null
        val watch = session ?: return null
        if (watch.token != candidate.token || plugin?.hasOwner(capsule, candidate.key) != true) return null
        val painter = nativeBorderProgress ?: return null
        val foreground = drawable as? GradientDrawable ?: return null
        val brightness = settings[CapsuleTuning.BORDER_PROGRESS_BRIGHTNESS]
        val tint = if (settings.borderProgressFollowTint) binding.progressTint(SystemClock.elapsedRealtime()) else null
        return painter.prepare(foreground, watch.playbackClock(), binding.progressHdrRatio(),
            binding.windowHdrRatio(), brightness / 100f, settings.borderProgressStart, tint,
            settings.borderProgressKeepNativeOnDark && isDarkBackground(capsule))
    }

    fun isNativeForeground(drawable: Any?): Boolean =
        drawable != null && drawable === labels?.target?.capsule?.foreground

    fun updateNativeBorderShadow(drawable: Any, progressPrepared: Boolean) {
        if (updatingBorderShadow) return
        val binding = labels ?: return
        val capsule = binding.target.capsule
        if (drawable !== capsule.foreground) return
        if (!settings.enabled || !settings.borderProgress || !progressPrepared || binding.nativeWhilePaused ||
            !capsule.isShown || !isLightBackground(capsule)) {
            borderShadow?.detach()
            borderShadow = null
            return
        }
        val foreground = drawable as? GradientDrawable ?: return
        val paint = nativeBorderProgress?.strokePaint(foreground) ?: return
        if (paint.strokeWidth <= 0f) {
            borderShadow?.detach()
            borderShadow = null
            return
        }
        val shadow = borderShadow ?: CapsuleBorderShadow(capsule).also {
            it.attach()
            borderShadow = it
        }
        updatingBorderShadow = true
        try {
            shadow.update(foreground, paint, binding,
                nativeBorderProgress?.shadowTrackAlpha ?: 0f,
                nativeBorderProgress?.shadowActiveAlpha ?: 1f)
        } finally {
            updatingBorderShadow = false
        }
    }

    private fun restoreNativeDrawableWidth(capsule: ViewGroup?) {
        val contract = plugin ?: return
        val active = capsule ?: return
        if (nativeDrawableWidthOwner !== active) return
        if (labels?.takeIf { it.target.capsule === active }?.hasNativeBoundsAnimation == true) return
        if (contract.isAnimatingWidth(active)) return
        val full = active.measuredWidth.takeIf { it > 0 } ?: active.width
        if (full <= 0) return
        val current = contract.drawableWidth(active)
        if ((current == 0 || current == lastNativeDrawableWidth) && current != full &&
            contract.setDrawableWidth(active, full)) {
            trace("interlude/native-width", "RESTORE=$full")
        }
        nativeDrawableWidthOwner = null
        lastNativeDrawableWidth = null
    }

    private fun updateInterludeStatusBarSpace(compact: Boolean, width: Int? = null, fullWidth: Int? = null) {
        if (Looper.myLooper() != main.looper) return
        val space = plugin?.statusBarSpace ?: return
        try {
            val requested = interludeStatusBarSpace.update(compact, width, fullWidth, space::width, space::publish) ?: return
            trace("interlude/statusbar", "reserved=${space.width()}px, requested=${requested}px, other=${space.linkageWidth()}px")
        } catch (failure: Throwable) {
            if (!isExpectedFailure(failure)) throw failure
            report("Interlude status bar placeholder", failure)
        }
    }

    private fun sampleCoverAnchor(scene: MediaCardScene, binding: CapsuleLabels) {
        val anchor = binding.coverAnchorX ?: return
        val cover = binding.target.artwork
        if (!cover.isShown) return
        val capsule = binding.target.capsule
        val coverScale = cover.horizontalScreenScale() ?: return
        val capsuleScale = capsule.horizontalScreenScale() ?: return
        capsule.getLocationOnScreen(centerLocation)
        val left = centerLocation[0]
        val expected = left + anchor * capsuleScale
        cover.getLocationOnScreen(centerLocation)
        val actual = centerLocation[0] + cover.width / 2f * coverScale
        if (scene.coverSamples == 0) {
            val center = left + capsule.width / 2f * capsuleScale
            trace("card/viewport", "${scene.name} COVER_FIRST ${binding.viewportWidth}px, " +
                "coverFromCenter=${(actual - center).roundToInt()}px")
        }
        scene.coverSamples++
        scene.maxCoverError = maxOf(scene.maxCoverError, abs(actual - expected))
    }

    private fun isAlignedWithCutout(capsule: View): Boolean {
        val scale = capsule.horizontalScreenScale() ?: return false
        val center = capsule.topDisplayCutout()?.exactCenterX() ?: return true
        return abs(center - visibleCenter(capsule, scale, null)) <= 2f
    }

    fun draw(instance: Any, canvas: Canvas) {
        val binding = labels ?: return
        val contract = plugin ?: return
        val candidate = media ?: return
        val capsule = binding.target.capsule
        if (capsule !== instance || session?.token != candidate.token || !contract.hasOwner(capsule, candidate.key)) return
        binding.enforceHiddenWaveform()
        val appReturning = keepNativeDuringAppReturn(binding)
        if (binding.nativeWhilePaused && !binding.hasNativeReturn) {
            binding.drawPausedWaveform(canvas)
            return
        }
        val animatedWidth = contract.animatedDrawingWidth(capsule)
        if (!binding.hasNativeReturn && animatedWidth == null && centeredMedia[capsule] != candidate.key && capsule.width > 0) {
            val center = capsule.topDisplayCutout()?.exactCenterX()
            val scale = capsule.horizontalScreenScale()
            if (center != null && scale != null && abs(center - visibleCenter(capsule, scale, null)) <= 2f) {
                centeredMedia[capsule] = candidate.key
            }
        }
        val result = binding.draw(canvas, animatedWidth, appReturning)
        if (appReturning) trace("native/app-return/draw", result)
        binding.drawPausedWaveform(canvas)
        currentMediaCardScene(binding)?.takeIf { result == "LYRICS_DRAWN" }?.let {
            val visibleWidth = minOf(binding.viewportWidth, animatedWidth ?: capsule.width)
            if (it.peakDrawnWidth == 0) {
                trace("card/viewport", "${it.name} FIRST_DRAW ${visibleWidth}px/${capsule.width}px, native=$animatedWidth")
            }
            it.peakDrawnWidth = maxOf(it.peakDrawnWidth, visibleWidth)
            if (visibleWidth == capsule.width) it.widestUnclipped = maxOf(it.widestUnclipped, visibleWidth)
        }
        trace("draw", result)
        val frame = tintDrawFrame
        if (lastTintDrawFrame != frame || lastTintDrawResult != result) {
            lastTintDrawFrame = frame
            lastTintDrawResult = result
            if (frame != null) trace("tint/draw", "result=$result, $frame, ${binding.paintDiagnostics()}")
        }
    }

    fun useCurrentMediaCloseBounds(shape: NativeContract.Plugin.CloseAnimation.Shape): Boolean {
        if (Looper.myLooper() != main.looper || !settings.enabled || isCos16Mode) return false
        val binding = labels ?: return false
        val capsule = binding.target.capsule
        if (shape.capsule !== capsule || shape.container !== capsule.parent ||
            !capsule.isLaidOut || capsule.width <= 0 || capsule.height <= 0) return false
        if (closingMedia != null) return hasClosingLayout()
        // The native close builder can run before the controller's destruction callback.
        val active = media ?: return false
        return session?.token == active.token && binding.hasCustomContent &&
            (!binding.nativeWhilePaused || binding.hasNativeReturn) &&
            ownsCloseView(capsule, shape.container, active.key, allowRemovedItem = true)
    }

    fun anchorMediaClose(shape: NativeContract.Plugin.CloseAnimation.Shape, animator: ValueAnimator) {
        if (Looper.myLooper() != main.looper || !settings.enabled) return
        val contract = plugin ?: return
        val currentRoot = root ?: return
        val capsule = shape.capsule
        val container = shape.container
        val key = centeredMedia[capsule] ?: return
        if (capsule.parent !== container || !contract.belongs(container, currentRoot) ||
            !contract.hasOwner(capsule, key) || !contract.isSingleLane(container)) return

        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationStart(animation: Animator) {
                nativeWidthAnimationStarted(capsule)
            }
        })
        var reported = false
        var valid = true
        // The OEM listener writes the animated rectangle first. Keep its size and move both edges
        // by the same amount using the current on-screen position, even if the parent remeasures.
        animator.addUpdateListener(object : ValueAnimator.AnimatorUpdateListener {
            override fun onAnimationUpdate(animation: ValueAnimator) {
                if (!valid) return
                try {
                    if (!settings.enabled || plugin !== contract || root !== currentRoot ||
                        centeredMedia[capsule] != key ||
                        capsule.parent !== container || !capsule.isAttachedToWindow ||
                        !contract.hasOwner(capsule, key) || !contract.isSingleLane(container)) {
                        valid = false
                        return
                    }
                    val center = capsule.topDisplayCutout()?.exactCenterX() ?: return
                    val parentScale = container.horizontalScreenScale() ?: return
                    val capsuleScale = capsule.scaleX * parentScale
                    if (capsuleScale <= 0f || capsule.width <= 0) return
                    val nativeCenter = visibleCenter(capsule, capsuleScale, contract.animatedDrawingWidth(capsule))
                    val offset = capsuleCloseOffset(center, nativeCenter, parentScale)
                    if (offset == 0) return
                    capsule.offsetLeftAndRight(offset)
                    if (!reported) {
                        reported = true
                        trace("close geometry", "offsetPx=$offset, nativeCenter=$nativeCenter, cutoutCenter=$center")
                    }
                } catch (failure: Throwable) {
                    if (!isExpectedFailure(failure)) throw failure
                    valid = false
                    report("Media close frame", failure)
                }
            }
        })
    }

    private fun visibleCenter(capsule: View, screenScale: Float, animatedWidth: Int?): Float {
        capsule.getLocationOnScreen(centerLocation)
        val center = if (animatedWidth == null) capsule.width / 2f
        else nativeCapsuleClipLeft(capsule.measuredWidth, animatedWidth) + animatedWidth / 2f
        return centerLocation[0] + center * screenScale
    }

    private fun View.horizontalScreenScale(): Float? {
        var view: View? = this
        var scale = 1f
        while (view != null) {
            if (view.rotation != 0f || view.rotationX != 0f || view.rotationY != 0f) return null
            scale *= view.scaleX
            view = view.parent as? View
        }
        return scale.takeIf { it.isFinite() && it > 0f }
    }

    fun stabilizeMediaContentFrame(callback: Any): (() -> Unit)? {
        val contract = plugin ?: return null
        val binding = labels ?: return null
        if (binding.nativeWhilePaused || binding.hasNativeReturn || binding.hasNativeTakeover ||
            keepNativeDuringAppReturn(binding)) return null
        val target = binding.target
        val active = target.capsule
        val key = media?.takeUnless { it.token == destroyedToken }?.key ?: return null
        if (!active.isShown || active.width <= 0 || !contract.hasOwner(active, key)) return null
        if (binding.hasNativeBoundsAnimation || contract.isAnimatingWidth(active)) return null
        val animation = contract.animation ?: return null
        val view = animation.view(callback)
        // A frame callback may run between the OEM's measurements. Use only the existing binding.
        if (!target.isContentPage(view)) return null
        return animation.stabilize(callback, view)?.also {
            trace("content/width", "KEPT_MEDIA_WIDTH=${active.width}")
        }
    }

    fun retainPausedCapsule(callback: Any): Boolean {
        val timeout = host.pauseTimeout ?: return false
        return pauseTimeout.retain { timeout.matches(it, callback) }.also { retained ->
            if (retained) diagnostics.note("Paused media capsule retained at native status bar timeout")
        }
    }

    private fun updatePauseOwner(binding: CapsuleLabels? = null, restore: Boolean = true) {
        val timeout = host.pauseTimeout ?: return
        val active = media
        val watch = session
        val controller = mediaController.get()
        val next = if (settings.enabled && settings.pauseBehavior == PauseBehavior.KEEP_CURRENT &&
            binding?.hasCustomContent == true && active != null &&
            controller != null && watch?.token == active.token && watch.isPaused) {
            NativeContract.PauseOwner(controller, active.key, active.token, active.owner)
        } else null
        pauseTimeout.update(next, restore)?.let { owner ->
            timeout.restore(owner) { report("Media pause timeout restore", it) }
        }
    }

    fun contentChanged(container: Any) {
        val currentRoot = root ?: return
        if (!settings.enabled || plugin?.belongs(container, currentRoot) != true) return
        labels?.takeIf {
            closingMedia?.binding !== it && !it.hasNativeReturn &&
                it.target.capsule.parent === container && currentMediaCardScene(it) == null &&
                !isInterludeHandoffPending(it)
        }?.suspendViewport()
        // Add the sizing child before the OEM measures the new item and captures animation bounds.
        val refreshPending = main.hasCallbacks(refresh)
        if (refreshPending) main.removeCallbacks(refresh)
        protect("Capsule content") { refreshTarget(forceRender = refreshPending) }
        if (container is ViewGroup) prepareAppReturnSizing(container)
    }

    private fun prepareAppReturnSizing(container: ViewGroup) {
        val binding = labels ?: return
        val capsule = binding.target.capsule
        if (capsule.parent !== container || capsule === appReturnSizedCapsule ||
            !keepNativeDuringAppReturn(binding) || !capsule.isLayoutRequested && binding.hasNativeBoundsAnimation) return
        val width = binding.sizeForAppReturn() ?: return
        appReturnSizedCapsule = capsule
        trace("native/app-return/size", "PREPARE target=$width, measured=${capsule.measuredWidth}")
    }

    private fun loadPreferences() {
        val appContext = hostView?.context?.applicationContext
            ?: if (isCos16Mode) resolveAppContext() else null
        if (appContext == null) return
        if (!lyricModeRegistered) {
            try {
                CapsuleLyricModeSync.registerSystemUi(appContext, main) { next ->
                    val modeChanged = superLyricOnly != next.superLyricOnly
                    if (modeChanged || searchedPackages != next.searchedPackages) {
                        superLyricOnly = next.superLyricOnly
                        searchedPackages = next.searchedPackages
                        protect("Capsule lyric mode") {
                            if (modeChanged) session?.reselectLyrics()
                            if (labels == null) postRefresh() else render()
                        }
                    }
                }
                lyricModeRegistered = true
            } catch (failure: Exception) {
                report("Register capsule lyric mode", failure)
            }
        }
        if (!settingsUpdateRegistered) {
            try {
                CapsuleSettingsUpdate.register(appContext, modulePackage, main) { next ->
                    receivedCommittedSettings = true
                    main.removeCallbacks(applyPreferences)
                    trace("preferences", "COMMIT_RECEIVED")
                    protect("Committed capsule settings") { applySettings(next) }
                }
                settingsUpdateRegistered = true
            } catch (failure: Exception) {
                report("Register committed capsule settings", failure)
            }
        }
        if (preferences != null) return
        main.removeCallbacks(connect)
        try {
            val prefs = remotePreferences()
            prefs.registerOnSharedPreferenceChangeListener(onPreferences)
            preferences = prefs
            diagnostics.note("Remote preferences connected")
            if (!receivedCommittedSettings) readPreferences()
        } catch (failure: Throwable) {
            if (!isExpectedFailure(failure)) throw failure
            preferences?.unregisterOnSharedPreferenceChangeListener(onPreferences)
            preferences = null
            if (!receivedCommittedSettings) {
                stopObservation()
                settings = CapsuleSettings(enabled = false)
            }
            diagnostics.failure("Remote preferences attempt ${preferenceAttempts + 1}", failure)
            setStatus("Remote preferences unavailable")
            if (++preferenceAttempts <= 3) main.postDelayed(connect, 1200)
            return
        }
        if (!settings.enabled) setStatus("Lyrics disabled")
    }

    private fun startObservation() {
        val view = hostView ?: return
        if (!settings.enabled || observer?.isAlive == true) return
        observer = view.viewTreeObserver.takeIf { it.isAlive }?.also {
            it.addOnGlobalLayoutListener(globalLayout)
            it.addOnPreDrawListener(preDraw)
        }
    }

    private fun stopObservation(releaseMedia: Boolean = true) {
        main.removeCallbacks(finishDisabledObservation)
        main.removeCallbacks(refresh)
        layoutChanged = false
        if (releaseMedia) clearMediaRetry()
        observer?.takeIf { it.isAlive }?.let {
            it.removeOnPreDrawListener(preDraw)
            it.removeOnGlobalLayoutListener(globalLayout)
        }
        observer = null
        if (releaseMedia) {
            mediaOwnerBlocked = false
            releaseSession()
            media = null
        }
        detachPlugin()
    }

    private fun detachPlugin() {
        mediaCardScene = null
        if (plugin != null) diagnostics.note("Native capsule plugin hooks detached, count=${pluginHooks.size}")
        clearLabels()
        centeredMedia.clear()
        pluginHooks.forEach { it.unhook() }
        pluginHooks = emptyList()
        viewportHookInstalled = false
        plugin = null
        root = null
    }

    private fun readMedia() {
        val controller = mediaController.get()
        val candidate = if (controller == null) {
            trace("media", "NO_CONTROLLER_CALLBACK")
            null
        } else {
            host.activeMedia(controller, dispatched) { trace("media", it) }
        }
        // Enumerating installed apps is expensive. Match the verified media owner's package
        // directly so the blacklist check never has to load the application list.
        val wasBlocked = mediaOwnerBlocked
        mediaOwnerBlocked = candidate?.owner in settings.nativeMediaPackages
        if (mediaOwnerBlocked) {
            if (wasBlocked) return
            clearMediaRetry()
            if (isCos16Mode) {
                labels?.target?.capsule?.let(::restoreCapsuleMetrics)
                aodOverlay.restoreNative()
            }
            releaseSession()
            media = null
            return
        }
        val previous = media
        if (candidate == null && previous != null && labels != null) {
            val now = SystemClock.uptimeMillis()
            val missingSince = mediaMissingSince ?: now.also { mediaMissingSince = it }
            val remaining = MEDIA_HANDOFF_MS - (now - missingSince)
            if (remaining > 0L) {
                if (!main.hasCallbacks(retryMedia)) main.postDelayed(retryMedia, remaining)
                return
            }
        }
        clearMediaRetry()
        if (candidate?.token != previous?.token || candidate?.owner != previous?.owner) {
            // A player handoff can reuse the same native card. Keep its sizing child attached
            // while switching sessions so the OEM does not measure a different width in between.
            val reuseLabels = closingMedia == null && candidate != null && candidate.key == previous?.key && labels?.let {
                plugin?.hasOwner(it.target.capsule, candidate.key) == true
            } == true
            val keepClosingLayout = candidate == null && retainClosingLayout(previous)
            releaseSession(keepLabels = reuseLabels, keepClosingLayout = keepClosingLayout)
            if (candidate != null && candidate.token != destroyedToken) destroyedToken = null
        }
        media = candidate
    }

    private fun clearMediaRetry() {
        main.removeCallbacks(retryMedia)
        mediaMissingSince = null
    }

    private fun postRefresh() {
        if (settings.enabled && !main.hasCallbacks(refresh)) main.post(refresh)
    }

    private fun refreshTarget(forceRender: Boolean) {
        layoutChanged = false
        if (!settings.enabled) return
        if (mediaOwnerBlocked) {
            setStatus("Native media capsule kept for blacklisted player")
            return
        }
        val view = hostView?.takeIf { it.isAttachedToWindow }
        val currentRoot = if (view == null) {
            trace("root", "HOST_NOT_ATTACHED")
            null
        } else {
            NativeContract.root(view) { trace("root", it) }
        }
        if (root !== currentRoot) {
            detachPlugin()
            root = currentRoot
            val loader = currentRoot?.javaClass?.classLoader
            if (currentRoot != null) trace("plugin loader", "present=${loader != null}, root=${currentRoot.javaClass.name}")
            if (currentRoot != null && loader != null && rejectedLoader.get() !== loader) {
                try {
                    val contract = NativeContract.Plugin(loader, currentRoot.resources) { feature, failure ->
                        report("Optional $feature", failure)
                    }
                    diagnostics.note("Required plugin classes, drawing method and 7 named resource IDs resolved")
                    pluginHooks = installPlugin(contract, this)
                    plugin = contract
                    Log.i(TAG, "Capsule plugin contract ready")
                    trace("plugin", "BOUND, animation_stabilizer=${contract.animation != null}")
                } catch (failure: Throwable) {
                    if (!isExpectedFailure(failure)) throw failure
                    rejectedLoader = WeakReference(loader)
                    trace("plugin", "REJECTED")
                    report("Plugin contract", failure)
                }
            }
        }
        if (currentRoot == null || plugin == null) {
            setStatus(if (currentRoot != null && rejectedLoader.get() === currentRoot.javaClass.classLoader) {
                "Native capsule plugin contract did not match"
            } else "Waiting for native capsule plugin")
            return
        }
        val candidate = media?.takeUnless { it.token == destroyedToken }
        if (closingMedia != null) {
            if (candidate == null && hasClosingLayout()) return
            clearLabels()
        }
        val target = candidate?.let { active ->
            plugin?.findTarget(currentRoot, active.key, labels?.target) { trace("target", it) }
        }
        if (candidate == null || target == null) {
            clearLabels()
            if (isCos16Mode) {
                ensureSessionForCos16Aod()
                renderAodOnly()
            }
            setStatus(if (candidate == null) "Waiting for native media notification" else "Native media capsule not visible")
            return
        }
        val newSession = session?.token != candidate.token
        if (newSession) {
            val controller = MediaController(currentRoot.context, candidate.token)
            if (controller.packageName != candidate.owner) {
                releaseSession()
                setStatus("Native media and session owner differ")
                return
            }
            val watch = Session(candidate.token, controller)
            session = watch
            val ownerVersion = runCatching {
                val info = currentRoot.context.packageManager.getPackageInfo(candidate.owner, 0)
                "${info.versionName} (${info.longVersionCode})"
            }.getOrDefault("unavailable")
            diagnostics.note("Media session bound, owner verified, player=${candidate.owner}, version=$ownerVersion")
            controller.registerCallback(watch, main)
            watch.metadataChanged(controller.metadata)
            watch.playbackChanged(controller.playbackState)
        }
        val newBinding = labels?.target != target
        if (newBinding) {
            clearLabels()
            labels = CapsuleLabels(target, modulePackage, isCos16 = isCos16Mode) { diagnostics.failure("Japanese lyric font", it) }
                .also { binding -> binding.keepNativeAppReturn = { keepNativeDuringAppReturn(binding) } }
            nativeBorderProgress = CapsuleBorderProgress(target.capsule)
            Log.i(TAG, "Verified native media capsule label slots")
            fun node(view: View) = "${view.javaClass.name}(${view.width}x${view.height},shown=${view.isShown})"
            diagnostics.note("Native capsule bound: capsule=${node(target.capsule)}, titleFrame=${node(target.title.frame)}, title=${node(target.title.stock)}")
            diagnostics.note("Native capsule slots: translationFrame=${node(target.translation.frame)}, translation=${node(target.translation.stock)}, artwork=${node(target.artwork)}, waveform=${node(target.waveform)}")
            updateRealtimeMediaWave()
        }
        if (forceRender || newSession || newBinding || renderedShown != target.capsule.isShown) {
            render()
        } else {
            labels?.maintainNativeSizing()
        }
    }

    private fun render() {
        if (!settings.enabled || closingMedia != null) return
        val binding = labels ?: run {
            if (isCos16Mode) renderAodOnly()
            return
        }
        val currentRoot = root ?: run {
            if (isCos16Mode) renderAodOnly()
            return
        }
        val candidate = media ?: return
        // Recheck ownership on every lyric boundary in case the OEM reused the view.
        if (plugin?.findTarget(currentRoot, candidate.key, binding.target) { trace("target", it) } != binding.target) {
            trace("render", "OWNER_OR_TARGET_CHANGED; restoring native content")
            clearLabels()
            if (isCos16Mode) renderAodOnly()
            return
        }
        val watch = session ?: return
        val shown = binding.target.capsule.isShown
        renderedShown = shown
        updateRealtimeMediaWave()
        if (watch.isPaused && settings.pauseBehavior == PauseBehavior.RESTORE_NATIVE) {
            // A track gap briefly reports PAUSED before the next track starts. Wait a moment
            // before handing the capsule back to the system so the gap does not resize it.
            if (!binding.nativeWhilePaused && !pauseRestorePending) {
                pauseRestorePending = true
                main.postDelayed(restorePausedNative, PAUSE_RESTORE_DELAY_MS)
            }
            return
        }
        if (pauseRestorePending) {
            pauseRestorePending = false
            main.removeCallbacks(restorePausedNative)
        }
        val tintEnabled = settings.lyricTintEnabled
        val artwork = watch.artworkSource(candidate.artwork, binding.target.artwork)
        val background = if (settings.artwork) watch.background(artwork, settings[CapsuleTuning.BLUR]) else null
        val tintSettings = if (settings.borderProgress && settings.borderProgressFollowTint && !settings.lyricTintEnabled) {
            settings.copy(lyricTintEnabled = true)
        } else settings
        val resolvedInk = watch.tint.resolve(watch.tintArtwork.bitmap, background, tintSettings,
            settings[CapsuleTuning.ISLAND_WIDTH] / 30f)
        val ink = if (settings.lyricTintEnabled) resolvedInk else LyricInk.WHITE
        val progressInk = if (settings.borderProgressFollowTint) resolvedInk else LyricInk.WHITE
        val correlation = watch.tintCorrelation()
        if (tintEnabled) {
            trace("tint/source", "$correlation, ${watch.artworkObservation}")
            trace("tint/extraction", "$correlation, ${watch.tint.extractionDetail}")
            trace("tint/contrast", "$correlation, ${watch.tint.contrastDetail}")
            trace("tint/cache", "$correlation, ${watch.tint.cacheDetail}")
        }
        trace("tint/palette", "enabled=$tintEnabled, algorithm=${settings.lyricTintMode}, " +
            "$correlation, strength=${settings[CapsuleTuning.TINT_STRENGTH]}, source=${watch.tintArtwork.origin}, backgroundSource=${watch.artworkOrigin}, " +
            "background=${background != null}, extraction=${watch.tint.extraction}, result=${watch.tint.outcome}, ${ink.diagnosticColors()}")
        val presentation = watch.timeline?.let { LyricPresentation(it, settings) }
        if (presentation == null || presentation.lines.isEmpty()) {
            if (settings.noLyricsMode == NoLyricsMode.NATIVE) {
                val player = watch.controller.packageName
                val unsearched = searchedPackages?.contains(player) == false
                val waitMs = noLyricsWaitMs(player, searchedPackages, SystemClock.elapsedRealtime() - watch.trackStartedAt)
                // Stay native if it already is (one video after another); otherwise give lyrics time to load.
                // A player that has just been added to the searched ones gets that time again.
                if (waitMs <= 0L || binding.nativeWhilePaused && unsearchedNativePlayer != player) {
                    if (unsearched) unsearchedNativePlayer = player
                    watch.nativeWithoutLyrics = true
                    // No return animation for an unsearched player: it would draw the previous lyric pill.
                    restoreNativeCapsule(binding, "Using native media capsule without timed lyrics", animate = !unsearched)
                    return
                }
                main.removeCallbacks(noLyricsCheck)
                main.postDelayed(noLyricsCheck, waitMs)
            }
            watch.nativeWithoutLyrics = false
            setLyricTick(null)
            if (isCos16Mode) aodOverlay.restoreNative()
            val trackInfo = if (settings.noLyricsMode != NoLyricsMode.EMPTY) watch.trackInfo() else null
            renderFrame(binding, trackInfo, "NO_TIMELINE", background, ink, progressInk = progressInk)
            trace("render", "NO_TIMELINE, trackInfo=${trackInfo != null}, artwork=${background != null}, shown=${binding.target.capsule.isShown}, size=${binding.target.capsule.width}x${binding.target.capsule.height}")
            setStatus(if (trackInfo != null) "Showing track info without usable lyric timing"
                else "Waiting for timed lyrics from the active session")
            return
        }
        watch.nativeWithoutLyrics = false
        main.removeCallbacks(noLyricsCheck)
        val clock = watch.playbackClock().copy(lyricDelayMs = settings[CapsuleTuning.LYRIC_DELAY].toLong())
        val now = SystemClock.elapsedRealtime()
        val uptime = SystemClock.uptimeMillis()
        val position = clock.position(now)
        val index = if (watch.hasPlaybackPosition) presentation.indexAt(position) else -1
        val line = presentation.lines.getOrNull(index)?.takeIf { it.text.isNotBlank() }
        val next = presentation.nextBoundary(index)
        val frame = if (watch.hasPlaybackPosition) {
            val trackRows = { watch.trackInfo()?.rows }
            presentation.introAt(position, trackRows) ?: presentation.frameAt(index, watch.duration, trackRows)
        } else null
        if (watch.lastLoggedLine != index) {
            watch.lastLoggedLine = index
            val mode = index.takeIf { it >= 0 }?.let(presentation::switchMode)
            diagnostics.note("[lyric schedule] index=$index/${presentation.lines.size}, positionMs=$position, range=${line?.startMs}..${line?.endMs}, scrollEnd=${frame?.endMs}, displayStart=${frame?.displayStartMs}, next=$next, mode=$mode, secondRow=${frame?.rows?.second != null}, translated=${!line?.translation.isNullOrBlank()}, shown=${binding.target.capsule.isShown}")
        }
        if (frame != null) {
            val phase = when {
                frame.isIntro -> "INTRO_DOTS"
                frame.countdown != null -> "INTERLUDE_DOTS"
                else -> "SYNCED"
            }
            renderFrame(binding, frame, phase, background, ink, clock, progressInk)
            setStatus(if (frame.countdown != null) "Rendering lyric countdown" else "Rendering lyrics in native media capsule")
        } else {
            val introInfo = if (index < 0 && settings.noLyricsMode != NoLyricsMode.EMPTY) watch.trackInfo() else null
            renderFrame(binding, introInfo, "INTRO_OR_GAP", background, ink, progressInk = progressInk)
            setStatus("Waiting for next lyric boundary")
        }
        if (isCos16Mode) {
            val aodLine = presentation.lines.getOrNull(index)
            val aodMain = aodLine?.text?.trim()?.takeIf { it.isNotEmpty() }
            val aodTr = aodLine?.translation?.trim()?.takeIf { it.isNotEmpty() }
            val aodCountdown = frame?.countdown
            val aodWakeTarget = aodCountdown?.endMs ?: next
            val aodDelay = if (clock.moving && aodWakeTarget != null) clock.delayTo(position, aodWakeTarget) else null
            updateAodOverlay(watch, watch.timeline, index, aodMain, aodTr, aodCountdown, position, aodDelay)
            if (aodOverlay.isActive && clock.moving && aodDelay != null) {
                val alarmDelay = minOf(aodDelay, AodLyricOverlay.STEADY_DOZE_HOLD_MAX_MS - 3_000L)
                aodOverlay.scheduleDozeWakeup(alarmDelay, main) { protect("AOD lyric tick", ::render) }
            } else {
                aodOverlay.cancelDozeWakeup()
            }
        }
        val planned = if ((shown || (isCos16Mode && aodOverlay.isActive)) && next != null) {
            LyricBoundaryTick.plan(clock, next, now, uptime)
        } else null
        setLyricTick(planned)
        trace("scheduler", when {
            planned != null -> "NEXT_LINE index=$index, targetMs=$next"
            !shown || next == null -> "NO_NEXT_OR_HIDDEN index=$index, shown=$shown"
            else -> "NOT_MOVING index=$index"
        })
    }

    private fun setLyricTick(planned: LyricBoundaryTick?) {
        val previous = scheduledTick
        if (planned == previous || planned?.sameDeadline(previous) == true) return
        if (previous != null) main.removeCallbacks(tick)
        scheduledTick = planned
        if (planned != null) main.postAtTime(tick, planned.uptimeMs)
    }

    private var lastTintDrawFrame: String? = null
    private var lastTintDrawResult: String? = null

    private fun ownsNativeReturn(binding: CapsuleLabels, continuing: Boolean = false): Boolean {
        if (isCos16Mode || closingMedia != null) return false
        val contract = plugin ?: return false
        val active = media?.takeIf { it.token == session?.token } ?: return false
        val capsule = binding.target.capsule
        val container = capsule.parent as? ViewGroup ?: return false
        return capsule.isLaidOut && capsule.width > 0 && capsule.height > 0 &&
            contract.supportsInterludeViewport(capsule) && (continuing || !contract.isAnimatingWidth(capsule)) &&
            ownsCloseView(capsule, container, active.key, allowRemovedItem = false)
    }

    private fun restoreNativeCapsule(binding: CapsuleLabels, status: String, animate: Boolean = true) {
        centeredMedia.remove(binding.target.capsule)
        updateInterludeStatusBarSpace(compact = false)
        if (isCos16Mode) aodOverlay.restoreNative()
        binding.restoreForPause(animate = animate && ownsNativeReturn(binding, continuing = binding.hasNativeReturn))
        setLyricTick(null)
        main.removeCallbacks(noLyricsCheck)
        tintDrawFrame = null
        updatePauseOwner()
        setStatus(status)
    }

    private fun renderFrame(
        binding: CapsuleLabels, frame: LyricFrame?, phase: String, background: Bitmap?, ink: LyricInk,
        clock: PlaybackClock? = null, progressInk: LyricInk = ink,
    ) {
        unsearchedNativePlayer = null
        binding.render(frame, settings, background, clock, ink, progressInk, trackIdentity = session?.trackIdentity,
            tintArtworkPending = (settings.lyricTintEnabled || settings.borderProgressFollowTint) &&
                session?.tintArtwork?.bitmap == null,
            pauseTrackInfoScroll = settings.pauseTrackInfoScroll && session?.isPaused == true,
            animateNativeTakeover = !isCos16Mode && binding.target.capsule.isShown &&
                binding.target.capsule.width > 0 && !keepNativeDuringAppReturn(binding) &&
                plugin?.supportsInterludeViewport(binding.target.capsule) == true)
        updateRealtimeMediaWave()
        if (!binding.hasInterludeViewport) updateInterludeStatusBarSpace(compact = false)
        updatePauseOwner(binding)
        val kind = when {
            frame == null -> "NO_TEXT"
            frame.isTrackInfo -> "TRACK_INFO"
            frame.isIntro -> "INTRO_DOTS"
            frame.countdown != null -> "INTERLUDE_DOTS"
            else -> "LYRICS"
        }
        val detail = "${session?.tintCorrelation()}, phase=$phase, kind=$kind, secondRow=${frame?.rows?.second != null}, opacity=${settings[CapsuleTuning.FIRST_ROW_OPACITY]}/${settings[CapsuleTuning.SECOND_ROW_OPACITY]}, ${ink.diagnosticColors()}"
        tintDrawFrame = detail
        trace("tint/frame", detail)
    }

    private fun LyricInk.diagnosticColors(): String {
        val rows = "first=#${first.toUInt().toString(16)}, second=#${second.toUInt().toString(16)}"
        val stops = gradient ?: return rows
        return "$rows, gradient=#${stops.start.toUInt().toString(16)}..#${stops.end.toUInt().toString(16)}"
    }

    private fun ownsCloseView(capsule: ViewGroup, container: ViewGroup, key: String, allowRemovedItem: Boolean): Boolean {
        val contract = plugin ?: return false
        val currentRoot = root ?: return false
        return capsule.parent === container && capsule.isAttachedToWindow && capsule.isShown &&
            contract.belongs(container, currentRoot) && contract.isSingleLane(container) &&
            (contract.hasOwner(capsule, key) || allowRemovedItem && contract.hasNoItem(capsule))
    }

    private fun hasClosingLayout(): Boolean {
        val closing = closingMedia ?: return false
        return settings.enabled && labels === closing.binding &&
            ownsCloseView(closing.binding.target.capsule, closing.container, closing.key, allowRemovedItem = true)
    }

    private fun retainClosingLayout(active: NativeContract.Media?): Boolean {
        if (closingMedia != null) return hasClosingLayout()
        if (!settings.enabled || isCos16Mode || plugin?.closeAnimation == null || active == null ||
            session?.token != active.token) return false
        val binding = labels ?: return false
        val capsule = binding.target.capsule
        val container = capsule.parent as? ViewGroup ?: return false
        if (!binding.hasCustomContent || (binding.nativeWhilePaused && !binding.hasNativeReturn) ||
            !ownsCloseView(capsule, container, active.key, allowRemovedItem = true)) return false
        // Keep the sizing child in place until the native close has consumed the laid-out capsule.
        closingMedia = ClosingMedia(binding, container, active.key)
        main.postDelayed(closeMediaTimeout, MEDIA_CLOSE_LAYOUT_TIMEOUT_MS)
        return true
    }

    private fun clearLabels() {
        closingMedia = null
        main.removeCallbacks(closeMediaTimeout)
        if (pauseRestorePending) {
            pauseRestorePending = false
            main.removeCallbacks(restorePausedNative)
        }
        borderShadow?.detach()
        borderShadow = null
        interludeHandoffPendingUntil = null
        nativeBorderProgress = null
        restoreNativeDrawableWidth(labels?.target?.capsule)
        nativeDrawableWidthOwner = null
        lastNativeDrawableWidth = null
        updateInterludeStatusBarSpace(compact = false)
        updatePauseOwner()
        setLyricTick(null)
        renderedShown = null
        tintDrawFrame = null
        lastTintDrawFrame = null
        lastTintDrawResult = null
        val binding = labels
        labels = null
        boundsAnimationBinding = null
        // Hiding the capsule only pauses frame delivery; the capture stays attached to the
        // playing session until the session ends or the player, settings or playback change.
        realtimeMediaWave?.update(
            packageName = session?.controller?.packageName,
            enabled = settings.enabled && settings.showWaveform && settings.realtimeMediaWave,
            playing = session?.isPlaying == true,
            visible = false,
        )
        if (binding != null) {
            binding.close()
            diagnostics.note("Native capsule content restored and labels released")
        }
    }

    private fun releaseSession(keepLabels: Boolean = false, keepClosingLayout: Boolean = false) {
        mediaCardScene = null
        interludeHandoffPendingUntil = null
        setLyricTick(null)
        main.removeCallbacks(noLyricsCheck)
        if (pauseRestorePending) {
            pauseRestorePending = false
            main.removeCallbacks(restorePausedNative)
        }
        val current = session
        session = null
        labels?.setWaveformState(null, false, false, false)
        realtimeMediaWave?.update(packageName = null, enabled = false, playing = false, visible = false)
        current?.cancelMetadataExpiry()
        updatePauseOwner()
        when {
            keepClosingLayout -> {
                labels?.stopNativeReturnAnimator()
                labels?.cancelNativeTakeover()
                borderShadow?.detach()
                borderShadow = null
            }
            keepLabels -> {
                labels?.takeIf { it.hasNativeReturn }?.restoreForPause()
                labels?.cancelNativeTakeover()
                updateInterludeStatusBarSpace(compact = false)
                labels?.suspendViewport()
                restoreNativeDrawableWidth(labels?.target?.capsule)
            }
            else -> clearLabels()
        }
        current?.controller?.unregisterCallback(current)
    }

    private fun onMain(step: String, block: () -> Unit) {
        if (Looper.myLooper() == main.looper) protect(step, block) else main.post { protect(step, block) }
    }

    private fun protect(step: String, block: () -> Unit) {
        try {
            block()
        } catch (failure: Throwable) {
            if (!isExpectedFailure(failure)) throw failure
            report(step, failure)
            try { releaseSession() } catch (cleanup: Exception) { report("Capsule cleanup", cleanup) }
            setStatus("$step unavailable (${failure.javaClass.simpleName})")
        }
    }

    private fun trace(stage: String, detail: String) {
        if (stageMessages.put(stage, detail) == detail) return
        val message = "[$stage] $detail"
        Log.i(TAG, message)
        diagnostics.note(message)
    }

    private fun report(step: String, failure: Throwable) {
        reportFailure(step, failure)
        diagnostics.failure(step, failure)
    }

    private fun setStatus(message: String) {
        if (status == message) return
        status = message
        Log.i(TAG, message)
        diagnostics.note(message)
    }

    private inner class Session(val token: MediaSession.Token, val controller: MediaController) : MediaController.Callback() {
        private val playback = CapsulePlayback()
        private var trackSequence = 0L
        var trackIdentity = Any()
            private set
        fun tintCorrelation() = "pid=${android.os.Process.myPid()}, session=${System.identityHashCode(this)}, track=$trackSequence, calculation=${tint.calculationId}"
        val hasPlaybackPosition: Boolean get() = playback.hasPosition
        val isPlaying: Boolean get() = lastPlaybackState == PlaybackState.STATE_PLAYING
        var timeline: Timeline? = null
            private set
        var duration = 0L
            private set
        private var metadata: MediaMetadata? = null
        private var track: Track? = null
        private var raw: String? = null
        private val miguMediaIdentity = MiguMediaIdentity()
        private var previousTrackPayload: String? = null
        private var lastTrackPayload: String? = null
        private var metadataArtwork: Bitmap? = null
        private var nativeArtwork: Bitmap? = null
        private var nativeArtworkGeneration = 0
        private var nativeArtworkIsDirectBitmap = false
        private var previousNativeArtwork: Bitmap? = null
        private var selectedArtwork: Bitmap? = null
        private var selectedArtworkGeneration = 0
        private var observedMediaTint: Bitmap? = null
        private var observedMediaTintGeneration = 0
        private var bitmap: Bitmap? = null
        private var waitsForNativeArtwork = false
        var artworkOrigin = "NONE"
            private set
        var artworkObservation = "not observed"
            private set
        var tintArtwork = TintArtwork<Bitmap>(null, TintArtworkOrigin.NOT_REQUESTED)
            private set
        val tint = ArtworkLyricTint()
        private var icon: Icon? = null
        private var iconArtwork: Bitmap? = null
        private var blurred: Bitmap? = null
        private var blurStrength = -1
        private var previousArtwork: Bitmap? = null
        private var previousArtworkIcon: Icon? = null
        private var trackChanged = false
        /** When the current track started, for the [NoLyricsMode.NATIVE] wait. */
        var trackStartedAt = SystemClock.elapsedRealtime()
            private set
        /** The capsule was handed back because this track has no timed lyrics. */
        var nativeWithoutLyrics = false
        val usesNativeCapsule: Boolean
            get() = (isPaused && settings.pauseBehavior == PauseBehavior.RESTORE_NATIVE) ||
                (nativeWithoutLyrics && settings.noLyricsMode == NoLyricsMode.NATIVE)
        private var missingTrack = false
        private var trackInfoAvailable = false
        private var lastPlaybackState: Int? = null
        val isPaused: Boolean get() = lastPlaybackState == PlaybackState.STATE_PAUSED
        private var lyricStatus: String? = null
        var lastLoggedLine: Int? = null
        private val expireMetadata = Runnable {
            protect("Media metadata expiry") {
                if (session === this) {
                    timeline = null
                    raw = null
                    if (missingTrack) trackInfoAvailable = false
                    diagnostics.note("Media metadata grace period expired")
                    render()
                }
            }
        }

        fun cancelMetadataExpiry() = main.removeCallbacks(expireMetadata)

        private fun markMetadataMissing(identityMissing: Boolean = false) {
            missingTrack = identityMissing
            if ((timeline != null || identityMissing && trackInfoAvailable) && !main.hasCallbacks(expireMetadata)) {
                main.postDelayed(expireMetadata, METADATA_GRACE_MS)
            }
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) = protect("Media metadata") {
            if (session === this) {
                // A payload or artwork update is not a playback-state update. Pull a fresh
                // snapshot only on a track handoff, when playback may have arrived first.
                if (metadataChanged(metadata)) playbackChanged(controller.playbackState)
                render()
            }
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) = protect("Playback state") {
            if (session === this) {
                playbackChanged(state)
                if (labels == null) postRefresh() else render()
            }
        }

        override fun onSessionDestroyed() = protect("Session destruction") {
            if (session === this) {
                destroyedToken = token
                diagnostics.note("Media session destroyed")
                releaseSession(keepClosingLayout = retainClosingLayout(media))
                postRefresh()
            }
        }

        fun playbackChanged(state: PlaybackState?) {
            val now = SystemClock.elapsedRealtime()
            val expectedPosition = playback.clock(duration).position(now)
            if (!playback.update(state?.state, state?.position ?: -1L, state?.lastPositionUpdateTime ?: 0L,
                    state?.playbackSpeed ?: 0f, duration, now)) return
            val seek = state != null && lastPlaybackState == state.state && state.position >= 0L &&
                kotlin.math.abs(state.position - expectedPosition) > 1500L
            if (lastPlaybackState != state?.state || seek) {
                lastPlaybackState = state?.state
                if (state?.state == PlaybackState.STATE_PLAYING) updatePauseOwner(restore = false)
                diagnostics.note("Playback state=${state?.state}, positionMs=${state?.position}, speed=${state?.playbackSpeed}, seek=$seek, expectedMs=$expectedPosition, durationMs=$duration")
            }
            updateRealtimeMediaWave()
        }

        fun playbackClock(): PlaybackClock = playback.clock(duration)

        fun reselectLyrics() {
            clearTimeline()
            previousTrackPayload = null
            lastTrackPayload = null
            metadataChanged(controller.metadata)
        }

        private fun clearTimeline() {
            cancelMetadataExpiry()
            raw = null
            timeline = null
            lastLoggedLine = null
        }

        fun metadataChanged(data: MediaMetadata?): Boolean {
            if (data == null) {
                logLyrics("Media metadata missing")
                markMetadataMissing(identityMissing = true)
                return false
            }
            val nextPayload = LyricPayload.selectMetadata(superLyricOnly, data::getString)
            val rawArtist = data.getString(MediaMetadata.METADATA_KEY_ARTIST)
            val metadataArtist = if (controller.packageName == "cmccwm.mobilemusic" && rawArtist.isNullOrBlank())
                data.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) else rawArtist
            val title = miguMediaIdentity.resolve(controller.packageName,
                data.getString(MediaMetadata.METADATA_KEY_TITLE), metadataArtist,
                data.getLong(MediaMetadata.METADATA_KEY_DURATION), nextPayload,
                data.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
            val nextTrack = Track(data.getString(MediaMetadata.METADATA_KEY_MEDIA_ID), title, metadataArtist)
            if (nextTrack.id.isNullOrBlank() && nextTrack.title.isNullOrBlank()) {
                logLyrics("Media metadata has no track identity")
                markMetadataMissing(identityMissing = true)
                return false
            }
            missingTrack = false
            val changed = track != nextTrack
            if (changed) {
                tintArtworkSelection.onTrack(token to nextTrack)
                trackSequence++
                trackIdentity = Any()
                lyricStatus = null
                lastLoggedLine = null
                diagnostics.note("Track metadata changed, previous track present=${track != null}")
                trackStartedAt = SystemClock.elapsedRealtime()
                cancelMetadataExpiry()
                if (track != null) {
                    previousTrackPayload = lastTrackPayload ?: previousTrackPayload
                    lastTrackPayload = null
                    trackChanged = true
                    playback.newTrack()
                    // The OEM may still be displaying the old notification artwork during a handoff.
                    previousArtwork = metadataArtwork
                    previousArtworkIcon = icon
                    previousNativeArtwork = nativeArtwork
                    clearArtworkCache()
                }
                raw = null
                timeline = null
            }
            when {
                nextPayload == null || nextPayload == previousTrackPayload -> {
                    val key = LyricPayload.metadataKey(superLyricOnly)
                    logLyrics(if (nextPayload == null) "No $key in metadata" else "Waiting for new track $key")
                    if (superLyricOnly) clearTimeline() else markMetadataMissing()
                }
                else -> {
                    cancelMetadataExpiry()
                    if (raw != nextPayload) {
                        lastLoggedLine = null
                        raw = nextPayload
                        val parsed = LyricPayload.inspect(nextPayload, nextTrack.title, trackChanged, nextTrack.artist)
                        timeline = parsed.timeline
                        val lines = timeline?.lines
                        if (lines != null) lastTrackPayload = nextPayload
                        val outcome = if (lines == null) {
                            "[lyrics] ${parsed.outcome}, chars=${nextPayload.length}, LRC=${parsed.hasLrc}, TTML=${parsed.hasTtml}"
                        } else {
                            "[lyrics] PARSED, chars=${nextPayload.length}, lines=${lines.size}, translated=${lines.count { !it.translation.isNullOrBlank() }}, readings=${lines.count { !it.pronunciation.isNullOrBlank() }}, LRC=${parsed.hasLrc}, TTML=${parsed.hasTtml}"
                        }
                        logLyrics(outcome)
                    }
                }
            }
            metadata = data
            track = nextTrack
            trackInfoAvailable = true
            duration = data.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0L }
                ?: if (changed) 0L else duration
            return changed
        }

        private fun logLyrics(message: String) {
            if (lyricStatus == message) return
            lyricStatus = message
            diagnostics.note(message)
        }

        fun trackInfo(): LyricFrame? {
            if (!trackInfoAvailable) return null
            val name = track?.title?.trim()?.take(512)?.takeIf { it.isNotEmpty() } ?: return null
            val byline = track?.artist?.trim()?.take(512)?.takeIf { it.isNotEmpty() }
            return LyricFrame.trackInfo(name, byline)
        }

        fun aodSongTitle(): String? = track?.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }

        fun aodSongArtist(): String? = track?.artist?.trim()?.takeIf { it.isNotEmpty() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotEmpty() }

        fun aodArtwork(): Bitmap? {
            metadataArtwork?.takeUnless { it.isRecycled }?.let { return it }
            val data = metadata ?: return null
            return sequenceOf(
                MediaMetadata.METADATA_KEY_ALBUM_ART,
                MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON,
            ).mapNotNull { data.getBitmap(it) }
                .firstOrNull { !it.isRecycled }
        }

        fun background(source: Bitmap?, strength: Int): Bitmap? {
            if (blurStrength != strength) {
                blurred = source?.let { blurArtwork(it, strength) }
                blurStrength = strength
            }
            return blurred
        }

        private fun clearArtworkCache() {
            metadataArtwork = null
            nativeArtwork = null
            nativeArtworkGeneration = 0
            nativeArtworkIsDirectBitmap = false
            selectedArtwork = null
            selectedArtworkGeneration = 0
            observedMediaTint = null
            observedMediaTintGeneration = 0
            icon = null
            iconArtwork = null
            bitmap = null
            blurred = null
            blurStrength = -1
        }

        fun artworkChanged(cover: View): Boolean {
            val drawable = (cover as? ImageView)?.drawable
            val currentNative = artworkBitmap(drawable)
            val currentTint = if (settings.lyricTintEnabled) mediaTintArtwork() else null
            val watchNative = waitsForNativeArtwork || settings.lyricTintEnabled
            return (watchNative && (currentNative !== nativeArtwork ||
                (currentNative?.generationId ?: 0) != nativeArtworkGeneration ||
                (drawable is BitmapDrawable) != nativeArtworkIsDirectBitmap)) ||
                currentTint !== observedMediaTint || (currentTint?.generationId ?: 0) != observedMediaTintGeneration ||
                (selectedArtwork?.takeUnless { it.isRecycled }?.generationId ?: 0) != selectedArtworkGeneration
        }

        private fun mediaTintArtwork(): Bitmap? {
            val data = metadata ?: return null
            return sequenceOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART)
                .mapNotNull { data.getBitmap(it) }
                .firstOrNull { !it.isRecycled && it !== previousArtwork }
        }

        fun artworkSource(fallback: Icon?, cover: View): Bitmap? {
            val drawable = (cover as? ImageView)?.drawable
            nativeArtwork = artworkBitmap(drawable)
            nativeArtworkGeneration = nativeArtwork?.generationId ?: 0
            nativeArtworkIsDirectBitmap = drawable is BitmapDrawable
            observedMediaTint = if (settings.lyricTintEnabled) mediaTintArtwork() else null
            observedMediaTintGeneration = observedMediaTint?.generationId ?: 0
            tintArtwork = tintArtworkSelection.select(
                settings.lyricTintEnabled, observedMediaTint, nativeArtwork.takeIf { nativeArtworkIsDirectBitmap },
                nativeArtworkGeneration, trackIdentified = track != null && !missingTrack,
            )
            if (!settings.lyricTintEnabled && !settings.artwork) return null

            val data = metadata
            val current = data?.let {
                fun currentBitmap(key: String) = it.getBitmap(key)?.takeUnless { image ->
                    image.isRecycled || image === previousArtwork
                }
                currentBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: currentBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: currentBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            }
            val currentIcon = fallback?.takeUnless { it === previousArtworkIcon }
            if (icon !== currentIcon) {
                icon = currentIcon
                iconArtwork = null
            }
            if (current == null && iconArtwork == null && currentIcon != null &&
                (currentIcon.type == Icon.TYPE_BITMAP || currentIcon.type == Icon.TYPE_ADAPTIVE_BITMAP)) {
                val context = hostView?.context
                if (context != null) iconArtwork = artworkBitmap(currentIcon.loadDrawable(context))
            }
            metadataArtwork = current
            val iconBitmap = iconArtwork?.takeUnless { it.isRecycled }
            waitsForNativeArtwork = cover is ImageView && current == null && iconBitmap == null
            // The verified slot may still carry the preceding track's cover while the OEM updates it.
            val nativeBitmap = nativeArtwork?.takeUnless { it === previousNativeArtwork }
            val source = current ?: iconBitmap ?: nativeBitmap
            artworkOrigin = when {
                current != null -> "MEDIA_METADATA"
                iconBitmap != null -> "NOTIFICATION_BITMAP"
                nativeBitmap != null -> "NATIVE_COVER"
                else -> "NONE"
            }
            artworkObservation = "origin=$artworkOrigin, metadataBitmap=${current != null}, " +
                "notificationType=${fallback?.type}, notificationBitmap=${iconBitmap != null}, " +
                "nativeView=${cover.javaClass.simpleName}, drawable=${drawable?.javaClass?.simpleName}, nativeBitmap=${nativeBitmap != null}, " +
                "priorNotificationIgnored=${fallback != null && currentIcon == null}, " +
                "priorNativeIgnored=${nativeArtwork != null && nativeBitmap == null}, " +
                "tintAlbumArtReady=${observedMediaTint != null}, tintSource=${tintArtwork.origin}, " +
                "waitingForNative=$waitsForNativeArtwork, selected=${source?.width}x${source?.height}, config=${source?.config}, " +
                "identity=${source?.let(System::identityHashCode)}, generation=${source?.takeUnless { it.isRecycled }?.generationId}"
            trace("tint/metadata", "${tintCorrelation()}, albumArt=${data?.containsKey(MediaMetadata.METADATA_KEY_ALBUM_ART)}, art=${data?.containsKey(MediaMetadata.METADATA_KEY_ART)}, displayIcon=${data?.containsKey(MediaMetadata.METADATA_KEY_DISPLAY_ICON)}, selectedCacheHit=${selectedArtwork === source && bitmap?.isRecycled != true}")
            val sourceGeneration = source?.generationId ?: 0
            if (selectedArtwork === source && selectedArtworkGeneration == sourceGeneration && bitmap?.isRecycled != true) return bitmap
            selectedArtwork = source
            selectedArtworkGeneration = sourceGeneration
            blurred = null
            blurStrength = -1
            bitmap = source?.let {
                val longest = maxOf(it.width, it.height)
                if (longest <= 128) it else Bitmap.createScaledBitmap(it,
                    (it.width * 128f / longest).roundToInt().coerceAtLeast(1),
                    (it.height * 128f / longest).roundToInt().coerceAtLeast(1), true)
            }
            return bitmap
        }

    }

    private data class Track(val id: String?, val title: String?, val artist: String?)

    private data class ClosingMedia(val binding: CapsuleLabels, val container: ViewGroup, val key: String)

    private data class MediaCardScene(
        val container: ViewGroup,
        val token: MediaSession.Token,
        val key: String,
        val name: String,
        val expiresAt: Long,
        var ended: Boolean = false,
        var peakDrawnWidth: Int = 0,
        var widestUnclipped: Int = 0,
        var coverSamples: Int = 0,
        var maxCoverError: Float = 0f,
    )

    private companion object {
        const val MEDIA_HANDOFF_MS = 300L
        const val PAUSE_RESTORE_DELAY_MS = 500L
        const val MEDIA_CLOSE_LAYOUT_TIMEOUT_MS = 750L
        const val METADATA_GRACE_MS = 750L
        const val CARD_SCENE_MS = 2_000L
        val APP_RETURN_SCENES = setOf("APP_TO_CAPSULE_WITH_NONE", "APP_TO_CAPSULE")
        val INTERLUDE_HANDOFF_SCENES = setOf(
            "CAPSULE_TO_CARD", "CARD_TO_CAPSULE", "CARD_TO_CAPSULE_BY_INTERRUPT",
            "SINGLE_CAPSULE_TO_APP", "APP_TO_CAPSULE_WITH_NONE", "APP_TO_CAPSULE", "CAPSULE_DISAPPEAR",
        )
    }
}
