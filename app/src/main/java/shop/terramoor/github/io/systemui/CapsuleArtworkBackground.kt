package shop.terramoor.github.io.systemui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import shop.terramoor.github.io.settings.CapsuleSettings

/** Paints inside the caller's capsule clip, extending the blur into the OEM width overshoot. */
internal class CapsuleArtworkBackground {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val crop = Rect()
    private val edgeSource = Rect()
    private val edgeDestination = RectF()
    private val hdrInk = LyricHdrInk()
    private val matrix = Matrix()

    fun draw(canvas: Canvas, bitmap: Bitmap, layout: RectF, reveal: RectF, dimAlpha: Int, hdrRatio: Float = 1f) {
        artworkCrop(bitmap, layout.width() / layout.height(), crop)
        paint.alpha = CapsuleSettings.ARTWORK_BACKGROUND_ALPHA
        if (hdrRatio > 1f && canvas.isHardwareAccelerated) {
            val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val sx = layout.width() / crop.width()
            val sy = layout.height() / crop.height()
            matrix.setScale(sx, sy)
            matrix.postTranslate(layout.left - crop.left * sx, layout.top - crop.top * sy)
            shader.setLocalMatrix(matrix)
            paint.shader = hdrInk.apply(shader, hdrRatio, 0f, 0f, true)
            canvas.drawRect(reveal, paint)
            paint.shader = null
        } else {
            canvas.drawBitmap(bitmap, crop, layout, paint)
            if (reveal.left < layout.left) drawEdge(canvas, bitmap, crop.left, reveal.left, layout.left, layout)
            if (reveal.right > layout.right) drawEdge(canvas, bitmap, crop.right - 1, layout.right, reveal.right, layout)
        }
        paint.color = Color.argb(dimAlpha, 0, 0, 0)
        canvas.drawRect(reveal, paint)
    }

    private fun drawEdge(canvas: Canvas, bitmap: Bitmap, sourceX: Int, left: Float, right: Float, layout: RectF) {
        edgeSource.set(sourceX, crop.top, sourceX + 1, crop.bottom)
        edgeDestination.set(left, layout.top, right, layout.bottom)
        canvas.drawBitmap(bitmap, edgeSource, edgeDestination, paint)
    }
}
