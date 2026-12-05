package shop.terramoor.github.io.systemui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View

/** Draws outside the OEM foreground after its parent has drawn the capsule background. */
internal class CapsuleBorderShadow(private val capsule: View) : Drawable() {
    private val host = (capsule.parent as? View) ?: capsule.rootView
    private val nativeClip = CapsuleNativeClip()
    private val path = Path()
    private val shape = RectF()
    private val capsulePosition = IntArray(2)
    private val hostPosition = IntArray(2)
    private var foreground: GradientDrawable? = null
    private var stroke: Paint? = null
    private var nativeStrokeWidth = 0f
    private var viewportInset = 0f
    private var backdrop: Bitmap? = null
    private var backdropCanvas: Canvas? = null
    private var backdropShader: BitmapShader? = null
    private val composite = runCatching { RuntimeShader(COMPOSITE_SOURCE) }.getOrNull()

    fun attach() {
        host.overlay.add(this)
        setBounds(0, 0, host.width, host.height)
    }

    fun update(drawable: GradientDrawable, nativePaint: Paint, labels: CapsuleLabels,
        progressActive: Boolean, trackAlpha: Float, activeAlpha: Float) {
        if (nativePaint.strokeWidth <= 0f || !capsule.isShown ||
            (labels.hasInterludeViewport && !labels.hasCompactViewport)) {
            stroke = null
            invalidateSelf()
            return
        }
        foreground = drawable
        nativeStrokeWidth = nativePaint.strokeWidth
        viewportInset = if (labels.hasCompactViewport) {
            (capsule.width - labels.viewportWidth) / 2f
        } else 0f
        val width = capsule.width
        val height = capsule.height
        if (width <= 0 || height <= 0) return
        if (backdrop?.width != width || backdrop?.height != height) {
            backdrop?.recycle()
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            backdrop = image
            backdropCanvas = Canvas(image)
            backdropShader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val image = backdrop ?: return
        image.eraseColor(Color.TRANSPARENT)
        labels.drawBorderBackdrop(backdropCanvas ?: return)
        val backgroundInk = backdropShader ?: return
        val visualInk = composite?.let { effect ->
            runCatching {
                effect.setInputShader("backdrop", backgroundInk)
                effect.setInputShader("border", nativePaint.shader ?: backgroundInk)
                val color = nativePaint.color
                val alpha = (color ushr 24) / 255f
                effect.setFloatUniform("solid", ((color ushr 16) and 255) / 255f * alpha,
                    ((color ushr 8) and 255) / 255f * alpha, (color and 255) / 255f * alpha, alpha)
                effect.setFloatUniform("hasBorderShader", if (nativePaint.shader != null) 1f else 0f)
                effect.setFloatUniform("maskUnplayed", if (progressActive) 1f else 0f)
                effect.setFloatUniform("trackAlpha", trackAlpha)
                effect.setFloatUniform("activeAlpha", activeAlpha)
                effect.setFloatUniform("center", drawable.bounds.exactCenterX(), drawable.bounds.exactCenterY())
                effect.setFloatUniform("sampleInset", nativePaint.strokeWidth)
                effect
            }.getOrNull()
        }
        if (progressActive && visualInk == null) {
            stroke = null
            invalidateSelf()
            return
        }
        stroke = (stroke ?: Paint()).apply {
            set(nativePaint)
            // The outside half of this stroke is two thirds of the OEM stroke width.
            strokeWidth = nativePaint.strokeWidth * 4f / 3f
            shader = visualInk ?: nativePaint.shader
            alpha = if (visualInk != null) 191 else (nativePaint.alpha * 0.5f).toInt()
            style = Paint.Style.STROKE
        }
        invalidateSelf()
    }

    fun detach() {
        host.overlay.remove(this)
        foreground = null
        stroke = null
        backdrop?.recycle()
        backdrop = null
        backdropCanvas = null
        backdropShader = null
    }

    override fun draw(canvas: Canvas) {
        val drawable = foreground ?: return
        val paint = stroke ?: return
        if (!capsule.isShown) return
        val bounds = drawable.bounds
        if (bounds.isEmpty) return
        if (getBounds().width() != host.width || getBounds().height() != host.height) {
            setBounds(0, 0, host.width, host.height)
        }
        capsule.getLocationInWindow(capsulePosition)
        host.getLocationInWindow(hostPosition)
        val compact = viewportInset > 0f
        if (compact) {
            shape.set(viewportInset, 0f, capsule.width - viewportInset, capsule.height.toFloat())
        } else {
            shape.set(bounds)
        }
        val shift = nativeStrokeWidth / 4f
        shape.inset(shift, shift)
        if (shape.isEmpty) return
        path.rewind()
        val smooth = !compact && nativeClip.add(path, shape, drawable, shift)
        if (!smooth) {
            val radius = ((if (compact) capsule.height / 2f else drawable.cornerRadius) - shift)
                .coerceIn(0f, shape.height() / 2f)
            path.addRoundRect(shape, radius, radius, Path.Direction.CW)
        }
        val save = canvas.save()
        try {
            canvas.translate((capsulePosition[0] - hostPosition[0]).toFloat(),
                (capsulePosition[1] - hostPosition[1]).toFloat())
            canvas.clipOutPath(path)
            canvas.drawPath(path, paint)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val COMPOSITE_SOURCE = """
            uniform shader border;
            uniform shader backdrop;
            uniform half4 solid;
            uniform float hasBorderShader;
            uniform float maskUnplayed;
            uniform float trackAlpha;
            uniform float activeAlpha;
            uniform float2 center;
            uniform float sampleInset;

            half4 main(float2 p) {
                half4 ink = hasBorderShader > 0.5 ? border.eval(p) : solid;
                float2 inward = normalize(center - p);
                half4 base = backdrop.eval(p + inward * sampleInset);
                half3 rgb = ink.rgb + base.rgb * (1.0 - ink.a);
                half visible = maskUnplayed > 0.5
                    ? clamp((ink.a - half(trackAlpha)) /
                        max(half(activeAlpha - trackAlpha), half(0.001)), half(0.0), half(1.0))
                    : half(1.0);
                return half4(rgb * visible, visible);
            }
        """
    }
}
