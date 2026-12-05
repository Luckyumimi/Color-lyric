package shop.terramoor.github.io.systemui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.text.BreakIterator
import android.os.LocaleList
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import shop.terramoor.github.io.lyrics.LyricCountdown
import shop.terramoor.github.io.lyrics.LyricFrame
import shop.terramoor.github.io.lyrics.LyricRows
import shop.terramoor.github.io.lyrics.LyricWord
import shop.terramoor.github.io.lyrics.TranslationRow
import shop.terramoor.github.io.settings.CapsuleSettings
import shop.terramoor.github.io.settings.CapsuleTuning
import shop.terramoor.github.io.settings.LineMotion
import shop.terramoor.github.io.settings.LyricAlignment
import kotlin.math.ceil
import kotlin.math.floor
import java.util.Locale

private const val CAMERA_FADE_RADIUS_DP = 2f
private const val WORD_SWEEP_FEATHER_DP = 3f
private const val LEGACY_UNPLAYED_ALPHA = 0.55f
private const val AMLL_UNPLAYED_ALPHA = 0.4f
internal const val LYRIC_MOTION_DURATION_MS = 260L

/** Draws each lyric lane once, with an optional mask over the camera. */
internal class CapsuleLyricStrip(
    private val density: Float,
    private val japaneseTypeface: (Boolean) -> Typeface? = { null },
) {
    var customTypeface: (Boolean, Boolean) -> Typeface? = { _, _ -> null }
    private val lyricTypeface = Typeface.create(Typeface.DEFAULT, 600, false)
    private val boldTypeface = Typeface.create(Typeface.DEFAULT, 700, false)
    private val firstRow = Lane(density)
    private val secondRow = Lane(density)
    private val priorFirstRow = Lane(density)
    private val priorSecondRow = Lane(density)
    private var frame: LyricFrame? = null
    private var motion = LineMotion.UP
    private var lyricAlignment = LyricAlignment.CENTER
    private var fadePx = 0f
    private var trueFullScreen = false
    private var hdrSecondRow = false
    private var hdrFirstRow = true
    private var hdrTrackInfo = false
    private var hdrCountdown = false
    private val cameraMask = CameraLyricMask()
    private val introDots = CapsuleIntroDots()
    private var introColor = 0
    private var introOpacity = 1f
    private var avoidCameraWords = false
    private val lanes = listOf(firstRow, secondRow, priorFirstRow, priorSecondRow)

    fun paintDiagnostics() = "first=${firstRow.paintDiagnostics()}, second=${secondRow.paintDiagnostics()}, cameraFadePx=$fadePx"

    fun update(frame: LyricFrame?, settings: CapsuleSettings, ink: LyricInk = LyricInk.WHITE) {
        this.frame = frame
        firstRow.wordLiftEnabled = settings.wordLift
        secondRow.wordLiftEnabled = settings.wordLift
        priorFirstRow.wordLiftEnabled = settings.wordLift
        priorSecondRow.wordLiftEnabled = settings.wordLift
        motion = settings.motion
        lyricAlignment = settings.lyricAlignment
        trueFullScreen = settings.trueFullScreen
        hdrSecondRow = settings.hdrSecondRow
        hdrFirstRow = settings.hdrFirstRow
        hdrTrackInfo = settings.hdrTrackInfo
        hdrCountdown = settings.hdrCountdown
        avoidCameraWords = settings.cameraWordAvoidance && !trueFullScreen
        introColor = ink.first
        introOpacity = settings[CapsuleTuning.FIRST_ROW_OPACITY] / 100f
        fun faceFor(text: String?, fallback: Typeface, translation: Boolean): Typeface {
            return when (lyricFontSource(settings.japaneseLyricFont, settings.customLyricFontId, text, translation)) {
                LyricFontSource.CUSTOM -> customTypeface(settings.lyricBold, translation) ?: fallback
                LyricFontSource.JAPANESE -> japaneseTypeface(settings.lyricBold) ?: fallback
                LyricFontSource.SYSTEM -> fallback
            }
        }
        fun setup(main: Lane, second: Lane, rows: LyricRows?, avoidWords: Boolean) {
            val size = settings.effectiveFirstRowSize(rows?.missingTranslationSingleLine == true)
            val mainTranslation = rows?.translationRow == TranslationRow.FIRST
            val secondTranslation = rows?.translationRow == TranslationRow.SECOND
            val originalFace = if (settings.lyricBold) boldTypeface else lyricTypeface
            val mainFace = if (mainTranslation) Typeface.DEFAULT else originalFace
            main.update(rows?.first, size * density, settings[CapsuleTuning.FIRST_ROW_OPACITY],
                faceFor(rows?.first, mainFace, mainTranslation), mainFace,
                mainTranslation && settings.japaneseLyricFont && containsJapaneseKana(rows?.first),
                ink.first, ink.texture, rows?.firstWords.orEmpty(), avoidWords, ink.gradient)
            // An upcoming lyric uses the same glyphs before and after promotion.
            val secondFace = if (mainTranslation || rows?.nextLyricStartMs != null) originalFace else Typeface.DEFAULT
            second.update(rows?.second, settings.effectiveSecondRowSize * density,
                settings[CapsuleTuning.SECOND_ROW_OPACITY], faceFor(rows?.second, secondFace, secondTranslation), secondFace,
                secondTranslation && settings.japaneseLyricFont && containsJapaneseKana(rows?.second), ink.second, ink.texture,
                rows?.secondWords.orEmpty(), avoidWords, ink.gradient)
        }
        setup(firstRow, secondRow, frame?.rows, avoidCameraWords && frame?.countdown == null)
        setup(priorFirstRow, priorSecondRow, frame?.priorRows,
            avoidCameraWords && frame?.priorCountdown == null)
        fadePx = if (settings.cameraFade && !trueFullScreen) CAMERA_FADE_RADIUS_DP * density else 0f
    }

    /** Returns null for static content, 0 for the next frame, or a delay for the next change. */
    fun draw(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
        camera: CapsuleCamera?, position: Long,
        opacity: Float = 1f,
        artworkArea: RectF? = null,
        trackInfoMarquee: TrackInfoDisplayMarquee? = null,
        trackInfoSettled: Boolean = true,
        hdrRatio: Float = 1f,
        countdownReentryMs: Long? = null,
    ): Long? {
        val current = frame ?: return null
        if (right <= left || bottom <= top || opacity <= 0f) return null
        // The same logical strip feeds both sides. Snap the physical seam to pixel boundaries
        // so complementary slices cannot lose a column to fractional clip rounding.
        val seam = camera?.takeUnless { trueFullScreen }?.let {
            val start = floor(it.x - it.radiusX)
            val end = ceil(it.x + it.radiusX)
            it.copy(x = (start + end) / 2f, radiusX = (end - start) / 2f)
        }
        val lensLeft = seam?.let { (it.x - it.radiusX).coerceIn(left, right) } ?: left
        val lensRight = seam?.let { (it.x + it.radiusX).coerceIn(left, right) } ?: left
        val textureArea = artworkArea ?: RectF(left, top, right, bottom)
        fun drawCountdown(countdown: LyricCountdown, main: Lane, second: Lane, time: Long, offsetY: Float, alpha: Float): Long? {
            val fallbackSplit = (left + right) / 2f
            val infoRight = if (seam == null) fallbackSplit else lensLeft
            val dotsLeft = if (seam == null) (if (main.width > 0f) fallbackSplit else left) else lensRight
            val elapsed = (time - countdown.startMs).coerceAtLeast(0L)
            val duration = countdown.endMs - countdown.startMs
            val save = canvas.save()
            try {
                if (!canvas.clipRect(left, top, right, bottom)) return null
                val infoDelay = if (countdown.isIntro) {
                    val mainRatio = main.hdrRatio
                    val secondRatio = second.hdrRatio
                    val mainAllInk = main.hdrAllInk
                    val secondAllInk = second.hdrAllInk
                    try {
                        val infoRatio = if (hdrTrackInfo && canvas.isHardwareAccelerated) hdrRatio else 1f
                        main.hdrRatio = infoRatio
                        second.hdrRatio = infoRatio
                        main.hdrAllInk = hdrTrackInfo
                        second.hdrAllInk = hdrTrackInfo
                        drawIntroTrack(canvas, left, top, infoRight, bottom,
                            main, second, elapsed, duration, alpha, textureArea, offsetY)
                    } finally {
                        main.hdrRatio = mainRatio
                        second.hdrRatio = secondRatio
                        main.hdrAllInk = mainAllInk
                        second.hdrAllInk = secondAllInk
                    }
                } else null
                val reentry = countdownReentryMs?.takeIf { countdown == current.countdown }
                val anchor = reentry ?: countdown.startMs
                val dotsDelay = introDots.draw(canvas, dotsLeft, top, right, bottom, density,
                    time - anchor, countdown.endMs - anchor, countdown.isIntro, introColor, alpha * introOpacity, offsetY,
                    if (hdrCountdown) hdrRatio else 1f, reentered = reentry != null)
                return if (dotsDelay != null && infoDelay != null) minOf(dotsDelay, infoDelay) else dotsDelay ?: infoDelay
            } finally {
                canvas.restoreToCount(save)
            }
        }
        val phase = if ((current.priorRows != null || current.priorCountdown != null) && motion != LineMotion.NONE) {
            ((position - current.motionStartMs).toFloat() / LYRIC_MOTION_DURATION_MS).coerceIn(0f, 1f)
        } else 1f
        val easing = 1f - (1f - phase) * (1f - phase)
        val travel = if (motion == LineMotion.UP) bottom - top else 0f
        val crossfade = motion == LineMotion.FADE
        val incomingY = travel * (1f - easing)
        val incomingOpacity = opacity * if (crossfade) easing else 1f
        val countdown = current.countdown
        val useHdr = hdrRatio > 1f && canvas.isHardwareAccelerated
        val lyricHdr = useHdr && current.supportsHdrHighlight()
        val trackHdr = useHdr && current.isTrackInfo && hdrTrackInfo
        val priorTrackHdr = useHdr && current.priorTrackProgress != null && hdrTrackInfo
        firstRow.hdrRatio = if (trackHdr || lyricHdr && hdrFirstRow) hdrRatio else 1f
        secondRow.hdrRatio = if (trackHdr || lyricHdr && hdrSecondRow) hdrRatio else 1f
        priorFirstRow.hdrRatio = if (current.priorTrackProgress != null) {
            if (priorTrackHdr) hdrRatio else 1f
        } else if (useHdr && hdrFirstRow) hdrRatio else 1f
        priorSecondRow.hdrRatio = if (current.priorTrackProgress != null) {
            if (priorTrackHdr) hdrRatio else 1f
        } else if (useHdr && hdrSecondRow) hdrRatio else 1f
        firstRow.hdrAllInk = trackHdr || hdrFirstRow && current.rows.translationRow == TranslationRow.FIRST
        if (countdown != null) {
            if (position >= countdown.endMs) return null
            if (phase >= 1f) return drawCountdown(countdown, firstRow, secondRow, position, 0f, opacity)
        }
        val skippedWidth = lensRight - lensLeft
        val compactRight = right - skippedWidth
        if (compactRight <= left) return null
        val capsuleCenter = compactCapsuleCenter(textureArea.centerX(), lensLeft, skippedWidth)
        val viewport = CapsuleTextViewport(left, compactRight, lyricAlignment, capsuleCenter)
        for (lane in lanes) {
            lane.textureArea.set(textureArea)
            lane.cameraSeam = if (avoidCameraWords && skippedWidth > 0f && lensLeft > left && lensRight < right) lensLeft - left else 0f
        }
        val feather = viewport.outerFeather(density)
        val anchor = wordFollowAnchor(compactRight - left, lensLeft - left, feather.trailingInset)
        val center = (top + bottom) / 2
        val marquee = if (current.isTrackInfo) {
            val normalTravel = viewport.travel(firstRow.width)
            val cameraTravel = firstRow.extraCameraTravel(viewport)
            val overflow = (if (normalTravel > 0f) normalTravel else
                cameraTravel?.let { it.head - it.tail } ?: 0f) / density
            val inset = if (normalTravel > 0f) feather.trailingInset / density else 0f
            trackInfoMarquee?.sample(position, trackInfoSettled, overflow, inset)
                ?: TrackTitleMarquee.sample(position, overflow, inset)
        } else null
        val secondIsStatic = current.isTrackInfo || current.rows.nextLyricStartMs != null
        secondRow.hdrAllInk = trackHdr || hdrSecondRow && secondIsStatic
        priorFirstRow.hdrAllInk = priorTrackHdr || hdrFirstRow && current.priorRows?.translationRow == TranslationRow.FIRST
        priorSecondRow.hdrAllInk = priorTrackHdr || hdrSecondRow && current.priorRows?.nextLyricStartMs != null
        val priorPreviewIsStatic = current.priorRows?.nextLyricStartMs != null || current.priorTrackProgress != null
        firstRow.sampleWords(position)
        secondRow.sampleWords(if (secondIsStatic) Long.MIN_VALUE else position)
        priorFirstRow.sampleOutgoingWords(position, current.displayStartMs)
        if (priorPreviewIsStatic) priorSecondRow.sampleWords(Long.MIN_VALUE)
        else priorSecondRow.sampleOutgoingWords(position, current.displayStartMs)
        // The timed original supplies the progress even when the translation is above it.
        val wordProgress = firstRow.wordProgress(viewport, feather, anchor, secondRow.takeUnless { secondIsStatic })
            ?: if (secondIsStatic) null else secondRow.wordProgress(viewport, feather, anchor, firstRow)
        val progress = marquee?.progress ?: wordProgress ?: current.scrollFraction(position)
        val priorProgress = current.priorTrackProgress ?: priorFirstRow.wordProgress(viewport, feather, anchor, priorSecondRow.takeUnless { priorPreviewIsStatic })
            ?: (if (priorPreviewIsStatic) null else priorSecondRow.wordProgress(viewport, feather, anchor, priorFirstRow)) ?: 1f
        val promote = countdown == null && phase < 1f && motion == LineMotion.UP && current.promotesPreviousLyric
        fun drawTrack(destination: Canvas, physicalOffset: Float = 0f) {
            for (lane in lanes) lane.textureOffsetX = physicalOffset
            if (promote) {
                val oldFirstTop = pairTop(center, priorFirstRow, priorSecondRow)
                val newFirstTop = pairTop(center, firstRow, secondRow)
                val newSecondTop = newFirstTop + firstRow.height
                priorFirstRow.draw(destination, viewport, feather, oldFirstTop - priorFirstRow.height * easing,
                    priorProgress, opacity * (1f - easing))
                secondRow.draw(destination, viewport, feather, newSecondTop + secondRow.height * (1f - easing),
                    if (secondIsStatic) 0f else progress, opacity * easing)
                // Draw the promoted lyric once; position, size and opacity meet both row endpoints.
                firstRow.drawPromoted(destination, viewport, feather, priorSecondRow,
                    oldFirstTop + priorFirstRow.height, newFirstTop, progress, easing, opacity)
                return
            }
            if (phase < 1f && current.priorCountdown == null) {
                drawPair(destination, priorFirstRow, priorSecondRow, viewport, feather,
                    center - travel * easing, priorProgress, priorPreviewIsStatic, opacity * if (crossfade) 1f - easing else 1f)
            }
            if (countdown == null) {
                drawPair(destination, firstRow, secondRow, viewport, feather,
                    center + incomingY, progress, secondIsStatic, incomingOpacity)
            }
        }
        fun drawLyrics(destination: Canvas) {
            if (skippedWidth == 0f) {
                drawTrack(destination)
            } else {
                // Both clips show adjacent slices of the same layout, even when the seam crosses a glyph.
                val leftSave = destination.save()
                try {
                    if (destination.clipRect(left, top, lensLeft, bottom)) drawTrack(destination)
                } finally {
                    destination.restoreToCount(leftSave)
                }
                val rightSave = destination.save()
                try {
                    if (destination.clipRect(lensRight, top, right, bottom)) {
                        destination.translate(skippedWidth, 0f)
                        drawTrack(destination, skippedWidth)
                    }
                } finally {
                    destination.restoreToCount(rightSave)
                }
            }
        }
        val save = canvas.save()
        try {
            if (!canvas.clipRect(left, top, right, bottom)) return null
            if (phase < 1f) current.priorCountdown?.let {
                drawCountdown(it, priorFirstRow, priorSecondRow, it.endMs, -travel * easing,
                    opacity * if (crossfade) 1f - easing else 1f)
            }
            if (seam != null && seam.x + seam.radiusX + fadePx > left &&
                seam.x - seam.radiusX - fadePx < right
            ) {
                val blur = minOf(fadePx * 0.3f, 1.8f * density)
                cameraMask.draw(canvas, left, top, right, bottom, seam, fadePx, blur, ::drawLyrics)
            } else {
                drawLyrics(canvas)
            }
            if (countdown != null) {
                drawCountdown(countdown, firstRow, secondRow, position, incomingY, incomingOpacity)
            }
        } finally {
            canvas.restoreToCount(save)
        }
        if (marquee != null) return marquee.redrawDelayMs
        if (phase < 1f) return 0L
        val firstDelay = firstRow.wordRedrawDelay(position)
        val secondDelay = if (secondIsStatic) null else secondRow.wordRedrawDelay(position)
        val highlightDelay = minOf(firstDelay ?: Long.MAX_VALUE, secondDelay ?: Long.MAX_VALUE)
        if (highlightDelay == 0L) return 0L
        val scrollDelay = 0L.takeIf { wordProgress == null && progress < 1f && current.endMs > current.startMs }
        if (scrollDelay != null && scrollDelay < highlightDelay) {
            val scrollingWidth = if (secondIsStatic) firstRow.width else maxOf(firstRow.width, secondRow.width)
            val scrolling = viewport.travel(scrollingWidth) > 0f || firstRow.extraCameraTravel(viewport) != null ||
                !secondIsStatic && secondRow.extraCameraTravel(viewport) != null
            if (scrolling) return scrollDelay
        }
        return highlightDelay.takeUnless { it == Long.MAX_VALUE }
    }

    private fun drawIntroTrack(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
        main: Lane, second: Lane, position: Long, end: Long, opacity: Float, artworkArea: RectF, offsetY: Float,
    ): Long? {
        if (right <= left) return null
        val save = canvas.save()
        try {
            if (!canvas.clipRect(left, top, right, bottom)) return null
            val viewport = CapsuleTextViewport(left, right, lyricAlignment)
            val feather = viewport.outerFeather(density)
            val firstTop = pairTop((top + bottom) / 2f + offsetY, main, second)
            fun drawInfoRow(lane: Lane, y: Float): Long? {
                lane.textureArea.set(artworkArea)
                lane.textureOffsetX = 0f
                lane.cameraSeam = 0f
                val marquee = TrackTitleMarquee.sampleIntro(position, end, viewport.travel(lane.width) / density,
                    feather.trailingInset / density)
                lane.draw(canvas, viewport, feather, y, marquee.progress, opacity)
                return marquee.redrawDelayMs
            }
            val titleDelay = drawInfoRow(main, firstTop)
            val artistDelay = drawInfoRow(second, firstTop + main.height)
            return if (titleDelay != null && artistDelay != null) minOf(titleDelay, artistDelay)
            else titleDelay ?: artistDelay
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun drawPair(
        canvas: Canvas, main: Lane, second: Lane, viewport: CapsuleTextViewport,
        feather: OuterLyricFeather, center: Float, progress: Float, staticSecond: Boolean, alpha: Float,
    ) {
        val y = pairTop(center, main, second)
        main.draw(canvas, viewport, feather, y, progress, alpha)
        second.draw(canvas, viewport, feather, y + main.height, if (staticSecond) 0f else progress, alpha)
    }

    private fun pairTop(center: Float, first: Lane, second: Lane) = center - (first.height + second.height) / 2f

    private class Lane(density: Float) {
        var wordLiftEnabled = true
        private val outerMask = OuterLyricMask()
        private val cameraBufferPx = CAMERA_FADE_RADIUS_DP * density
        private val legacySweep by lazy { WordHighlightSweep(LEGACY_UNPLAYED_ALPHA) }
        private val lineSweep by lazy { WordHighlightSweep(AMLL_UNPLAYED_ALPHA) }
        private val legacyFeatherPx = WORD_SWEEP_FEATHER_DP * density
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        private val defaultLocales = paint.textLocales
        private val japaneseLocales = LocaleList(Locale.JAPAN)
        private var layout: StaticLayout? = null
        private var spacingLayout: StaticLayout? = null
        private var spacingFace: Typeface? = null
        private var inkTopExtra = 0f
        private var inkBottomExtra = 0f
        private var text: String? = null
        private var texture: Bitmap? = null
        private var textureShader: BitmapShader? = null
        private var gradient: LyricGradient? = null
        private var gradientShader: LinearGradient? = null
        private val textureMatrix = Matrix()
        val textureArea = RectF()
        var textureOffsetX = 0f
        var hdrRatio = 1f
        var hdrAllInk = false
        private val hdrInk by lazy(LazyThreadSafetyMode.NONE) { LyricHdrInk() }
        private val textureCrop = Rect()
        private var words = emptyList<LyricWord>()
        private var wordSource = emptyList<LyricWord>()
        private var wordScroll: WordLyricScroll? = null
        private var wordIndex = -1
        private var wordFraction = 0f
        private data class GlowingWord(val glow: AmllWordGlow, val boundaries: IntArray, val startMs: Long) {
            val endMs = startMs + glow.endOffsetMs
        }

        private var wordEmphases = emptyList<GlowingWord?>()
        private var glowingWords = emptyList<GlowingWord>()
        private var liftEnds = longArrayOf()
        private var hasGlow = false
        private var wordPosition = 0L
        private var retreatMs: Long? = null
        private var avoidWords = false
        private var cameraUnits = emptyList<CameraWordBounds>()
        private var cameraGraphemes = emptyList<CameraWordBounds>()
        private val paths = HashMap<Long, Path>()
        var cameraSeam = 0f
        fun paintDiagnostics() = "#${paint.color.toUInt().toString(16)}/alpha=${paint.alpha}/present=${layout != null}"
        val height: Int get() = spacingLayout?.height ?: 0
        val width: Float get() = layout?.getLineWidth(0) ?: 0f

        fun update(
            value: String?, size: Float, opacity: Int, face: Typeface, referenceFace: Typeface,
            japaneseLocale: Boolean, rgb: Int, bitmap: Bitmap?,
            newWords: List<LyricWord>, avoidCamera: Boolean, newGradient: LyricGradient?,
        ) {
            if (texture !== bitmap) {
                texture = bitmap
                textureShader = bitmap?.takeUnless { it.isRecycled }?.let {
                    BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
            }
            val locales = if (japaneseLocale) japaneseLocales else defaultLocales
            val layoutChanged = value != text || size != paint.textSize || face != paint.typeface ||
                referenceFace != spacingFace || paint.textLocales != locales
            if (layoutChanged) {
                text = value
                paint.textSize = size
                paint.typeface = face
                paint.textLocales = locales
                spacingFace = referenceFace
                layout = value?.let {
                    val singleLine = it.replace('\n', ' ')
                    fun measure(textPaint: TextPaint): StaticLayout {
                        val width = (ceil(Layout.getDesiredWidth(singleLine, textPaint)).toInt() + 2).coerceAtLeast(1)
                        return StaticLayout.Builder.obtain(singleLine, 0, singleLine.length, textPaint, width)
                            .setIncludePad(false).setMaxLines(1).build()
                    }
                    measure(paint).also { rendered ->
                        spacingLayout = if (face == referenceFace) rendered else
                            measure(TextPaint(paint).apply { typeface = referenceFace })
                    }
                }
                if (value == null) spacingLayout = null
                inkTopExtra = 0f
                inkBottomExtra = 0f
                val rendered = layout
                if (rendered != null && face != referenceFace) {
                    val bounds = Rect()
                    paint.getTextBounds(rendered.text.toString(), 0, rendered.text.length, bounds)
                    val metrics = paint.fontMetrics
                    val baseline = rendered.getLineBaseline(0).toFloat()
                    inkTopExtra = ceil((-(baseline + minOf(metrics.top, bounds.top.toFloat()))).coerceAtLeast(0f))
                    inkBottomExtra = ceil((baseline + maxOf(metrics.bottom, bounds.bottom.toFloat()) - rendered.height).coerceAtLeast(0f))
                }
                paths.clear()
                avoidWords = false
                wordSource = emptyList()
                words = emptyList()
                wordScroll = null
                wordEmphases = emptyList()
                glowingWords = emptyList()
                liftEnds = longArrayOf()
                cameraUnits = emptyList()
                cameraGraphemes = emptyList()
            }
            val measured = layout
            if (layoutChanged || gradient != newGradient) {
                gradient = newGradient
                gradientShader = if (measured != null && newGradient != null && width > 0f) {
                    val start = measured.getLineLeft(0)
                    LinearGradient(start, 0f, start + width, 0f,
                        intArrayOf(newGradient.start, newGradient.center, newGradient.end), null, Shader.TileMode.CLAMP)
                } else null
            }
            if (avoidCamera != avoidWords) {
                avoidWords = avoidCamera
                if (measured != null && avoidCamera) {
                    cameraUnits = cameraWordBounds(measured, groupLatin = true)
                    cameraGraphemes = cameraWordBounds(measured, groupLatin = false)
                } else {
                    cameraUnits = emptyList()
                    cameraGraphemes = emptyList()
                }
            }
            if (wordSource != newWords) {
                wordSource = newWords
                words = if (measured == null) emptyList() else safeWordRanges(measured, newWords)
                wordScroll = if (measured != null && measured.getParagraphDirection(0) == Layout.DIR_LEFT_TO_RIGHT &&
                    measured.text.indices.none(measured::isRtlCharAt)
                ) {
                    val start = measured.getLineLeft(0)
                    WordLyricScroll.fromLayout(words, width) { measured.getPrimaryHorizontal(it) - start }
                } else null
                wordEmphases = if (wordScroll != null && measured != null) {
                    val value = measured.text.toString()
                    val breaks = BreakIterator.getCharacterInstance().apply { setText(value) }
                    words.mapIndexed { index, word ->
                        val duration = (word.endMs ?: word.startMs) - word.startMs
                        if (!AmllWordGlow.appliesTo(value.substring(word.from, word.until), duration)) {
                            return@mapIndexed null
                        }
                        val boundaries = buildList {
                            add(word.from)
                            var next = breaks.following(word.from)
                            while (next < word.until) {
                                add(next)
                                next = breaks.next()
                            }
                            add(word.until)
                        }.toIntArray()
                        val glow = AmllWordGlow(duration, index == words.lastIndex, boundaries.size - 1)
                        GlowingWord(glow, boundaries, word.startMs)
                    }
                } else emptyList()
                glowingWords = wordEmphases.filterNotNull()
                var latestEnd = Long.MIN_VALUE
                liftEnds = LongArray(words.size) { index ->
                    val word = words[index]
                    val duration = (word.endMs ?: word.startMs) - word.startMs
                    val liftDuration = wordEmphases.getOrNull(index)?.glow?.liftEndOffsetMs
                        ?: AmllWordGlow.normalLiftDuration(duration)
                    latestEnd = maxOf(latestEnd, word.startMs + liftDuration)
                    latestEnd
                }
            }
            paint.color = rgb
            paint.alpha = (opacity * 255 + 50) / 100
        }

        fun sampleOutgoingWords(position: Long, exitMs: Long) {
            sampleWords(minOf(position, exitMs))
            if (position >= exitMs) {
                retreatMs = position - exitMs
                hasGlow = hasGlow && position - exitMs < AMLL_GLOW_SETTLE_MS
            }
        }

        fun sampleWords(position: Long) {
            retreatMs = null
            val match = words.binarySearchBy(position) { it.startMs }
            wordIndex = if (match < 0) -match - 2 else match
            while (wordIndex + 1 < words.size && words[wordIndex + 1].startMs <= position) wordIndex++
            val word = words.getOrNull(wordIndex)
            wordFraction = word?.fraction(position) ?: 0f
            wordPosition = position
            hasGlow = glowingWords.any { position >= it.startMs && position < it.endMs }
        }

        fun wordProgress(
            viewport: CapsuleTextViewport, feather: OuterLyricFeather, anchor: Float, other: Lane?,
        ): Float? {
            val highlight = wordScroll?.highlightAt(wordIndex, wordFraction) ?: return null
            if (viewport.travel(width) > 0f) return followHighlight(viewport, feather, anchor, highlight)
            if (other != null && viewport.travel(other.width) > 0f) {
                // A short timed original still drives a longer, untimed translation.
                return other.followHighlight(viewport, feather, anchor, highlight / width * other.width)
            }
            // A short line can still need a little travel to clear the camera.
            return highlight / width
        }

        private fun followHighlight(
            viewport: CapsuleTextViewport, feather: OuterLyricFeather, anchor: Float, highlight: Float,
        ): Float {
            val head = viewport.textOffset(width, 0f, feather.trailingInset)
            val tail = viewport.textOffset(width, 1f, feather.trailingInset)
            val measured = layout ?: return 0f
            return wordFollowProgress(highlight, anchor, head, tail) { origin ->
                val shift = cameraShift(width, viewport.right - viewport.left, origin, head, tail, 1f)
                val clusterShift = if (shift != null && shift.shiftsSuffix &&
                    highlight >= measured.getPrimaryHorizontal(shift.split) - measured.getLineLeft(0)
                ) shift.offset else 0f
                val inset = if (cameraSeam > 0f && origin + highlight + clusterShift >= cameraSeam)
                    cameraHeadInset(cameraBufferPx, head, origin) else 0f
                clusterShift + inset
            }
        }

        private fun cameraShift(
            lineWidth: Float, viewportWidth: Float, origin: Float, head: Float, tail: Float, scale: Float,
        ): CameraWordShift? = cameraWordShift(cameraUnits, lineWidth, viewportWidth, cameraSeam, origin, head, tail, scale)
            ?: cameraWordShift(cameraGraphemes, lineWidth, viewportWidth, cameraSeam, origin, head, tail, scale)

        fun wordRedrawDelay(position: Long): Long? {
            val word = words.getOrNull(wordIndex)
            if (hasGlow || wordLiftEnabled && wordIndex >= 0 && position < liftEnds[wordIndex]) return 0L
            if (word != null && position < (word.endMs ?: word.startMs)) return 0L
            return words.getOrNull(wordIndex + 1)?.let { (it.startMs - position).coerceAtLeast(1L) }
        }

        fun draw(
            canvas: Canvas, viewport: CapsuleTextViewport, feather: OuterLyricFeather,
            y: Float, progress: Float, alpha: Float,
        ) {
            val extraTravel = extraCameraTravel(viewport)
            val head = extraTravel?.head ?: viewport.textOffset(width, 0f, feather.trailingInset)
            val tail = extraTravel?.tail ?: viewport.textOffset(width, 1f, feather.trailingInset)
            val offset = if (extraTravel != null) lerp(head, tail, progress) else viewport.textOffset(width, progress, feather.trailingInset)
            val baselineShift = (spacingLayout?.getLineBaseline(0) ?: 0) - (layout?.getLineBaseline(0) ?: 0)
            drawAt(canvas, viewport, feather, y + baselineShift, offset, scale = 1f,
                inkAlpha = paint.alpha * alpha, fade = viewport.edgeFade(width, progress, feather), head = head, tail = tail)
        }

        fun extraCameraTravel(viewport: CapsuleTextViewport): CameraLyricTravel? {
            if (cameraUnits.isEmpty() || cameraSeam <= 0f || viewport.travel(width) > 0f) return null
            val viewportWidth = viewport.right - viewport.left
            val origin = viewport.textOffset(width, 0f)
            if (cameraWordShift(cameraUnits, width, viewportWidth, cameraSeam, origin, origin, origin) != null) return null
            return cameraLyricTravel(cameraUnits, width, viewportWidth, cameraSeam, origin)
                ?: cameraLyricTravel(cameraGraphemes, width, viewportWidth, cameraSeam, origin)
        }

        fun drawPromoted(
            canvas: Canvas, viewport: CapsuleTextViewport, feather: OuterLyricFeather, previous: Lane,
            fromTop: Float, toTop: Float, progress: Float, phase: Float, alpha: Float,
        ) {
            val measured = layout ?: return
            if (phase == 0f) {
                previous.draw(canvas, viewport, feather, fromTop, 0f, alpha)
                return
            }
            val baseline = spacingLayout?.getLineBaseline(0) ?: return
            val oldBaseline = previous.spacingLayout?.getLineBaseline(0) ?: return
            val scale = lerp(previous.paint.textSize / paint.textSize, 1f, phase)
            val y = lerp(fromTop + oldBaseline, toTop + baseline, phase) - measured.getLineBaseline(0) * scale
            val previousHead = previous.extraCameraTravel(viewport)?.head ?: viewport.textOffset(previous.width, 0f, feather.trailingInset)
            val travel = extraCameraTravel(viewport)
            val head = travel?.head ?: viewport.textOffset(width, 0f, feather.trailingInset)
            val tail = travel?.tail ?: viewport.textOffset(width, 1f, feather.trailingInset)
            val targetOffset = if (travel != null) lerp(head, tail, progress) else viewport.textOffset(width, progress, feather.trailingInset)
            val x = lerp(previousHead, targetOffset, phase)
            val fromFade = viewport.edgeFade(previous.width, 0f, feather)
            val toFade = viewport.edgeFade(width, progress, feather)
            val fade = EdgeFade(lerp(fromFade.left, toFade.left, phase), lerp(fromFade.right, toFade.right, phase))
            drawAt(canvas, viewport, feather, y, x, scale,
                lerp(previous.paint.alpha.toFloat(), paint.alpha.toFloat(), phase) * alpha, fade,
                blendInk(previous.paint.color, paint.color, phase.toDouble()),
                head = lerp(previousHead, head, phase), tail = lerp(previousHead, tail, phase),
            )
        }

        private fun drawAt(
            canvas: Canvas, viewport: CapsuleTextViewport, feather: OuterLyricFeather,
            y: Float, offset: Float, scale: Float, inkAlpha: Float, fade: EdgeFade, color: Int = paint.color,
            head: Float, tail: Float,
        ) {
            val measured = layout ?: return
            if (inkAlpha <= 0f) return
            val inset = if (cameraSeam > 0f && textureOffsetX > 0f) cameraHeadInset(cameraBufferPx, head, offset) else 0f
            val x = viewport.left + offset + inset - measured.getLineLeft(0) * scale
            val originalColor = paint.color
            val originalAlpha = paint.alpha
            val viewportWidth = viewport.right - viewport.left
            val shift = cameraShift(width * scale, viewportWidth, offset, head, tail, scale)
            val crossing = cameraWordFade(cameraGraphemes, cameraSeam, offset, scale, shift)
            val liftScale = if (wordLiftEnabled && wordIndex >= 0) paint.textSize * scale else 0f
            val glowPadding = if (hasGlow) paint.textSize * 0.5f * scale else 0f
            val top = y - inkTopExtra * scale - liftScale * AMLL_WORD_LIFT_CLIP_EM - glowPadding
            val bottom = y + (measured.height + inkBottomExtra) * scale + glowPadding
            try {
                outerMask.draw(canvas, viewport.left, top, viewport.right, bottom, feather, fade) masked@{ target ->
                    // Clip from the translated split so ink from the left slice cannot reappear on the right.
                    if (inset > 0f && !target.clipRect(viewport.left + cameraSeam + inset, top, viewport.right, bottom)) return@masked
                    paint.color = color
                    val image = texture
                    val shader = textureShader
                    val textured = image != null && shader != null && !image.isRecycled &&
                        textureArea.width() > 0f && textureArea.height() > 0f
                    val sx: Float
                    val sy: Float
                    if (textured) {
                        artworkCrop(image, textureArea.width() / textureArea.height(), textureCrop)
                        sx = textureArea.width() / textureCrop.width()
                        sy = textureArea.height() / textureCrop.height()
                    } else {
                        sx = 0f
                        sy = 0f
                    }
                    drawLayout(target, measured, shift, crossing, liftScale) { dx, dy, brightness, sweep, lit ->
                        paint.alpha = (inkAlpha * brightness).toInt()
                        if (textured) {
                            textureMatrix.setScale(sx / scale, sy / scale)
                            textureMatrix.postTranslate(
                                (textureArea.left - textureCrop.left * sx - textureOffsetX - x - dx) / scale,
                                (textureArea.top - textureCrop.top * sy - y - dy) / scale,
                            )
                            shader.setLocalMatrix(textureMatrix)
                            paint.shader = shader
                        } else paint.shader = gradientShader
                        if (sweep != null) paint.shader = sweep.applyTo(paint.shader, color)
                        if (hdrRatio > 1f && (lit || hdrAllInk)) {
                            paint.shader = hdrInk.apply(
                                paint.shader ?: lineSweep.solidShader(color), hdrRatio,
                                sweep?.gradientStart ?: 0f,
                                sweep?.featherWidth ?: 0f,
                                movingInk = textured || sweep != null,
                            )
                        }
                        target.translate(x + dx, y + dy)
                        if (scale != 1f) target.scale(scale, scale)
                    }
                }
            } finally {
                paint.shader = null
                paint.color = originalColor
                paint.alpha = originalAlpha
            }
        }

        private fun drawLayout(
            canvas: Canvas, measured: StaticLayout, shift: CameraWordShift?, crossing: CameraWordFade?,
            liftScale: Float,
            prepare: (dx: Float, dy: Float, alpha: Float, sweep: WordHighlightSweep?, lit: Boolean) -> Unit,
        ) {
            val length = measured.text.length
            val active = words.getOrNull(wordIndex)
            if (words.isEmpty() && shift == null && crossing == null) {
                prepare(0f, 0f, 1f, null, true)
                measured.draw(canvas)
                return
            }

            fun drawRange(from: Int, until: Int, inkAlpha: Float, dy: Float, sweep: WordHighlightSweep? = null) {
                if (from >= until) return
                val split = shift?.split?.coerceIn(from, until) ?: until
                fun drawPart(first: Int, last: Int, dx: Float, alpha: Float) {
                    if (first >= last || alpha <= 0f) return
                    val save = canvas.save()
                    try {
                        prepare(dx, dy, alpha, sweep, sweep != null || inkAlpha == 1f)
                        drawWithGlow(canvas, measured, first, last, sweep)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                }
                fun drawBand(first: Int, last: Int, dx: Float) {
                    if (first >= last) return
                    val unit = crossing?.unit
                    if (unit == null || unit.until <= first || unit.from >= last) {
                        drawPart(first, last, dx, inkAlpha)
                        return
                    }
                    val startFade = maxOf(first, unit.from)
                    val endFade = minOf(last, unit.until)
                    drawPart(first, startFade, dx, inkAlpha)
                    if (crossing.majorityOnRight == (textureOffsetX > 0f)) {
                        drawPart(startFade, endFade, dx, inkAlpha * crossing.opacity)
                    }
                    drawPart(endFade, last, dx, inkAlpha)
                }
                drawBand(from, split, shift?.offset?.takeIf { !shift.shiftsSuffix } ?: 0f)
                drawBand(split, until, shift?.offset?.takeIf { shift.shiftsSuffix } ?: 0f)
            }

            if (words.isEmpty()) {
                drawRange(0, length, 1f, 0f)
                return
            }
            val retreat = retreatMs
            val scroll = wordScroll
            val continuous = scroll != null || retreat != null
            val mask = if (scroll != null && retreat == null) {
                // Match the reference's half-line-height linear feather. Keep it in
                // unshifted layout coordinates so the camera split doesn't reset it.
                val feather = measured.getLineBottom(0) * 0.5f
                lineSweep.position(measured.getLineLeft(0) + scroll.sweepAt(wordIndex, wordFraction, feather), feather)
                lineSweep
            } else null
            if (active == null) {
                drawRange(0, length, if (continuous) 1f else LEGACY_UNPLAYED_ALPHA, 0f, mask)
                return
            }
            val fallbackMask = if (!continuous && wordFraction > 0f && wordFraction < 1f &&
                legacySweep.moveWithin(selection(measured, active.from, active.until), wordFraction, legacyFeatherPx)
            ) legacySweep else null
            val activeAlpha = if (continuous || wordFraction == 1f || fallbackMask != null) 1f else LEGACY_UNPLAYED_ALPHA
            if (liftScale == 0f) {
                drawRange(0, active.from, 1f, 0f, mask)
                drawRange(active.from, active.until, activeAlpha, 0f, mask ?: fallbackMask)
            } else {
                // At rest, all earlier words share one translation. While leaving a row,
                // rewind each word from its own current phase.
                var movingFrom = 0
                if (retreat == null) while (movingFrom < wordIndex && liftEnds[movingFrom] <= wordPosition) movingFrom++
                drawRange(0, words[movingFrom].from, 1f, -AMLL_WORD_LIFT_EM * liftScale, mask)
                for (index in movingFrom..wordIndex) {
                    val word = words[index]
                    val elapsed = wordPosition - word.startMs
                    val emphasis = wordEmphases.getOrNull(index)
                    val alpha = if (index == wordIndex) activeAlpha else 1f
                    val sweep = mask ?: fallbackMask.takeIf { index == wordIndex }
                    if (emphasis != null && (retreat != null || elapsed < emphasis.glow.liftEndOffsetMs)) {
                        for (i in 0 until emphasis.boundaries.lastIndex) {
                            val dy = -emphasis.glow.liftEm(elapsed, i, retreat) * liftScale
                            drawRange(emphasis.boundaries[i], emphasis.boundaries[i + 1], alpha, dy, sweep)
                        }
                    } else {
                        val duration = (word.endMs ?: word.startMs) - word.startMs
                        val rise = if (emphasis != null) AMLL_WORD_LIFT_EM
                            else AmllWordGlow.normalLiftEm(elapsed, duration, retreat)
                        drawRange(word.from, word.until, alpha, -rise * liftScale, sweep)
                    }
                }
            }
            drawRange(active.until, length, if (continuous) 1f else LEGACY_UNPLAYED_ALPHA, 0f, mask)
        }

        private fun drawWithGlow(canvas: Canvas, measured: StaticLayout, first: Int, last: Int, sweep: WordHighlightSweep?) {
            val length = measured.text.length
            fun drawPlain(from: Int, until: Int) {
                if (from >= until) return
                if (from == 0 && until == length) {
                    measured.draw(canvas)
                    return
                }
                val save = canvas.save()
                try {
                    if (canvas.clipPath(selection(measured, from, until))) measured.draw(canvas)
                } finally {
                    canvas.restoreToCount(save)
                }
            }

            var plainStart = first
            if (hasGlow) for (word in glowingWords) {
                if (word.boundaries.first() >= last) break
                if (wordPosition < word.startMs || wordPosition >= word.endMs || word.boundaries.last() <= first) continue
                for (index in 0 until word.boundaries.lastIndex) {
                    val from = word.boundaries[index]
                    val until = word.boundaries[index + 1]
                    if (from < first || until > last) continue
                    val level = word.glow.strengthAt(wordPosition - word.startMs, index, retreatMs)
                    if (level <= 0f) continue
                    val left = measured.getPrimaryHorizontal(from)
                    val center = (left + measured.getPrimaryHorizontal(until)) / 2f
                    val baseline = measured.getLineBaseline(0).toFloat()
                    val maskAlpha = sweep?.opacityAt(center) ?: 1f
                    val glowAlpha = (paint.alpha * word.glow.opacityForStrength(level) * maskAlpha).toInt()
                    val glyphScale = word.glow.glyphScale(level)
                    drawPlain(plainStart, from)
                    val save = canvas.save()
                    try {
                        canvas.translate(word.glow.glyphShiftXEm(level, index, word.boundaries.lastIndex) * paint.textSize,
                            word.glow.glyphShiftYEm(level) * paint.textSize)
                        canvas.scale(glyphScale, glyphScale, center, baseline - paint.textSize * 0.3f)
                        if (glowAlpha > 0) paint.setShadowLayer(word.glow.radiusEm * paint.textSize,
                            0f, 0f, Color.argb(glowAlpha, 255, 255, 255))
                        canvas.drawTextRun(measured.text, from, until, 0, length, left, baseline, false, paint)
                    } finally {
                        paint.clearShadowLayer()
                        canvas.restoreToCount(save)
                    }
                    plainStart = until
                }
            }
            drawPlain(plainStart, last)
        }

        private fun selection(layout: StaticLayout, from: Int, until: Int): Path {
            val key = (from.toLong() shl 32) or until.toLong()
            paths[key]?.let { return it }
            if (paths.size >= 96) paths.clear()
            return Path().also { path ->
                layout.getSelectionPath(from, until, path)
                if (layout.height > 0 && (inkTopExtra > 0f || inkBottomExtra > 0f)) {
                    val vertical = Matrix().apply {
                        setScale(1f, (layout.height + inkTopExtra + inkBottomExtra) / layout.height)
                        postTranslate(0f, -inkTopExtra)
                    }
                    path.transform(vertical)
                }
                paths[key] = path
            }
        }

        private fun safeWordRanges(layout: StaticLayout, ranges: List<LyricWord>): List<LyricWord> {
            if (ranges.isEmpty()) return ranges
            val letters = BreakIterator.getCharacterInstance().apply { setText(layout.text.toString()) }
            return ranges.takeIf { words -> words.all { word ->
                word.from in 0 until word.until && word.until <= layout.text.length &&
                    letters.isBoundary(word.from) && letters.isBoundary(word.until)
            } }.orEmpty()
        }

        private fun cameraWordBounds(layout: StaticLayout, groupLatin: Boolean): List<CameraWordBounds> {
            val value = layout.text.toString()
            if (value.indices.any(layout::isRtlCharAt)) return emptyList()
            val breaks = BreakIterator.getCharacterInstance().apply { setText(value) }
            val units = ArrayList<IntRange>()
            var from = breaks.first()
            var until = breaks.next()
            while (until != BreakIterator.DONE) {
                val letter = value[from]
                val prior = units.lastOrNull()
                val previousChar = value.getOrNull(from - 1)
                if (!letter.isWhitespace()) {
                    val joins = prior != null && previousChar != null && prior.last + 1 == from &&
                        ((groupLatin && isLatinWordChar(letter) && isLatinWordChar(previousChar)) ||
                            letter in FOLLOWING_PUNCTUATION || previousChar in OPENING_PUNCTUATION)
                    if (joins) units[units.lastIndex] = prior.first until until
                    else units += from until until
                }
                from = until
                until = breaks.next()
            }
            val lineLeft = layout.getLineLeft(0)
            return units.mapNotNull { range ->
                val l = layout.getPrimaryHorizontal(range.first) - lineLeft
                val r = layout.getPrimaryHorizontal(range.last + 1) - lineLeft
                if (r > l) CameraWordBounds(range.first, range.last + 1, l, r) else null
            }
        }

        private fun isLatinWordChar(char: Char): Boolean = char.isDigit() || char in "'’-" ||
            char.isLetter() && Character.UnicodeScript.of(char.code) == Character.UnicodeScript.LATIN

        private companion object {
            const val OPENING_PUNCTUATION = "([{（「『〈《“‘"
            const val FOLLOWING_PUNCTUATION = ")]}）」。』〉》”’，。、！？；：,.!?;:…"
        }
    }
}

/** Modulates the existing ink in layout coordinates, even when the camera splits it. */
private class WordHighlightSweep(private val dimAlpha: Float) {
    private val bounds = RectF()
    private val matrix = Matrix()
    private val mask = LinearGradient(
        0f, 0f, 1f, 0f,
        Color.WHITE, Color.argb((255 * dimAlpha).toInt(), 255, 255, 255), Shader.TileMode.CLAMP,
    )
    private var solidColor = Color.TRANSPARENT
    private var solidInk: Shader? = null
    private var source: Shader? = null
    private var composed: ComposeShader? = null

    var gradientStart = 0f
        private set
    var featherWidth = 1f
        private set

    fun opacityAt(x: Float): Float {
        val fraction = ((x - gradientStart) / featherWidth).coerceIn(0f, 1f)
        return 1f - (1f - dimAlpha) * fraction
    }

    fun moveWithin(selection: Path, fraction: Float, maxFeatherWidth: Float): Boolean {
        selection.computeBounds(bounds, true)
        val width = bounds.width()
        if (width <= 0f) return false
        val feather = minOf(maxFeatherWidth, width / 2f)
        position(bounds.left - feather / 2f + (width + feather) * fraction, feather)
        return true
    }

    fun position(center: Float, feather: Float) {
        gradientStart = center - feather / 2f
        featherWidth = feather
        matrix.setScale(feather, 1f)
        matrix.postTranslate(gradientStart, 0f)
        mask.setLocalMatrix(matrix)
    }

    fun applyTo(ink: Shader?, color: Int): Shader {
        val original = ink ?: solidShader(color)
        composed?.takeIf { source === original }?.let { return it }
        source = original
        return ComposeShader(original, mask, PorterDuff.Mode.DST_IN).also { composed = it }
    }

    fun solidShader(color: Int): Shader {
        solidInk?.takeIf { solidColor == color }?.let { return it }
        solidColor = color
        val opaque = color or Color.BLACK
        return LinearGradient(0f, 0f, 1f, 0f, opaque, opaque, Shader.TileMode.CLAMP).also { solidInk = it }
    }
}

internal fun LyricFrame.supportsHdrHighlight(): Boolean = !isTrackInfo && countdown == null

private fun lerp(start: Float, end: Float, fraction: Float): Float = start + (end - start) * fraction
