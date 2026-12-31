package shop.terramoor.github.io.systemui

import android.view.View

/** Retains the native slot's measured space and restores only visibility changed by TerraMoor. */
internal class NativeSlotVisibility(private val view: View) {
    private var hiddenByModule = false
    private var originalAlpha = 1f
    private var appliedAlpha: Float? = null

    fun reveal(fractionHidden: Float) {
        if (hiddenByModule && view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        hiddenByModule = false
        fadeOut(fractionHidden)
    }

    fun fadeOut(fraction: Float) {
        if (view.visibility != View.VISIBLE) {
            restoreAlpha()
            return
        }
        if (view.alpha != appliedAlpha) originalAlpha = view.alpha
        val alpha = originalAlpha * (1f - fraction)
        view.alpha = alpha
        appliedAlpha = alpha
    }

    fun hideThroughoutAnimation() {
        // A transitioning child can still be drawn after it becomes INVISIBLE.
        if (view.alpha != appliedAlpha) originalAlpha = view.alpha
        if (view.alpha != 0f) view.alpha = 0f
        appliedAlpha = 0f
        hide()
    }

    fun apply(hidden: Boolean) {
        restoreAlpha()
        if (!hidden) {
            restore()
        } else {
            hide()
        }
    }

    private fun hide() {
        if (view.visibility == View.VISIBLE) {
            view.visibility = View.INVISIBLE
            hiddenByModule = true
        } else if (view.visibility != View.INVISIBLE) {
            hiddenByModule = false
        }
    }

    fun restore() {
        restoreAlpha()
        if (hiddenByModule && view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        hiddenByModule = false
    }

    private fun restoreAlpha() {
        if (view.alpha == appliedAlpha) view.alpha = originalAlpha
        appliedAlpha = null
    }
}
