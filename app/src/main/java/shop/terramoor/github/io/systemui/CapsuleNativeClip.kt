package shop.terramoor.github.io.systemui

import android.annotation.SuppressLint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import java.lang.reflect.Field
import java.lang.reflect.Method

/** Builds the capsule clip with the same ColorOS smooth-corner primitive as its native background. */
@SuppressLint("SoonBlockedPrivateApi") // Optional OEM smoothing; reflection failure uses the round-rect fallback.
internal class CapsuleNativeClip {
    private val gradientState = runCatching {
        GradientDrawable::class.java.getDeclaredField("mGradientState").apply { isAccessible = true }
    }.getOrNull()
    private val extension = runCatching {
        GradientDrawable::class.java.getDeclaredField("mGradientDrawableExt").apply { isAccessible = true }
    }.getOrNull()
    private val smooth16 = smoothMethod("addSmoothRoundRect16")
    private val smooth = smoothMethod("addSmoothRoundRect")
    private var stateClass: Class<*>? = null
    private var stateFields: Pair<Field, Field>? = null
    private var extensionClass: Class<*>? = null
    private var extensionMethods: Pair<Method?, Method?>? = null

    fun add(path: Path, bounds: RectF, drawable: GradientDrawable?, radiusInset: Float = 0f): Boolean {
        if (drawable == null || drawable.cornerRadii != null) return false
        val state = runCatching { gradientState?.get(drawable) }.getOrNull() ?: return false
        val ext = runCatching { extension?.get(drawable) }.getOrNull() ?: return false
        if (stateClass !== state.javaClass) {
            stateClass = state.javaClass
            stateFields = runCatching {
                state.javaClass.getDeclaredField("mSmoothType").apply { isAccessible = true } to
                    state.javaClass.getDeclaredField("mSmoothWeight").apply { isAccessible = true }
            }.getOrNull()
        }
        if (extensionClass !== ext.javaClass) {
            extensionClass = ext.javaClass
            extensionMethods = runCatching {
                ext.javaClass.getMethod("isG2SmoothType", Int::class.javaPrimitiveType)
            }.getOrNull() to runCatching {
                ext.javaClass.getMethod("isSmoothOn")
            }.getOrNull()
        }
        val fields = stateFields ?: return false
        val methods = extensionMethods ?: return false
        val type = runCatching { fields.first.getInt(state) }.getOrNull() ?: return false
        val weight = runCatching { fields.second.getFloat(state) }.getOrNull() ?: return false
        val method = when {
            runCatching { methods.first?.invoke(ext, type) == true }.getOrDefault(false) -> smooth16
            type == 0 && runCatching { methods.second?.invoke(ext) == true }.getOrDefault(false) -> smooth
            else -> null
        } ?: return false
        val radius = (drawable.cornerRadius - radiusInset).coerceIn(0f, bounds.height() / 2f)
        return runCatching {
            method.invoke(path, bounds.left, bounds.top, bounds.right, bounds.bottom,
                radius, radius, Path.Direction.CW, weight)
        }.isSuccess
    }

    private fun smoothMethod(name: String) = runCatching {
        Path::class.java.getMethod(name,
            Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
            Path.Direction::class.java, Float::class.javaPrimitiveType)
    }.getOrNull()
}
