package shop.terramoor.github.io.systemui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import shop.terramoor.github.io.lyrics.LyricCountdown
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

private const val INTRO_DOT_RADIUS_DP = 3.15f
private const val DOT_STEP_IN_RADII = 3.25f
private const val BREATH_TARGET_MS = 4000L
private const val MIN_BREATH_BODY_MS = 3000L
private const val INTERLUDE_ENTRY_MS = 500L
private const val DOT_ENTRY_MS = 750f
private const val DOT_STAGGER_MS = 80f
private const val EXIT_GROW_MS = 750f
private const val EXIT_SHRINK_MS = 250f
private const val EXIT_MS = EXIT_GROW_MS + EXIT_SHRINK_MS
private const val DOT_MAX_SCALE = 1.4f
private const val DOT_EXIT_SCALE = 0.4f
internal const val INTERLUDE_REOPEN_MS = 420L
private const val INTERLUDE_FULL_WIDTH_LEAD_MS = 32L
internal const val VIEWPORT_HANDOFF_MS = 240L
private const val DOT_SIDE_PADDING_DP = 4f

private fun dotRadius(density: Float, height: Float) = minOf(INTRO_DOT_RADIUS_DP * density, height / 5f)

private fun dotSpan(radius: Float) = 2f * (1f + DOT_STEP_IN_RADII) * radius

/** Playback-clock sampler shared by the capsule and the always-on display. */
internal class AmllCountdownAnimation {
    val dotAlpha = FloatArray(3)
    var scale = 1f
        private set

    /** null when hidden, 0 when animating, or the delay to the end of the entry hold. */
    fun sample(elapsedMs: Long, durationMs: Long, isIntro: Boolean, reentered: Boolean = false): Long? {
        val hold = if (isIntro && !reentered) 0L else INTERLUDE_ENTRY_MS
        val body = durationMs - hold - EXIT_MS
        if (body < DOT_ENTRY_MS + 2 * DOT_STAGGER_MS || elapsedMs >= durationMs || elapsedMs < 0L) {
            dotAlpha.fill(0f)
            scale = 1f
            return null
        }
        if (elapsedMs < hold) {
            dotAlpha.fill(0f)
            scale = 1f
            return hold - elapsedMs
        }
        val time = (elapsedMs - hold).toFloat()
        val breathing = body >= MIN_BREATH_BODY_MS
        val segment = ((body + EXIT_GROW_MS) / 3f).roundToInt().toFloat()
        val third = body - segment * 2f
        val thirdTarget = if (breathing) (third / segment).coerceIn(0f, 1f) else 1f
        val exit = time - body
        val opacity = entry.at(unit(time / 180f)) * (1f - fadeOut.at(unit((exit - EXIT_GROW_MS) / EXIT_SHRINK_MS)))
        scale = when {
            exit >= EXIT_GROW_MS -> DOT_MAX_SCALE - (DOT_MAX_SCALE - DOT_EXIT_SCALE) * shrink.at(unit((exit - EXIT_GROW_MS) / EXIT_SHRINK_MS))
            exit >= 0f -> 1f + (DOT_MAX_SCALE - 1f) * grow.at(unit(exit / EXIT_GROW_MS))
            breathing -> breathe(time, body)
            else -> 1f
        }
        for (index in dotAlpha.indices) {
            val light = when {
                !breathing -> 1f
                exit >= 0f -> if (index < 2) 1f else thirdTarget + (1f - thirdTarget) * unit(exit / EXIT_GROW_MS)
                index < 2 -> lightUp.at(unit((time - index * segment) / segment))
                else -> thirdTarget * lightUp.at(unit((time - 2 * segment) / third))
            }
            val enter = unit((time - index * DOT_STAGGER_MS) / DOT_ENTRY_MS)
            dotAlpha[index] = (0.2f + 0.7f * light) * enter * enter * opacity
        }
        return 0L
    }

    private fun breathe(time: Float, body: Float): Float {
        val cycles = (body / BREATH_TARGET_MS).toInt().coerceAtLeast(1)
        val period = body / cycles
        val phase = time % period / period
        val angle = 4.0 * PI * phase
        val sine = sin(angle)
        val cosine = cos(angle)
        val eased = phase - 0.084 * sine + 0.008 * (1.0 - cosine) + 0.0046 * sine * (cosine - sine)
        return (1f + (DOT_MAX_SCALE - 1f) * 2 * minOf(eased, 1.0 - eased)).toFloat()
    }

    private companion object {
        val lightUp = AmllWordGlow.CubicCurve(0.56f, 0.01f, 0.45f, 1f)
        val entry = AmllWordGlow.CubicCurve(0.59f, 0.02f, 0.07f, 1f)
        val grow = AmllWordGlow.CubicCurve(0.14f, 0.06f, 0.25f, 1f)
        val shrink = AmllWordGlow.CubicCurve(0.29f, 0.03f, 1f, 0.38f)
        val fadeOut = AmllWordGlow.CubicCurve(0.43f, 0.08f, 0.83f, 0.31f)
        fun unit(value: Float) = value.coerceIn(0f, 1f)
    }
}

