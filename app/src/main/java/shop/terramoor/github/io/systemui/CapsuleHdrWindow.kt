package shop.terramoor.github.io.systemui

import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager

/** Requests HDR on the attached capsule's window while it owns visible lyric content. */
internal class CapsuleHdrWindow(private val capsule: View) : View.OnAttachStateChangeListener {
    private data class Mode(val color: Int, val headroom: Float)
    private data class Lease(val root: Any, val original: Mode, val applied: Mode)

    private var requestedRatio = 1f
    private var observer: ViewTreeObserver? = null
    private var lease: Lease? = null
    private var failedRoot: Any? = null
    private var pending = false
    private val sync = Runnable {
        pending = false
        updateWindow()
    }
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        val root = capsule.rootView.parent
        val current = lease
        val api = access
        if (!pending && api != null) {
            val needsUpdate = if (shouldRequest() && root != null && root !== failedRoot) {
                current?.root !== root || api.read(root) != current.applied
            } else {
                current != null
            }
            if (needsUpdate) scheduleUpdate()
        }
        true
    }

    fun setRequestedRatio(ratio: Float) {
        if (requestedRatio == ratio) return
        val wasEnabled = requestedRatio > 1f
        requestedRatio = ratio
        if (ratio > 1f) {
            if (wasEnabled) {
                if (observer != null) scheduleUpdate()
            } else {
                capsule.addOnAttachStateChangeListener(this)
                if (capsule.isAttachedToWindow) watch()
            }
        } else {
            capsule.removeOnAttachStateChangeListener(this)
            stopWatching()
        }
    }

    fun highlightRatio(): Float {
        val headroom = windowHeadroom()
        return capsule.display?.hdrSdrRatio?.takeIf { it.isFinite() }?.coerceIn(1f, headroom) ?: 1f
    }

    fun windowHeadroom(): Float {
        val current = lease ?: return 1f
        if (current.root !== capsule.rootView.parent || !shouldRequest()) return 1f
        return minOf(requestedRatio, current.applied.headroom.takeIf { it > 0f } ?: requestedRatio)
    }

    override fun onViewAttachedToWindow(view: View) = watch()
    override fun onViewDetachedFromWindow(view: View) = stopWatching()

    private fun watch() {
        if (observer != null) return
        observer = capsule.viewTreeObserver.also { it.addOnPreDrawListener(preDraw) }
        scheduleUpdate()
    }

    private fun stopWatching() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observer = null
        capsule.removeCallbacks(sync)
        pending = false
        restore()
        failedRoot = null
    }

    private fun scheduleUpdate() {
        if (pending) return
        pending = true
        capsule.post(sync)
    }

    private fun shouldRequest(): Boolean {
        if (requestedRatio <= 1f || !capsule.isAttachedToWindow || !capsule.isShown ||
            capsule.windowVisibility != View.VISIBLE || !capsule.isHardwareAccelerated ||
            !capsule.resources.configuration.isScreenWideColorGamut) return false
        val display = capsule.display ?: return false
        return display.isHdr && display.isWideColorGamut && display.isHdrSdrRatioAvailable
    }

    private fun updateWindow() {
        val api = access ?: return
        val view = capsule.rootView
        val root = view.parent
        if (!shouldRequest() || root == null) {
            restore()
            return
        }
        if (lease?.root !== root) restore()
        if (failedRoot === root) return
        if (!api.owns(root, view)) {
            failedRoot = root
            return
        }
        val previous = api.read(root)
        if (previous == null) {
            failedRoot = root
            return
        }
        // Keep the original mode across slider changes, unless the OEM changed the attributes.
        val original = lease?.takeIf { it.applied == previous }?.original ?: previous
        val desired = if (original.color == ActivityInfo.COLOR_MODE_HDR &&
            (original.headroom == 0f || original.headroom >= requestedRatio)
        ) original else Mode(ActivityInfo.COLOR_MODE_HDR, requestedRatio)
        if (previous == desired || api.write(root, desired) && api.read(root) == desired) {
            lease = Lease(root, original, desired)
        } else {
            restore()
            failedRoot = root
        }
        capsule.invalidate()
    }

    private fun restore() {
        val old = lease ?: return
        lease = null
        val api = access ?: return
        if (old.original != old.applied && api.read(old.root) == old.applied) api.write(old.root, old.original)
        capsule.invalidate()
    }

    private class WindowAccess(rootType: Class<*>) {
        private val attributes = rootType.getDeclaredField("mWindowAttributes").apply { isAccessible = true }
        private val getView = rootType.getDeclaredMethod("getView").apply { isAccessible = true }
        private val setLayoutParams = rootType.getDeclaredMethod(
            "setLayoutParams", WindowManager.LayoutParams::class.java, Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        private val getHeadroom = WindowManager.LayoutParams::class.java.getMethod("getDesiredHdrHeadroom")
        private val setHeadroom = WindowManager.LayoutParams::class.java.getMethod(
            "setDesiredHdrHeadroom", Float::class.javaPrimitiveType,
        )

        fun owns(root: Any, view: View) = runCatching { getView.invoke(root) === view }.getOrDefault(false)

        fun read(root: Any?): Mode? = runCatching {
            val params = attributes.get(root) as WindowManager.LayoutParams
            Mode(params.colorMode, getHeadroom.invoke(params) as Float)
        }.getOrNull()

        fun write(root: Any, mode: Mode): Boolean = runCatching {
            val current = attributes.get(root) as WindowManager.LayoutParams
            val next = WindowManager.LayoutParams().apply {
                copyFrom(current)
                colorMode = mode.color
                setHeadroom.invoke(this, mode.headroom)
            }
            setLayoutParams.invoke(root, next, false)
        }.isSuccess
    }

    private companion object {
        val access by lazy { runCatching { WindowAccess(Class.forName("android.view.ViewRootImpl")) }.getOrNull() }
    }
}
