package shop.terramoor.github.io.systemui

import android.graphics.RuntimeShader
import android.graphics.Shader

/** Scales linear light while preserving the existing glyph tint, alpha and word-sweep mask. */
internal class LyricHdrInk {
    private val shader = runCatching { RuntimeShader(SOURCE) }.getOrNull()
    private var lastSource: Shader? = null
    private var lastRatio = 1f
    private var lastSweepStart = 0f
    private var lastSweepWidth = 0f

    fun apply(source: Shader, ratio: Float, sweepStart: Float, sweepWidth: Float, movingInk: Boolean): Shader {
        val target = shader ?: return source
        // RuntimeShader captures the native child, which changes when its local matrix moves.
        if (movingInk || source !== lastSource) target.setInputShader("ink", source)
        if (ratio != lastRatio) target.setFloatUniform("ratio", ratio)
        if (sweepStart != lastSweepStart || sweepWidth != lastSweepWidth) {
            target.setFloatUniform("sweep", sweepStart, sweepWidth)
        }
        lastSource = source
        lastRatio = ratio
        lastSweepStart = sweepStart
        lastSweepWidth = sweepWidth
        return target
    }

    private companion object {
        const val SOURCE = """
            uniform shader ink;
            uniform float ratio;
            uniform float2 sweep;

            half4 main(float2 position) {
                half4 color = ink.eval(position);
                if (color.a <= 0.0) return color;
                float amount = sweep.y > 0.0 ? 1.0 - smoothstep(sweep.x, sweep.x + sweep.y, position.x) : 1.0;
                half3 linear = toLinearSrgb(color.rgb / color.a);
                linear *= half(mix(1.0, ratio, amount));
                return half4(fromLinearSrgb(linear) * color.a, color.a);
            }
        """
    }
}