internal fun interludeCapsuleWidth(
    countdown: LyricCountdown, position: Long, normalWidth: Int, height: Float, density: Float,
    leading: Float, trailing: Float, cameraOffset: Float, cameraRadius: Float, animateOutgoingLyric: Boolean,
): Int {
    if (countdown.isIntro || position !in countdown.startMs until countdown.endMs) return normalWidth
    val elapsed = position - countdown.startMs
    val remaining = countdown.endMs - position
    val entryHold = if (animateOutgoingLyric) LYRIC_MOTION_DURATION_MS else 0L
    val shrink = ((elapsed - entryHold).toFloat() / (INTERLUDE_ENTRY_MS - entryHold)).coerceIn(0f, 1f)
    val reopen = ((remaining - INTERLUDE_FULL_WIDTH_LEAD_MS).toFloat() /
        (INTERLUDE_REOPEN_MS - INTERLUDE_FULL_WIDTH_LEAD_MS)).coerceIn(0f, 1f)
    val phase = minOf(shrink, reopen)
    if (phase <= 0f) return normalWidth

    // The dots keep breathing visually, but the short-island envelope stays fixed.
    // Letting the width follow the pulse makes the OEM foreground recalculate its
    // bounds repeatedly and is the source of the edge flash during handoffs.
    val dots = dotSpan(dotRadius(density, height) * DOT_MAX_SCALE) + 2f * DOT_SIDE_PADDING_DP * density
    val contentWidth = if (cameraRadius > 0f) {
        // Keep the island centered while reserving the dots entirely to the right of the camera.
        2f * maxOf(leading + cameraRadius - cameraOffset, trailing + cameraRadius + cameraOffset + dots)
    } else leading + dots + trailing
    val compactWidth = maxOf(height, contentWidth).coerceAtMost(normalWidth.toFloat())
    val ease = phase * phase * (3f - 2f * phase)
    return (normalWidth - (normalWidth - compactWidth) * ease).roundToInt()
}

/** Keep sampling the width even while the countdown content is holding or hidden. */
internal fun interludeWidthRedrawDelay(countdown: LyricCountdown, position: Long): Long? {
    if (countdown.isIntro || position !in countdown.startMs until countdown.endMs) return null
    if (position - countdown.startMs < INTERLUDE_ENTRY_MS) return 0L
    val remaining = countdown.endMs - position
    return when {
        remaining > INTERLUDE_REOPEN_MS -> remaining - INTERLUDE_REOPEN_MS
        remaining > INTERLUDE_FULL_WIDTH_LEAD_MS -> 0L
        else -> null
    }
}

/** Blend in from full width when SystemUI returns control partway through an interlude. */
internal fun interludeViewportInset(width: Int, requestedWidth: Int, ownedForMs: Long): Pair<Int, Boolean> {
    val phase = (ownedForMs.toFloat() / VIEWPORT_HANDOFF_MS).coerceIn(0f, 1f)
    val inset = (width - requestedWidth) / 2f
    return (inset * phase * phase * (3f - 2f * phase)).toInt() to (inset >= 1f && phase < 1f)
}

internal class CapsuleIntroDots {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hdrInk = LyricHdrInk()
    private val animation = AmllCountdownAnimation()

    fun draw(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, density: Float,
        position: Long, duration: Long, isIntro: Boolean, color: Int, opacity: Float, offsetY: Float = 0f, hdrRatio: Float = 1f,
        reentered: Boolean = false,
    ): Long? {
        if (right <= left || duration <= 0 || opacity <= 0f) return null
        val redraw = animation.sample(position, duration, isIntro, reentered) ?: return null
        if (redraw > 0L) return redraw
        val widthLimit = (right - left) / dotSpan(DOT_MAX_SCALE)
        val radius = minOf(dotRadius(density, bottom - top), widthLimit) * animation.scale
        val center = (left + right) * 0.5f
        val centerY = (top + bottom) * 0.5f + offsetY
        paint.color = color
        paint.shader = if (hdrRatio > 1f && canvas.isHardwareAccelerated) {
            hdrInk.apply(LinearGradient(0f, 0f, 1f, 0f, color, color, Shader.TileMode.CLAMP), hdrRatio, 0f, 0f, true)
        } else null
        repeat(3) { index ->
            paint.alpha = (255 * animation.dotAlpha[index] * opacity).roundToInt()
            canvas.drawCircle(center + (index - 1) * radius * DOT_STEP_IN_RADII, centerY, radius, paint)
        }
        paint.shader = null
        return redraw
    }
}
