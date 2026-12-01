package shop.terramoor.github.io.systemui

import kotlin.math.sqrt

/** Samples each grapheme's halo directly from the playback clock. */
internal class AmllWordGlow(durationMs: Long, finalWord: Boolean, characterCount: Int) {
    private val duration = durationMs.toFloat() * if (finalWord) 1.2f else 1f
    private val delay = duration / (2.5f * characterCount)
    private val blur = (strength(durationMs / 3000f) * if (finalWord) 0.75f else 0.5f).coerceAtMost(0.8f)
    val radiusEm = blur * 0.3f
    val endOffsetMs = kotlin.math.ceil(duration + delay * (characterCount - 1)).toLong()

    fun opacity(elapsed: Long, index: Int): Float {
        val progress = (elapsed - delay * index) / duration
        val level = when {
            progress <= 0f || progress >= 1f -> 0f
            progress < 0.5f -> rise.at(progress * 2f)
            else -> 1f - fall.at(progress * 2f - 1f)
        }
        return level * blur
    }

    companion object {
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

    private class CubicCurve(x1: Float, y1: Float, x2: Float, y2: Float) {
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
