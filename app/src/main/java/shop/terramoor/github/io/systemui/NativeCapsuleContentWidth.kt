package shop.terramoor.github.io.systemui

import android.view.View
import android.view.ViewGroup

/** Keeps the verified media page as wide as the capsule on the Seedling host. */
internal class NativeCapsuleContentWidth(private val target: NativeContract.Target) {
    private data class Original(val params: ViewGroup.LayoutParams, val width: Int, var applied: Int)
    private val originals = LinkedHashMap<View, Original>()

    fun apply(width: Int) {
        if (width <= 0) return
        val pages = ArrayList<View>()
        var page = target.waveform.parent as? ViewGroup
        while (page != null && page !== target.capsule) {
            if (target.isContentPage(page)) pages += page
            page = page.parent as? ViewGroup
        }
        if (page !== target.capsule) return
        var available = width - target.capsule.paddingLeft - target.capsule.paddingRight
        for (view in pages.asReversed()) {
            val params = view.layoutParams ?: continue
            val margins = params as? ViewGroup.MarginLayoutParams
            val requested = (available - (margins?.leftMargin ?: 0) - (margins?.rightMargin ?: 0)).coerceAtLeast(1)
            val previous = originals[view]
            if (previous == null || previous.params !== params || params.width != previous.applied) {
                originals[view] = Original(params, params.width, requested)
            } else previous.applied = requested
            if (params.width != requested) {
                params.width = requested
                view.layoutParams = params
            }
            available = requested - view.paddingLeft - view.paddingRight
        }
    }

    val isLayoutPending: Boolean
        get() = originals.any { (view, original) ->
            view.isAttachedToWindow && view.isShown && view.isLayoutRequested &&
                view.layoutParams === original.params && original.params.width == original.applied
        }

    fun restore() {
        originals.forEach { (view, original) ->
            if (view.layoutParams === original.params && original.params.width == original.applied) {
                original.params.width = original.width
                view.layoutParams = original.params
            }
        }
        originals.clear()
    }
}
