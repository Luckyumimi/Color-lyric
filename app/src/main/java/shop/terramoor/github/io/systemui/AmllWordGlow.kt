package shop.terramoor.github.io.systemui

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

internal const val AMLL_WORD_LIFT_EM = 0.05f
internal const val AMLL_WORD_LIFT_CLIP_EM = 0.10f
internal const val AMLL_GLOW_SETTLE_MS = 250L

/** Samples each grapheme's emphasis directly from the playback clock. */
internal class AmllWordGlow(durationMs: Long, finalWord: Boolean, characterCount: Int) {
    private val duration = durationMs.toFloat() * if (finalWord) 1.2f else 1f
    private val delay = duration / (2.5f * characterCount)
    private val amount = (strength(durationMs / 2000f) * if (finalWord) 0.96f else 0.6f).coerceAtMost(1.2f)
    private val blur = (strength(durationMs / 3000f) * if (finalWord) 0.75f else 0.5f).coerceAtMost(0.8f)
    val radiusEm = blur * 0.3f
    val endOffsetMs = ceil(duration + delay * (characterCount - 1)).toLong()
    private val liftDuration = duration * 1.4f
    val liftEndOffsetMs = ceil(liftDuration + delay * (characterCount - 1)).toLong()

    fun liftEm(elapsed: Long, index: Int, retreatMs: Long? = null): Float {
        val local = elapsed - delay * index
        val phase = if (retreatMs == null) local / liftDuration
            else (local.coerceAtMost(liftDuration) - retreatMs) / liftDuration
        if (phase <= 0f) return 0f
        if (phase >= 1f) return AMLL_WORD_LIFT_EM
        return AMLL_WORD_LIFT_EM * (phase + sin(phase * PI).toFloat())
    }

    fun strengthAt(elapsed: Long, index: Int, retreatMs: Long? = null): Float {
        val phase = (elapsed - delay * index) / duration
        if (phase <= 0f || phase >= 1f) return 0f
        val progress = if (retreatMs == null) phase else {
            val distance = if (phase > 0.5f) 1f - phase else phase
            val settle = (retreatMs / minOf(AMLL_GLOW_SETTLE_MS.toFloat(), distance * duration)).coerceIn(0f, 1f)
            if (phase > 0.5f) phase + distance * settle else phase * (1f - settle)
        }
        return if (progress < 0.5f) rise.at(progress * 2f) else 1f - fall.at(progress * 2f - 1f)
    }

    fun opacity(elapsed: Long, index: Int): Float = strengthAt(elapsed, index) * blur
    fun opacityForStrength(level: Float): Float = level * blur
    fun glyphScale(level: Float): Float = 1f + 0.1f * amount * level
    fun glyphShiftXEm(level: Float, index: Int, count: Int): Float = 0.03f * amount * level * (index - count / 2f)
    fun glyphShiftYEm(level: Float): Float = -0.025f * amount * level

    companion object {
        private val floatEaseOut = CubicCurve(0f, 0f, 0.58f, 1f)

        fun normalLiftDuration(durationMs: Long): Long = durationMs.coerceAtLeast(1_000L)

        fun normalLiftEm(elapsed: Long, durationMs: Long, retreatMs: Long? = null): Float {
            val duration = normalLiftDuration(durationMs)
            val local = if (retreatMs == null) elapsed else elapsed.coerceAtMost(duration) - retreatMs
            val phase = (local.toFloat() / duration).coerceIn(0f, 1f)
            return AMLL_WORD_LIFT_EM * floatEaseOut.at(phase)
        }

        private val rise = CubicCurve(0.2f, 0.4f, 0.58f, 1f)
        private val fall = CubicCurve(0.3f, 0f, 0.58f, 1f)

        fun appliesTo(text: String, durationMs: Long): Boolean {
            if (durationMs < 1000L) return false
            val word = text.trim()
            return word.length in 2..7 || word.isNotEmpty() && word.codePoints().allMatch {
                it in 0x0800..0x9FFC || Character.isIdeographic(it)
            }
        }

        private fun strength(ratio: Float) = if (ratio > 1f) sqrt(ratio) else ratio * ratio * ratio
    }

    internal class CubicCurve(x1: Float, y1: Float, x2: Float, y2: Float) {
        private val samples = FloatArray(129) { index ->
            val x = index / 128f
            if (index == 0 || index == 128) x else {
                var low = 0f
                var high = 1f
                repeat(15) {
                    val t = (low + high) / 2f
                    if (cubic(t, x1, x2) < x) low = t else high = t
                }
                cubic((high + low) / 2f, y1, y2)
            }
        }

        fun at(progress: Float): Float {
            val position = progress * 128f
            val i = position.toInt()
            val next = samples[(i + 1).coerceAtMost(samples.lastIndex)]
            return samples[i] + (position - i) * (next - samples[i])
        }

        private fun cubic(t: Float, first: Float, second: Float): Float {
            val u = 1f - t
            return 3f * u * t * (u * first + t * second) + t * t * t
        }
    }
}
