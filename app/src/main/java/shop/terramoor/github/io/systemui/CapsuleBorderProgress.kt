package shop.terramoor.github.io.systemui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.View
import shop.terramoor.github.io.lyrics.PlaybackClock
import shop.terramoor.github.io.settings.BorderProgressStart
import java.lang.reflect.Field
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colors the stroke pixels drawn by ColorOS' own GradientDrawable; the foreground is never replaced. */
internal class CapsuleBorderProgress(private val capsule: View) {
    var shadowTrackAlpha = 0f
        private set
    var shadowActiveAlpha = 1f
        private set
    private val strokeField: Field? = runCatching {
        GradientDrawable::class.java.getDeclaredField("mStrokePaint").apply { isAccessible = true }
    }.getOrNull()
    private val strokeWidthId = capsule.resources.getIdentifier(
        "capsule_stroke_width", "dimen", NativeContract.PLUGIN_PACKAGE,
    )
    private val shader = runCatching { RuntimeShader(SOURCE) }.getOrNull()
    private val hdrShader = runCatching { RuntimeShader(HDR_SOURCE) }.getOrNull()
    private var textureBitmap: Bitmap? = null
    private var textureShader: BitmapShader? = null
    private val textureMatrix = Matrix()
    private val textureCrop = Rect()
    private val emptyTexture = BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.WHITE)
    }, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

    fun strokePaint(drawable: GradientDrawable): Paint? =
        runCatching { strokeField?.get(drawable) }.getOrNull() as? Paint

    fun prepare(
        drawable: GradientDrawable, clock: PlaybackClock, hdrRatio: Float, windowHdrRatio: Float,
        brightness: Float, start: BorderProgressStart, tint: LyricInk?, keepNativeTrack: Boolean,
    ): (() -> Unit)? {
        val paint = strokePaint(drawable) ?: return null
        val effect = shader ?: return null
        val duration = clock.durationMs.takeIf { it > 0L } ?: return null
        val rect = drawable.bounds
        if (rect.isEmpty) return null
        if (strokeWidthId == 0) return null
        val nativeWidth = capsule.resources.getDimensionPixelSize(strokeWidthId)
        if (nativeWidth <= 0) return null
        val now = SystemClock.elapsedRealtime()
        val fraction = (clock.position(now).toDouble() / duration).coerceIn(0.0, 1.0).toFloat()
        val originalColor = paint.color
        val originalWidth = paint.strokeWidth
        val originalShader = paint.shader
        val forcedStroke = originalWidth <= 0f
        if (forcedStroke) drawable.setStroke(nativeWidth, originalColor)
        val half = nativeWidth / 2f
        val left = rect.left + half
        val top = rect.top + half
        val right = rect.right - half
        val bottom = rect.bottom - half
        if (right <= left || bottom <= top) {
            if (forcedStroke) drawable.setStroke(originalWidth.roundToInt(), originalColor)
            return null
        }
        val radius = (drawable.cornerRadius - half).coerceIn(0f, (bottom - top) / 2f)
        // Keep the native stroke shape; leave the unplayed interval transparent unless
        // the dark-background option explicitly retains the OEM color.
        val track = if (keepNativeTrack) originalColor else originalColor and 0x00FFFFFF
        // The live ColorOS stroke may already be white (#40FFFFFF). Mixing white into white
        // cannot change its brightness, so anchor the slider at the OEM's default gray (#959595).
        val baseColor = borderBrightnessBase(originalColor)
        val gradient = tint?.gradient
        val texture = tint?.texture?.takeUnless { it.isRecycled || capsule.width <= 0 || capsule.height <= 0 }
        val progress = if (tint != null) {
            (180 shl 24) or ((tint.progressAccent ?: gradient?.center ?: tint.first) and 0x00FFFFFF)
        } else brightenBorderColor(baseColor, brightness.coerceIn(0f, 1f), 180)
        val useHdr = windowHdrRatio > 1.001f && hdrShader != null
        val activeAlpha = (progress ushr 24) / 255f
        shadowTrackAlpha = (track ushr 24) / 255f
        shadowActiveAlpha = activeAlpha
        try {
            effect.setFloatUniform("bounds", left, top, right, bottom)
            effect.setFloatUniform("radius", radius)
            effect.setFloatUniform("fraction", fraction)
            effect.setFloatUniform("startOffset", if (start == BorderProgressStart.LEFT_CENTER) 0.25f else 0f)
            effect.setFloatUniform("activeAlpha", activeAlpha)
            effect.setFloatUniform("trackColor", components(track))
            effect.setFloatUniform("progressColor", components(progress))
            effect.setFloatUniform("tintGradient", if (gradient != null) 1f else 0f)
            effect.setFloatUniform("tintTexture", if (texture != null) 1f else 0f)
            if (texture != null) {
                if (textureBitmap !== texture) {
                    textureBitmap = texture
                    textureShader = BitmapShader(texture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
                val areaWidth = capsule.width.toFloat()
                val areaHeight = capsule.height.toFloat()
                artworkCrop(texture, areaWidth / areaHeight, textureCrop)
                val sx = areaWidth / textureCrop.width()
                val sy = areaHeight / textureCrop.height()
                textureMatrix.setScale(sx, sy)
                textureMatrix.postTranslate(-textureCrop.left * sx, -textureCrop.top * sy)
                textureShader!!.setLocalMatrix(textureMatrix)
            }
            effect.setInputShader("textureInk", if (texture != null) textureShader!! else emptyTexture)
            effect.setFloatUniform("tintGain", if (tint != null) 2f.pow((brightness.coerceIn(0f, 1f) - 0.65f) * 2f) else 1f)
            effect.setFloatUniform("tintStart", components(gradient?.start ?: progress))
            effect.setFloatUniform("tintCenter", components(gradient?.center ?: progress))
            effect.setFloatUniform("tintEnd", components(gradient?.end ?: progress))
            paint.color = Color.WHITE // Shader supplies alpha as well as RGB to the native stroke paint.
            paint.shader = if (useHdr) {
                val control = ((brightness.coerceIn(0.01f, 1f) - 0.01f) / 0.99f).pow(0.25f)
                val exposure = 1f + (hdrRatio.coerceIn(1f, 4f) - 1f) * control
                hdrShader.apply {
                    setInputShader("ink", effect)
                    // Compensate SDR stroke ink for the shared window's HDR headroom.
                    // Use the window's applied headroom, which can exceed the display's current SDR ratio.
                    setFloatUniform("sdrCorrection", windowHdrRatio.pow(-0.4f).coerceIn(0.8f, 1f))
                    setFloatUniform("exposure", exposure)
                    setFloatUniform("trackAlpha", (track ushr 24) / 255f)
                    setFloatUniform("activeAlpha", activeAlpha)
                }
            } else effect
        } catch (_: RuntimeException) {
            paint.shader = originalShader
            if (forcedStroke) drawable.setStroke(originalWidth.roundToInt(), originalColor)
            else paint.color = originalColor
            return null
        }
        if (clock.moving && fraction < 1f && capsule.isShown &&
            capsule.windowVisibility == View.VISIBLE) capsule.postInvalidateDelayed(100L)
        return {
            paint.shader = originalShader
            if (forcedStroke) drawable.setStroke(originalWidth.roundToInt(), originalColor)
            else paint.color = originalColor
        }
    }

    private fun components(color: Int) = floatArrayOf(
        ((color ushr 16) and 255) / 255f,
        ((color ushr 8) and 255) / 255f,
        (color and 255) / 255f,
        (color ushr 24) / 255f,
    )

    private fun borderBrightnessBase(color: Int): Int {
        val peak = maxOf((color ushr 16) and 255, (color ushr 8) and 255, color and 255)
        val scale = if (peak > 149) 149f / peak else 1f
        fun channel(shift: Int) = (((color ushr shift) and 255) * scale).roundToInt()
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun brightenBorderColor(color: Int, whiteMix: Float, alpha: Int): Int {
        fun channel(shift: Int): Int {
            val value = (color ushr shift) and 255
            return (value + (255 - value) * whiteMix).roundToInt()
        }
        return (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private companion object {
        const val SOURCE = """
            uniform float4 bounds;
            uniform float radius;
            uniform float fraction;
            uniform float startOffset;
            uniform float activeAlpha;
            uniform float4 trackColor;
            uniform float4 progressColor;
            uniform float tintGradient;
            uniform float tintTexture;
            uniform shader textureInk;
            uniform float tintGain;
            uniform float4 tintStart;
            uniform float4 tintCenter;
            uniform float4 tintEnd;

            half4 main(float2 p) {
                float l = bounds.x, t = bounds.y, r = bounds.z, b = bounds.w;
                float mid = (l + r) * 0.5;
                float rad = max(radius, 0.001);
                float topHalf = max(0.0, r - rad - mid);
                float horizontal = max(0.0, r - l - 2.0 * rad);
                float side = max(0.0, b - t - 2.0 * rad);
                float arc = 1.570796327 * rad;
                float total = 2.0 * horizontal + 2.0 * side + 4.0 * arc;
                float d;
                if (p.y <= t + rad) {
                    if (p.x > r - rad) {
                        float a = atan(p.y - (t + rad), p.x - (r - rad));
                        d = topHalf + rad * (a + 1.570796327);
                    } else if (p.x < l + rad) {
                        float a = atan(p.y - (t + rad), p.x - (l + rad));
                        if (a > 0.0) a -= 6.283185307;
                        d = topHalf + 3.0 * arc + 2.0 * side + horizontal + rad * (a + 3.141592654);
                    } else {
                        d = p.x >= mid ? p.x - mid : total - (mid - p.x);
                    }
                } else if (p.y >= b - rad) {
                    if (p.x > r - rad) {
                        float a = atan(p.y - (b - rad), p.x - (r - rad));
                        d = topHalf + arc + side + rad * a;
                    } else if (p.x < l + rad) {
                        float a = atan(p.y - (b - rad), p.x - (l + rad));
                        d = topHalf + 2.0 * arc + side + horizontal + rad * (a - 1.570796327);
                    } else {
                        d = topHalf + 2.0 * arc + side + (r - rad - p.x);
                    }
                } else {
                    d = p.x >= mid ? topHalf + arc + (p.y - t - rad)
                        : topHalf + 3.0 * arc + side + horizontal + (b - rad - p.y);
                }
                d += total * startOffset;
                if (d >= total) d -= total;
                float edge = max(1.5 / max(total, 1.0), 0.001);
                float played = fraction <= 0.0 ? 0.0 : fraction >= 1.0 ? 1.0
                    : 1.0 - smoothstep(fraction - edge, fraction + edge, d / max(total, 1.0));
                half4 active = half4(progressColor);
                if (tintTexture > 0.5) {
                    active.rgb = textureInk.eval(p).rgb;
                } else if (tintGradient > 0.5) {
                    // Match the lyric gradient's left-to-right direction, independent of progress start.
                    half phase = half(clamp((p.x - l) / max(r - l, 1.0), 0.0, 1.0));
                    active.rgb = phase < 0.5
                        ? mix(half3(tintStart.rgb), half3(tintCenter.rgb), phase * 2.0)
                        : mix(half3(tintCenter.rgb), half3(tintEnd.rgb), (phase - 0.5) * 2.0);
                }
                if (tintGain != 1.0) {
                    active.rgb = fromLinearSrgb(toLinearSrgb(active.rgb) * half(tintGain));
                }
                active.a = half(activeAlpha);
                half4 color = mix(half4(trackColor), active, half(played));
                return half4(color.rgb * color.a, color.a);
            }
        """

        const val HDR_SOURCE = """
            uniform shader ink;
            uniform float exposure;
            uniform float sdrCorrection;
            uniform float trackAlpha;
            uniform float activeAlpha;

            half4 main(float2 position) {
                half4 color = ink.eval(position);
                if (color.a <= 0.0) return color;
                half played = clamp((color.a - half(trackAlpha)) /
                    max(half(activeAlpha - trackAlpha), half(0.001)), half(0.0), half(1.0));
                half3 linear = toLinearSrgb(color.rgb / color.a);
                linear *= half(sdrCorrection) * mix(half(1.0), half(exposure), played);
                return half4(fromLinearSrgb(linear) * color.a, color.a);
            }
        """
    }
}
