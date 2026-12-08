package shop.terramoor.github.io.systemui

import android.graphics.Rect
import android.view.View
import kotlin.math.roundToInt

internal fun View.topDisplayCutout(): Rect? = display?.cutout?.boundingRectTop?.takeUnless { it.isEmpty }
    ?: rootWindowInsets?.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }

internal fun capsuleCloseOffset(anchorX: Float, nativeCenterX: Float, parentScale: Float): Int =
    ((anchorX - nativeCenterX) / parentScale).roundToInt()

internal fun View.horizontalScreenScale(): Float? {
    var view: View? = this
    var scale = 1f
    while (view != null) {
        if (view.rotation != 0f || view.rotationX != 0f || view.rotationY != 0f) return null
        scale *= view.scaleX
        view = view.parent as? View
    }
    return scale.takeIf { it.isFinite() && it > 0f }
}
