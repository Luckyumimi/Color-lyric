package shop.terramoor.github.io.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Paint
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import shop.terramoor.github.io.lyrics.LyricFrame
import shop.terramoor.github.io.lyrics.PlaybackClock
import shop.terramoor.github.io.settings.CapsuleSettings
import shop.terramoor.github.io.settings.CapsuleTuning
import shop.terramoor.github.io.settings.LineMotion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Draws lyrics over the OEM capsule surface and leaves the OEM controls in their own views. */
internal class CapsuleLabels(
    val target: NativeContract.Target,
    modulePackage: String = target.capsule.context.packageName,
    private val isCos16: Boolean = false,
    onFontFailure: (Throwable) -> Unit = {},
) {
    private val capsule = target.capsule
    private val waveformBounds = RectF()
    private val waveformPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hdrWindow = CapsuleHdrWindow(capsule)
    private val density = capsule.resources.displayMetrics.density
    private val japaneseFont: JapaneseLyricFont = JapaneseLyricFont(capsule.context, modulePackage, onFontFailure) {
        displaySettings?.let { strip.update(displayLine, it, ink); capsule.invalidate() }
    }
    private val strip: CapsuleLyricStrip = CapsuleLyricStrip(density, japaneseFont::typeface).apply {
        customTypeface = japaneseFont::customTypeface
    }
    private val coverVisibility = NativeSlotVisibility(target.artwork)
    private val waveformVisibility = NativeSlotVisibility(target.waveform)
    private val leftSectionVisibility = if (isCos16) target.leftSection?.takeIf { it !== target.capsule }?.let(::NativeSlotVisibility) else null
    private val rightSectionVisibility = if (isCos16) target.rightSection?.takeIf { it !== target.capsule }?.let(::NativeSlotVisibility) else null
    private val titleStockVisibility = target.title.stock.takeIf {
        it !== capsule && it !== target.artwork && it !== target.waveform
    }?.let(::NativeSlotVisibility)
    private val translationStockVisibility = target.translation.stock.takeIf {
        it !== capsule && it !== target.title.stock && it !== target.artwork && it !== target.waveform
    }?.let(::NativeSlotVisibility)
    private val filler = View(capsule.context).apply {
        visibility = View.INVISIBLE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val backgrounds = CapsuleColorTransition<Bitmap?>(null)
    private val inks = CapsuleColorTransition(LyricInk.WHITE)
    private val progressInks = CapsuleColorTransition(LyricInk.WHITE)
    private val layerBlend = CapsuleLayerBlend()
    private var requestedArtwork: Bitmap? = null
    private var requestedInk = LyricInk.WHITE
    private var requestedProgressInk = LyricInk.WHITE
    private var artworkHoldUntil = 0L
    private var inkHoldUntil = 0L
    private var ink = LyricInk.WHITE
    private var dimAlpha = 0
    private var displayLine: LyricFrame? = null
    private var displayTrackIdentity: Any? = null
    private var clock: PlaybackClock? = null
    private var countdownReentryMs: Long? = null
    private var trackInfoShown = false
    private val trackInfoMarquee = TrackInfoDisplayMarquee()
    private val redrawContent = Runnable { if (capsule.isShown) capsule.invalidate() }
    private var displaySettings: CapsuleSettings? = null
    private var realtimeWaveLevels: FloatArray? = null
    private enum class Waveform { NATIVE, HIDDEN, BARS, FLAT }

    private var waveform = Waveform.NATIVE
    private var animateWaveform = false
    private var waveformLoopPosted = false
    private var waveformPhaseStart = 0L
    private var requestedLyricHdrRatio = 1f

    private val waveformLoop = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            waveformLoopPosted = false
            if (!animateWaveform || realtimeWaveLevels != null) return
            capsule.postInvalidateOnAnimation()
            waveformLoopPosted = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
    private var requestedProgressHdrRatio = 1f
    private var sizedParams: ViewGroup.LayoutParams? = null
    private var nativeWidth = 0
    private var nativeMinimumWidth = capsule.minimumWidth
    private var appliedWidth: Int? = null
    private var nativeTakeover: ValueAnimator? = null
    private var nativeReturn: ValueAnimator? = null
    private var nativePresentationWidth: Int? = null
    private var takeoverFillerFraction = 1f
    val hasNativeReturn: Boolean get() = nativeReturn != null
    private var takeoverWaitUntil: Long? = null
    private var takeoverWidth: Int? = null
    private var takeoverProgress = 1f
    private var replaceNativeText = isCos16
    val hasNativeTakeover: Boolean get() = takeoverWaitUntil != null || nativeTakeover != null
    private val viewport = CapsuleVisualViewport(target)
    private val contentWidth = NativeCapsuleContentWidth(target)
    private var viewportStartedAt: Long? = null
    private var viewportPosition: Long? = null
    private val artworkBackground = CapsuleArtworkBackground()
    private val area = RectF()
    private val artworkArea = RectF()
    private val clip = Path()
    private val nativeClip = CapsuleNativeClip()
    private val location = IntArray(2)

    val hasCustomContent: Boolean get() = displayLine != null || backgrounds.needsBackground()
    val hasInterludeViewport: Boolean get() = displayLine?.countdown?.isIntro == false
    val viewportWidth: Int get() = (capsule.width - viewport.inset * 2).coerceAtLeast(0)
    val hasCompactViewport: Boolean get() = viewport.inset > 0
    val coverAnchorX: Float? get() = viewport.coverAnchorX
    var nativeWhilePaused = false
        private set

    fun render(
        frame: LyricFrame?, settings: CapsuleSettings, artwork: Bitmap?,
        clock: PlaybackClock? = null, ink: LyricInk = LyricInk.WHITE,
        progressInk: LyricInk = ink, trackIdentity: Any? = null, tintArtworkPending: Boolean = false,
        pauseTrackInfoScroll: Boolean = false, animateNativeTakeover: Boolean = false,
    ) {
        if (displaySettings == null) {
            nativeMinimumWidth = capsule.minimumWidth
            nativePresentationWidth = capsule.width.takeIf { capsule.isShown && capsule.isLaidOut && it > 0 }
        }
        val reversingReturn = hasNativeReturn
        stopNativeReturnAnimator()
        nativeWhilePaused = false
        val line = if (frame != null && !frame.isTrackInfo && frame.countdown == null &&
            trackIdentity != null && trackIdentity === displayTrackIdentity &&
            clock?.moving == true && settings.motion != LineMotion.NONE
        ) {
            val position = clock.position(SystemClock.elapsedRealtime())
            val outgoing = displayLine
            when {
                outgoing?.isTrackInfo == true && trackInfoShown -> frame.copy(
                    priorRows = outgoing.rows, priorCountdown = null,
                    priorTrackProgress = trackInfoMarquee.progress, motionStartMs = position,
                )
                outgoing?.priorTrackProgress != null && outgoing.displayStartMs == frame.displayStartMs &&
                    position in outgoing.motionStartMs until (outgoing.motionStartMs + LYRIC_MOTION_DURATION_MS) -> frame.copy(
                        priorRows = outgoing.priorRows, priorCountdown = null,
                        priorTrackProgress = outgoing.priorTrackProgress, motionStartMs = outgoing.motionStartMs,
                    )
                else -> frame
            }
        } else frame
        if ((displaySettings == null || reversingReturn) && animateNativeTakeover &&
            (line != null || artwork != null) && ValueAnimator.areAnimatorsEnabled()) {
            takeoverWaitUntil = SystemClock.elapsedRealtime() + NATIVE_TAKEOVER_WAIT_MS
            if (!reversingReturn) takeoverProgress = 0f
            takeoverFillerFraction = takeoverProgress
            replaceNativeText = true
        } else if (reversingReturn) {
            takeoverProgress = 1f
        }
        if (keepNativeAppReturn() && line != null) replaceNativeText = true
        val showingTrackInfo = line?.isTrackInfo == true && capsule.isShown
        val trackInfoVisibilityChanged = trackInfoShown != showingTrackInfo
        trackInfoShown = showingTrackInfo
        if (displayLine != line || trackInfoVisibilityChanged) {
            capsule.removeCallbacks(redrawContent)
            trackInfoMarquee.reset()
        }
        val marqueePauseChanged = trackInfoMarquee.setPaused(SystemClock.elapsedRealtime(),
            line?.isTrackInfo == true && pauseTrackInfoScroll)
        if (marqueePauseChanged) capsule.removeCallbacks(redrawContent)
        val changed = displayLine != line || displaySettings != settings || requestedArtwork !== artwork ||
            this.clock != clock || requestedInk != ink || requestedProgressInk != progressInk || trackInfoVisibilityChanged
        if (displayLine?.countdown != line?.countdown || displayTrackIdentity !== trackIdentity ||
                displaySettings?.showCover != settings.showCover || displaySettings?.showWaveform != settings.showWaveform ||
                displaySettings?.get(CapsuleTuning.ISLAND_WIDTH) != settings[CapsuleTuning.ISLAND_WIDTH]) {
            suspendViewport()
        }
        val now = SystemClock.elapsedRealtime()
        val previousClock = this.clock
        val countdown = line?.countdown
        val position = clock?.position(now)
        if (countdown == null || displayTrackIdentity !== trackIdentity) countdownReentryMs = null
        if (countdown != null && clock != null && position != null) {
            val newGap = displayLine?.countdown != countdown || displayTrackIdentity !== trackIdentity
            val jumped = previousClock != null && clock.updatedAtMs != previousClock.updatedAtMs &&
                abs(position - previousClock.position(now)) >= 500L
            if (jumped || newGap) {
                // A late attach/seek restarts the dots from the landed position using the remaining time.
                countdownReentryMs = position.takeIf { jumped || position - countdown.startMs >= 500L }
            }
        }
        val previousSettings = displaySettings
        val animate = keepsColorTransition(previousSettings, settings) && ValueAnimator.areAnimatorsEnabled()
        if (animate && displayTrackIdentity != null && displayTrackIdentity !== trackIdentity) {
            val deadline = now + CapsuleColorTransition.ARTWORK_WAIT_MS
            artworkHoldUntil = if (settings.artwork && backgrounds.needsBackground()) deadline else 0L
            inkHoldUntil = if ((settings.lyricTintEnabled && inks.target != LyricInk.WHITE) ||
                (settings.borderProgressFollowTint && progressInks.target != LyricInk.WHITE)) deadline else 0L
        }
        requestedArtwork = artwork
        requestedInk = ink
        requestedProgressInk = progressInk
        if (!animate) {
            artworkHoldUntil = 0L
            inkHoldUntil = 0L
            backgrounds.snap(artwork)
            inks.snap(ink)
            progressInks.snap(progressInk)
        } else {
            if (artwork != null) artworkHoldUntil = 0L
            if (!tintArtworkPending) inkHoldUntil = 0L
            advanceColors(now)
        }
        viewportPosition = null
        this.clock = clock
        displayLine = line
        displayTrackIdentity = trackIdentity
        displaySettings = settings
        requestedLyricHdrRatio = if (settings.hdrLyricHighlight &&
            (settings.hdrFirstRow || settings.hdrSecondRow || settings.hdrTrackInfo || settings.hdrBackground || settings.hdrCountdown)) {
            settings[CapsuleTuning.HDR_LYRIC_BRIGHTNESS] / 100f
        } else 1f
        requestedProgressHdrRatio = if (settings.hdrLyricHighlight && settings.borderProgress && settings.borderProgressHdr) {
            settings[CapsuleTuning.HDR_LYRIC_BRIGHTNESS] / 100f
        } else 1f
        hdrWindow.setRequestedRatio(maxOf(requestedLyricHdrRatio, requestedProgressHdrRatio))
        japaneseFont.requestCustom(settings.customLyricFontId.takeIf { settings.japaneseLyricFont })
        enforceNativeVisibility()
        dimAlpha = alpha(settings[CapsuleTuning.ARTWORK_DIM])
        if (changed) {
            strip.update(line, settings, this.ink)
        }
        if (changed || marqueePauseChanged) capsule.invalidate()
        maintainNativeSizing()
    }

    private fun advanceColors(now: Long) {
        if (now >= artworkHoldUntil) backgrounds.moveTo(requestedArtwork, now)
        if (now >= inkHoldUntil) {
            inks.moveTo(requestedInk, now)
            progressInks.moveTo(requestedProgressInk, now)
        }
    }

    fun progressTint(now: Long): LyricInk? {
        if (displaySettings?.borderProgressFollowTint != true) return null
        advanceColors(now)
        return blendLyricInks(progressInks.sample(now)).takeUnless { it == LyricInk.WHITE }
    }

    fun prepareNativeTakeover(ready: Boolean, nativeAnimating: Boolean) {
        val deadline = takeoverWaitUntil ?: return
        if (nativeAnimating) return
        if (ready) {
            if (takeoverProgress == 0f) nativePresentationWidth = capsule.width
            startNativeTakeover()
        } else if (SystemClock.elapsedRealtime() >= deadline) {
            finishNativeTakeover()
        } else {
            capsule.postInvalidateOnAnimation()
        }
    }

    private fun startNativeTakeover() {
        takeoverWaitUntil = null
        val startWidth = capsule.width
        val startingProgress = takeoverProgress
        val width = capsuleWidthPixels(displaySettings?.get(CapsuleTuning.ISLAND_WIDTH) ?: return, density)
        val animator = transitionAnimator(startingProgress, 1f, startWidth, width) {
            finishNativeTakeover()
        }
        nativeTakeover = animator
        animator.start()
    }

    private fun transitionAnimator(startProgress: Float, endProgress: Float, startWidth: Int,
                                   endWidth: Int, finish: () -> Unit): ValueAnimator {
        return ValueAnimator.ofFloat(startProgress, endProgress).apply {
            duration = (NATIVE_TAKEOVER_MS * abs(endProgress - startProgress)).toLong().coerceAtLeast(1L)
            interpolator = if (endProgress < startProgress) {
                PathInterpolator(0.8f, 0f, 0.8f, 1f)
            } else {
                PathInterpolator(0.2f, 0f, 0.2f, 1f)
            }
            addUpdateListener {
                if (displaySettings == null) return@addUpdateListener
                takeoverProgress = it.animatedValue as Float
                takeoverFillerFraction = takeoverProgress
                if (it.animatedFraction > 0f) {
                    takeoverWidth = (startWidth + (endWidth - startWidth) * it.animatedFraction).roundToInt()
                    maintainNativeSizing()
                }
                enforceNativeVisibility()
                capsule.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (nativeTakeover === animation || nativeReturn === animation) finish()
                }
            })
        }
    }

    fun finishNativeTakeover() {
        cancelNativeTakeover()
        takeoverFillerFraction = 1f
        maintainNativeSizing()
        enforceNativeVisibility()
        capsule.invalidate()
    }

    fun deferNativeTakeover() {
        if (nativeTakeover == null) return
        // Let the system own the width until its animation finishes, then use its new bounds.
        stopNativeTakeoverAnimator()
        takeoverWaitUntil = SystemClock.elapsedRealtime() + NATIVE_TAKEOVER_WAIT_MS
    }

    fun cancelNativeTakeover() {
        stopNativeTakeoverAnimator()
        takeoverWaitUntil = null
        takeoverProgress = 1f
    }

    private fun stopNativeTakeoverAnimator() {
        val animator = nativeTakeover
        nativeTakeover = null
        takeoverWidth = null
        animator?.removeAllUpdateListeners()
        animator?.removeAllListeners()
        animator?.cancel()
    }

    val hasPendingContentLayout: Boolean
        get() = isCos16 && !hasNativeReturn && !hasNativeTakeover && contentWidth.isLayoutPending

    // ColorOS 17 can animate the View bounds while leaving its drawable-width flag off.
    var keepNativeAppReturn: () -> Boolean = { false }
    val hasNativeBoundsAnimation: Boolean
        get() = !isCos16 && capsule.isLaidOut && capsule.width > 0 && capsule.width < capsule.measuredWidth

    fun maintainNativeSizing() {
        val settings = displaySettings ?: return
        if (keepNativeAppReturn() || hasNativeBoundsAnimation) return
        if ((hasNativeReturn || hasNativeTakeover) && takeoverWidth == null) return
        applyNativeSizing(settings)
    }

    fun sizeForAppReturn(): Int? {
        val settings = displaySettings ?: return null
        if (nativeWhilePaused || hasNativeReturn || !hasCustomContent) return null
        return applyNativeSizing(settings)
    }

    private fun applyNativeSizing(settings: CapsuleSettings): Int {
        // Keep the verified slot measured across gaps and card transitions. A single invisible
        // child lets the native container measure its own width, including reserved icon space.
        val normalWidth = capsuleWidthPixels(settings[CapsuleTuning.ISLAND_WIDTH], density)
        updateCapsuleWidth(takeoverWidth ?: normalWidth)
        if (isCos16) contentWidth.apply(takeoverWidth ?: normalWidth)
        setFillerWidth((capsuleWidthPixels(CapsuleTuning.ISLAND_WIDTH.range.last / 2, density) *
            takeoverFillerFraction).roundToInt())
        return capsule.minimumWidth
    }

    fun prepareViewport(now: Long, canCompact: Boolean, resumeInterlude: Boolean = false,
                        animatedWidth: Int? = null): Boolean {
        val settings = displaySettings ?: return false
        val line = displayLine ?: return false
        val countdown = line.countdown?.takeUnless { it.isIntro } ?: return false
        val width = capsule.width
        val height = capsule.height.toFloat()
        if (!canCompact || width <= 0 || height <= 0f ||
            (settings.showCover && target.artwork.width <= 0) || (settings.showWaveform && target.waveform.width <= 0)) {
            suspendViewport()
            return false
        }
        val position = clock?.position(now) ?: line.startMs
        val lens = if (settings.trueFullScreen) null else resolveCamera(includeWindowFallback = true)
        val leading = capsuleLyricsLeft(layoutLeft(target.artwork, 0f) + target.artwork.width, density, settings)
        val trailing = if (settings.showWaveform) {
            maxOf(target.waveform.width.toFloat(), width - layoutLeft(target.waveform, width.toFloat()))
        } else 3f * density
        val requested = interludeCapsuleWidth(countdown, position, width, height, density,
            leading, trailing, lens?.let { it.x - width / 2f } ?: 0f, lens?.radiusX ?: 0f,
            line.priorRows != null && settings.motion != LineMotion.NONE)
        val startedAt = viewportStartedAt ?: if (resumeInterlude) now - VIEWPORT_HANDOFF_MS else now
        viewportStartedAt = startedAt
        val (interludeInset, settling) = interludeViewportInset(width, requested, now - startedAt)
        val nativeInset = animatedWidth?.let { nativeCapsuleClipLeft(width, it) } ?: 0
        val inset = maxOf(interludeInset, nativeInset).coerceAtMost((width - 1) / 2)
        if (!viewport.apply(inset, settings.showCover, settings.showWaveform, followEdge = resumeInterlude)) {
            suspendViewport()
            return false
        }
        // The width envelope and the countdown paint use the same playback position.
        viewportPosition = position
        if (settling) capsule.postInvalidateOnAnimation()
        return true
    }

    fun suspendViewport() {
        viewport.restore()
        viewportStartedAt = null
        viewportPosition = null
    }

    fun paintDiagnostics() = strip.paintDiagnostics()

    fun progressHdrRatio(): Float = minOf(requestedProgressHdrRatio, hdrWindow.highlightRatio())

    fun windowHdrRatio(): Float = hdrWindow.windowHeadroom()

    /** Recreates the layer behind the native stroke without reading screen pixels. */
    fun drawBorderBackdrop(canvas: Canvas) {
        capsule.background?.draw(canvas)
        if (clip.isEmpty) return
        val layers = backgrounds.sample(SystemClock.elapsedRealtime())
        val save = canvas.save()
        try {
            canvas.clipPath(clip)
            if (layers.size == 1) {
                layers.keys.first()?.takeUnless { it.isRecycled }?.let {
                    artworkBackground.draw(canvas, it, artworkArea, area, dimAlpha)
                }
            } else {
                layerBlend.draw(canvas, area, layers) { image ->
                    image?.takeUnless { it.isRecycled }?.let {
                        artworkBackground.draw(canvas, it, artworkArea, area, dimAlpha)
                    }
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun lyricHdrRatio(): Float = minOf(requestedLyricHdrRatio, hdrWindow.highlightRatio())

    fun draw(canvas: Canvas, animatedWidth: Int?, appReturning: Boolean = false): String {
        if (!capsule.isShown) return "CAPSULE_HIDDEN"
        val contentAlpha = (((takeoverProgress - 0.12f) / 0.88f).coerceIn(0f, 1f) * 255).roundToInt()
        if (contentAlpha == 0) return "NATIVE_TAKEOVER"
        val activeSettings = displaySettings
        val activeRatio = hdrWindow.highlightRatio()
        val now = SystemClock.elapsedRealtime()
        advanceColors(now)
        val artworkLayers = backgrounds.sample(now)
        val inkLayers = inks.sample(now)
        if (displayLine == null && artworkLayers.keys.none { it != null } && realtimeWaveLevels == null) return "NO_LYRIC_OR_ARTWORK"
        val frameWidth = capsule.width
        val height = capsule.height.toFloat()
        if (frameWidth <= 0 || height <= 0) return "EMPTY_DRAWING_AREA"
        // App return animates the outer bounds while the media page keeps its final measured width.
        // Center the stable lyric layout behind those bounds so the reveal grows on both sides.
        val width = if (appReturning && capsule.measuredWidth > 0) capsule.measuredWidth else frameWidth
        val contentLeft = (frameWidth - width) / 2f
        // During a media card handoff the outline still supplies the interlude viewport.
        // The native animated clip can narrow it further without moving the lyric slots.
        val inset = if (appReturning) 0 else viewport.inset
        val drawingWidth = if (appReturning) frameWidth else animatedWidth ?: (width - 2 * inset)
        // Clip to the OEM drawable bounds without using the clip to resize the artwork or lyrics.
        val shapeLeft = if (animatedWidth != null && !appReturning) {
            nativeCapsuleClipLeft(capsule.measuredWidth, drawingWidth)
        } else inset
        area.set(shapeLeft.toFloat(), 0f, (shapeLeft + drawingWidth).toFloat(), height)
        artworkArea.set(contentLeft, 0f, contentLeft + width, height)
        clip.rewind()
        val smoothClip = nativeClip.add(clip, area, capsule.background as? GradientDrawable)
        if (!smoothClip) {
            clip.rewind()
            val radius = area.height() / 2f
            clip.addRoundRect(area, radius, radius, Path.Direction.CW)
        }
        val save = if (contentAlpha < 255) canvas.saveLayerAlpha(area, contentAlpha) else canvas.save()
        try {
            canvas.clipPath(clip)
            if (backgrounds.isMoving(now) || inks.isMoving(now) || progressInks.isMoving(now)) {
                capsule.postInvalidateOnAnimation()
            } else {
                val next = listOf(artworkHoldUntil, inkHoldUntil).filter { it > now }.minOrNull()
                if (next != null) capsule.postInvalidateDelayed(next - now)
            }
            if (artworkLayers.size == 1) {
                artworkLayers.keys.first()?.takeUnless { it.isRecycled }?.let {
                    artworkBackground.draw(canvas, it, artworkArea, area, dimAlpha, if (activeSettings?.hdrBackground == true) activeRatio else 1f)
                }
            } else {
                layerBlend.draw(canvas, area, artworkLayers) { image ->
                    image?.takeUnless { it.isRecycled }?.let {
                        artworkBackground.draw(canvas, it, artworkArea, area, dimAlpha, if (activeSettings?.hdrBackground == true) activeRatio else 1f)
                    }
                }
            }
            if (waveform == Waveform.BARS) drawRealtimeWave(canvas, realtimeWaveLevels)
            val line = displayLine ?: return "ARTWORK_ONLY"
            val settings = displaySettings ?: return "ARTWORK_ONLY"
            val lens = if (settings.trueFullScreen) null else {
                resolveCamera(line.countdown != null || line.priorCountdown != null || settings.cameraWordAvoidance)
            }
            val iconStart = layoutLeft(target.artwork, 0f)
            val layoutLens = lens?.copy(x = lens.x - contentLeft)
            val waveformLeft = waveformLeftForLyrics(width.toFloat(), layoutLens,
                useDrawnBounds = isCos16 && settings.showWaveform && inset == 0 && animatedWidth == null &&
                    !hasNativeTakeover && !hasNativeReturn)
            val left = contentLeft + capsuleLyricsLeft(iconStart + target.artwork.width, density, settings) + inset
            val right = contentLeft + capsuleLyricsRight(width.toFloat(), waveformLeft, density, settings) - inset
            val timing = clock
            val position = if (line.isTrackInfo) now else viewportPosition ?: timing?.position(now) ?: line.startMs
            val settled = !appReturning && !hasNativeTakeover && !hasNativeReturn &&
                animatedWidth == null && abs(width - capsule.measuredWidth) <= 1
            fun drawLyrics(color: LyricInk): Long? {
                if (ink != color) {
                    ink = color
                    strip.update(line, settings, color)
                }
                return strip.draw(canvas, left, area.top, right, area.bottom,
                    lens, position, artworkArea = artworkArea,
                    trackInfoMarquee = trackInfoMarquee, trackInfoSettled = settled,
                    hdrRatio = lyricHdrRatio(), countdownReentryMs = countdownReentryMs)
            }
            val contentDelay = if (inkLayers.size > 1 && inkLayers.keys.any { it.texture != null }) {
                var delay: Long? = null
                layerBlend.draw(canvas, area, inkLayers) { color ->
                    drawLyrics(color)?.let { delay = minOf(delay ?: it, it) }
                }
                delay
            } else drawLyrics(blendLyricInks(inkLayers))
            val widthDelay = viewportPosition?.let { sampledPosition ->
                line.countdown?.let { interludeWidthRedrawDelay(it, sampledPosition) }
            }
            val redrawDelay = if (contentDelay != null && widthDelay != null) minOf(contentDelay, widthDelay)
                else contentDelay ?: widthDelay
            capsule.removeCallbacks(redrawContent)
            if (line.isTrackInfo) {
                if (capsule.windowVisibility == View.VISIBLE && redrawDelay != null) {
                    if (redrawDelay == 0L) capsule.postInvalidateOnAnimation()
                    else capsule.postDelayed(redrawContent, redrawDelay)
                }
            } else if (redrawDelay != null && timing?.moving == true && timing.speed > 0f) {
                if (redrawDelay == 0L) capsule.postInvalidateOnAnimation()
                else timing.delayTo(position, position + redrawDelay)?.let { capsule.postDelayed(redrawContent, it) }
            }
            return "LYRICS_DRAWN"
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun resolveCamera(includeWindowFallback: Boolean): CapsuleCamera? {
        // Display cutout and getLocationOnScreen share display coordinates. Insets
        // delivered to the native capsule may already have consumed the cutout.
        val displayCamera = capsule.topDisplayCutout()
        val windowCamera = if (displayCamera == null && includeWindowFallback) {
            capsule.rootWindowInsets?.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }
        } else null
        val camera = displayCamera ?: windowCamera ?: return null
        if (windowCamera != null) capsule.getLocationInWindow(location) else capsule.getLocationOnScreen(location)
        val scaleX = capsule.scaleX.takeIf { it > 0f } ?: 1f
        val clearance = (displaySettings?.get(CapsuleTuning.CAMERA_CLEARANCE)
            ?: CapsuleTuning.CAMERA_CLEARANCE.default) * density
        return CapsuleCamera((camera.exactCenterX() - location[0]) / scaleX,
            (camera.width() / 2f + clearance) / scaleX)
    }

    private fun waveformLeftForLyrics(width: Float, lens: CapsuleCamera?, useDrawnBounds: Boolean): Float {
        val wave = target.waveform
        val layoutLeft = layoutLeft(wave, width).coerceIn(0f, width)
        val cameraRight = lens?.let { ceil(it.x + it.radiusX) } ?: return layoutLeft
        if (!useDrawnBounds || layoutLeft >= cameraRight || cameraRight >= width || !wave.isShown) return layoutLeft

        // Some ColorOS 16 containers place the waveform on the right using view transforms.
        waveformBounds.set(0f, 0f, wave.width.toFloat(), wave.height.toFloat())
        var child = wave
        while (child !== capsule) {
            val parent = child.parent as? View ?: return layoutLeft
            if (!child.matrix.isIdentity) child.matrix.mapRect(waveformBounds)
            waveformBounds.offset((child.left - parent.scrollX).toFloat(), (child.top - parent.scrollY).toFloat())
            child = parent
        }
        return waveformLeftPastCamera(layoutLeft, waveformBounds.left, cameraRight, width)
    }

    fun updateRealtimeWave(levels: FloatArray?) {
        val settings = displaySettings
        realtimeWaveLevels = levels?.takeIf { waveform == Waveform.BARS && settings?.realtimeMediaWave == true && it.size == BAR_COUNT }
        enforceNativeVisibility()
        updateWaveLoop()
        capsule.postInvalidateOnAnimation()
    }

    /** A null setting releases waveform ownership when the media session or module goes away. */
    fun setWaveformState(show: Boolean?, playing: Boolean, paused: Boolean, visible: Boolean): Boolean {
        val next = when {
            show == null -> Waveform.NATIVE
            !show -> Waveform.HIDDEN
            paused -> Waveform.FLAT
            else -> Waveform.BARS
        }
        val animate = next == Waveform.BARS && playing && visible
        val changed = waveform != next
        if (!changed && animateWaveform == animate) return false
        waveform = next
        animateWaveform = animate
        if (next != Waveform.BARS) {
            realtimeWaveLevels = null
            waveformPhaseStart = 0L
        } else if (animate && waveformPhaseStart == 0L) {
            waveformPhaseStart = SystemClock.elapsedRealtime()
        }
        enforceNativeVisibility()
        updateWaveLoop()
        capsule.postInvalidateOnAnimation()
        return changed
    }

    private fun updateWaveLoop() {
        val animate = animateWaveform && realtimeWaveLevels == null
        if (animate) {
            if (!waveformLoopPosted) {
                waveformLoopPosted = true
                Choreographer.getInstance().postFrameCallback(waveformLoop)
            }
        } else if (waveformLoopPosted) {
            Choreographer.getInstance().removeFrameCallback(waveformLoop)
            waveformLoopPosted = false
        }
    }

    fun drawPausedWaveform(canvas: Canvas) {
        if (waveform == Waveform.FLAT) drawRealtimeWave(canvas, null)
    }

    fun enforceHiddenWaveform() {
        if (waveform == Waveform.HIDDEN) waveformVisibility.hideThroughoutAnimation()
    }

    private fun idleWaveHeight(index: Int): Float {
        val start = waveformPhaseStart
        if (start == 0L) return WAVE_MIN_UNITS
        val elapsed = SystemClock.elapsedRealtime() - start
        val framePosition = (elapsed / 1000f * WAVE_FPS) % WAVE_FRAME_COUNT
        val frame = floor(framePosition).toInt()
        val next = (frame + 1) % WAVE_FRAME_COUNT
        val fraction = framePosition - frame
        val a = WAVE_IDLE_HEIGHTS[frame * BAR_COUNT + index] / 10f
        val b = WAVE_IDLE_HEIGHTS[next * BAR_COUNT + index] / 10f
        return a + (b - a) * fraction
    }

    private fun drawRealtimeWave(canvas: Canvas, levels: FloatArray?) {
        if (!capsule.isShown) return
        val wave = target.waveform
        if (wave.width <= 0 || wave.height <= 0) return
        waveformBounds.set(0f, 0f, wave.width.toFloat(), wave.height.toFloat())
        var child = wave
        while (child !== capsule) {
            val parent = child.parent as? View ?: return
            if (!child.matrix.isIdentity) child.matrix.mapRect(waveformBounds)
            waveformBounds.offset((child.left - parent.scrollX).toFloat(), (child.top - parent.scrollY).toFloat())
            child = parent
        }
        if (waveformBounds.isEmpty || waveformBounds.right <= waveformBounds.left) return
        val size = minOf(waveformBounds.width(), waveformBounds.height())
        if (size <= 0f) return
        val scale = size / WAVE_UNITS
        val barWidth = WAVE_BAR_WIDTH * scale
        val image = wave as? android.widget.ImageView
        waveformPaint.color = image?.imageTintList?.getColorForState(image.drawableState, Color.WHITE) ?: Color.WHITE
        val drawableAlpha = (image?.drawable?.alpha ?: 255).coerceIn(0, 255)
        waveformPaint.alpha = (drawableAlpha * WAVE_FILL_ALPHA / 255f).roundToInt().coerceIn(0, 255)
        val centerY = waveformBounds.centerY() + (WAVE_CENTER_Y - WAVE_HALF_UNITS) * scale
        for (index in 0 until BAR_COUNT) {
            val centerX = waveformBounds.centerX() + (WAVE_BAR_X[index] - WAVE_HALF_UNITS) * scale
            val units = when {
                levels != null -> WAVE_MIN_UNITS + (WAVE_MAX_UNITS - WAVE_MIN_UNITS) * levels[index].coerceIn(0f, 1f)
                animateWaveform -> idleWaveHeight(index)
                else -> WAVE_MIN_UNITS
            }
            val height = maxOf(barWidth, units * scale)
            val left = centerX - barWidth / 2f
            val top = centerY - height / 2f
            val radius = minOf(barWidth, height) / 2f
            canvas.drawRoundRect(left, top, left + barWidth, top + height, radius, radius, waveformPaint)
        }
    }

    private fun layoutLeft(view: View, fallback: Float): Float {
        if (view.width <= 0) return fallback
        // The OEM translates the controls independently while opening or replacing the content.
        // Those translations must not move the lyric viewport or change its scroll distance.
        var left = 0
        var child = view
        while (child !== capsule) {
            val parent = child.parent as? View ?: return fallback
            left += child.left - parent.scrollX
            child = parent
        }
        return left.toFloat()
    }

    private fun updateCapsuleWidth(requestedWidth: Int?) {
        val params = capsule.layoutParams ?: return
        if (isCos16) {
            if (params !== sizedParams) {
                sizedParams = params
                if (requestedWidth != null && appliedWidth == null && params.width <= 0) {
                    nativeWidth = params.width
                }
                appliedWidth = null
            }
            val width = requestedWidth ?: nativeWidth
            val minimum = if (requestedWidth == null) nativeMinimumWidth else width
            var changed = false
            if (capsule.minimumWidth != minimum) {
                capsule.minimumWidth = minimum
                changed = true
            }
            if (params.width != width) {
                params.width = width
                capsule.layoutParams = params
                changed = true
            }
            val parent = capsule.parent as? ViewGroup
            if (requestedWidth != null) {
                if (capsule.clipChildren) capsule.clipChildren = false
                if (capsule.clipToPadding) capsule.clipToPadding = false
                if (parent != null) {
                    if (parent.clipChildren) parent.clipChildren = false
                    if (parent.clipToPadding) parent.clipToPadding = false
                }
                // ColorOS 16 unlock/card-exit animations can leave measuredWidth stuck without changing LayoutParams.width.
                if (!changed && capsule.isLaidOut && capsule.measuredWidth != width && !capsule.isLayoutRequested) {
                    changed = true
                }
            }
            if (changed) {
                capsule.requestLayout()
                if (requestedWidth != null && parent != null && parent.width < width && !parent.isLayoutRequested) {
                    parent.requestLayout()
                }
            }
            appliedWidth = if (requestedWidth == null) null else width.takeUnless { it == nativeWidth }
            return
        }
        if (params !== sizedParams || params.width != appliedWidth) {
            sizedParams = params
            nativeWidth = params.width
            appliedWidth = null
        }
        if (requestedWidth == null && appliedWidth == null) {
            if (capsule.minimumWidth != nativeMinimumWidth) capsule.minimumWidth = nativeMinimumWidth
            return
        }
        val width = if (requestedWidth == null) nativeWidth
        else if (nativeWidth >= 0) minOf(nativeWidth, requestedWidth)
        else requestedWidth
        val minimum = if (requestedWidth == null) nativeMinimumWidth else width
        if (capsule.minimumWidth != minimum) capsule.minimumWidth = minimum
        if (params.width != width) {
            params.width = width
            capsule.layoutParams = params
        }
        appliedWidth = width.takeUnless { it == nativeWidth }
    }

    private fun setFillerWidth(width: Int) {
        val frame = target.title.frame
        val lp = if (frame is FrameLayout) FrameLayout.LayoutParams(width, 1, Gravity.START)
        else ViewGroup.LayoutParams(width, 1)
        if (filler.parent == null) frame.addView(filler, lp)
        else if (filler.layoutParams.width != width) {
            filler.layoutParams = lp
        }
    }

    private fun clearFiller() {
        val frame = target.title.frame
        if (filler.parent === frame) frame.removeView(filler)
    }

    fun enforceNativeVisibility() {
        enforceHiddenWaveform()
        val settings = displaySettings
        if (settings == null) {
            if (waveform != Waveform.HIDDEN) waveformVisibility.apply(waveform == Waveform.FLAT)
            return
        }
        fun updateSlot(slot: NativeSlotVisibility?, hide: Boolean) {
            val hiddenFraction = (takeoverProgress / 0.75f).coerceAtMost(1f)
            when {
                hide && hasNativeReturn -> slot?.reveal(hiddenFraction)
                hide && hasNativeTakeover -> slot?.fadeOut(hiddenFraction)
                else -> slot?.apply(hide)
            }
        }
        updateSlot(coverVisibility, !settings.showCover)
        when (waveform) {
            Waveform.HIDDEN -> Unit // Kept transparent even during OEM transitions.
            Waveform.FLAT -> waveformVisibility.apply(true)
            else -> updateSlot(waveformVisibility, true)
        }
        val hideStock = replaceNativeText && displayLine != null
        updateSlot(titleStockVisibility, hideStock)
        updateSlot(translationStockVisibility, hideStock)
        if (isCos16) {
            leftSectionVisibility?.apply(!settings.showCover)
            rightSectionVisibility?.apply(!settings.showWaveform)
        }
    }

    fun restoreForPause(animate: Boolean = false) {
        nativeWhilePaused = true
        if (hasNativeReturn && animate) return
        if (!animate || displaySettings == null || takeoverProgress <= 0f ||
            !ValueAnimator.areAnimatorsEnabled()) {
            close(preservePausedWave = true)
            return
        }
        val startProgress = takeoverProgress
        val startWidth = capsule.width
        val endWidth = nativePresentationWidth ?: nativeWidth.takeIf { it > 0 } ?: startWidth
        cancelNativeTakeover()
        takeoverProgress = startProgress
        capsule.removeCallbacks(redrawContent)
        val now = SystemClock.elapsedRealtime()
        clock = clock?.let { it.copy(basePositionMs = it.position(now) + it.lyricDelayMs, moving = false) }
        trackInfoMarquee.setPaused(now, true)
        if (viewport.inset > 0) suspendViewport()
        val animator = transitionAnimator(startProgress, 0f, startWidth, endWidth) { close(preservePausedWave = true) }
        nativeReturn = animator
        animator.start()
    }

    fun stopNativeReturnAnimator() {
        val animator = nativeReturn
        nativeReturn = null
        animator?.removeAllUpdateListeners()
        animator?.removeAllListeners()
        animator?.cancel()
    }

    fun close(preservePausedWave: Boolean = false) {
        stopNativeReturnAnimator()
        cancelNativeTakeover()
        replaceNativeText = isCos16
        hdrWindow.setRequestedRatio(1f)
        suspendViewport()
        if (!preservePausedWave || waveform == Waveform.BARS) waveform = Waveform.NATIVE
        animateWaveform = false
        waveformPhaseStart = 0L
        updateWaveLoop()
        if (waveform == Waveform.HIDDEN) enforceHiddenWaveform()
        else waveformVisibility.apply(waveform == Waveform.FLAT)
        realtimeWaveLevels = null
        val previousSettings = displaySettings ?: return
        displaySettings = null
        nativePresentationWidth = null
        takeoverFillerFraction = 1f
        capsule.removeCallbacks(redrawContent)
        coverVisibility.restore()
        leftSectionVisibility?.restore()
        rightSectionVisibility?.restore()
        titleStockVisibility?.restore()
        translationStockVisibility?.restore()
        contentWidth.restore()
        updateCapsuleWidth(null)
        clearFiller()
        displayLine = null
        displayTrackIdentity = null
        requestedArtwork = null
        requestedInk = LyricInk.WHITE
        requestedProgressInk = LyricInk.WHITE
        artworkHoldUntil = 0L
        inkHoldUntil = 0L
        backgrounds.snap(null)
        inks.snap(LyricInk.WHITE)
        progressInks.snap(LyricInk.WHITE)
        ink = LyricInk.WHITE
        strip.update(null, previousSettings, ink)
        clock = null
        countdownReentryMs = null
        trackInfoShown = false
        trackInfoMarquee.reset()
        capsule.invalidate()
    }

    private fun alpha(percent: Int): Int = (percent * 255 + 50) / 100

    private companion object {
        const val NATIVE_TAKEOVER_MS = 280L
        const val NATIVE_TAKEOVER_WAIT_MS = 450L
        const val BAR_COUNT = 6
        // Geometry of the OEM 72x72 audio-animation drawable.
        const val WAVE_UNITS = 72f
        const val WAVE_HALF_UNITS = 36f
        const val WAVE_CENTER_Y = 35.806f
        const val WAVE_BAR_WIDTH = 6f
        const val WAVE_MIN_UNITS = 6f
        const val WAVE_MAX_UNITS = 43f
        const val WAVE_FILL_ALPHA = 204
        const val WAVE_FPS = 30f
        const val WAVE_FRAME_COUNT = 61
        val WAVE_BAR_X = floatArrayOf(9.831f, 20.008f, 30.435f, 40.737f, 51.633f, 62.018f)
        val WAVE_IDLE_HEIGHTS = intArrayOf(
            240, 406, 140, 180, 220, 130, 232, 401, 151, 175, 218, 135, 211, 386, 181, 162, 214, 150,
            184, 363, 223, 146, 208, 169, 158, 335, 272, 131, 199, 191, 138, 302, 323, 121, 190, 212,
            130, 268, 369, 125, 180, 229, 137, 233, 406, 155, 169, 239, 154, 200, 427, 204, 159, 239,
            179, 170, 428, 264, 150, 235, 207, 145, 410, 325, 142, 227, 237, 126, 379, 379, 135, 216,
            266, 117, 338, 417, 131, 204, 289, 119, 293, 430, 130, 190, 305, 134, 247, 424, 154, 177,
            310, 159, 205, 408, 205, 163, 305, 190, 170, 386, 272, 151, 295, 224, 147, 358, 340, 141,
            279, 256, 140, 327, 396, 134, 260, 283, 149, 293, 427, 130, 239, 301, 169, 260, 428, 134,
            216, 306, 197, 228, 416, 156, 194, 302, 229, 199, 395, 191, 173, 293, 263, 175, 369, 234,
            155, 280, 294, 159, 338, 280, 141, 264, 319, 150, 304, 325, 132, 246, 336, 154, 269, 363,
            130, 226, 339, 172, 235, 390, 139, 206, 324, 199, 204, 400, 155, 187, 292, 231, 177, 393,
            175, 169, 251, 265, 156, 374, 195, 152, 208, 295, 143, 346, 211, 139, 171, 318, 141, 312,
            220, 130, 146, 330, 154, 274, 216, 126, 140, 328, 180, 236, 203, 128, 147, 320, 213, 201,
            184, 138, 160, 307, 249, 171, 164, 151, 175, 289, 283, 150, 145, 166, 188, 269, 308, 140,
            133, 180, 198, 246, 320, 145, 130, 191, 200, 223, 318, 164, 138, 196, 195, 200, 312, 192,
            152, 190, 187, 178, 301, 225, 172, 172, 177, 158, 287, 258, 197, 148, 166, 141, 270, 288,
            225, 125, 157, 129, 252, 310, 256, 109, 151, 121, 232, 320, 287, 107, 151, 121, 212, 318,
            318, 113, 164, 131, 193, 312, 346, 126, 186, 148, 174, 304, 372, 143, 213, 168, 157, 292,
            394, 163, 240, 188, 142, 279, 410, 186, 263, 203, 131, 265, 419, 211, 278, 210, 123, 249,
            418, 237, 279, 209, 120, 233, 404, 265, 268, 206, 125, 216, 381, 293, 250, 202, 136, 199,
            353, 321, 228, 198, 152, 181, 321, 348, 203, 193, 171, 165, 289, 374, 178, 187, 190, 149,
            258, 395, 154, 183, 209, 136,
        )
    }
}

