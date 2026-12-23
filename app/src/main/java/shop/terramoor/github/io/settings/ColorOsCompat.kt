package shop.terramoor.github.io.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object ColorOsCompat {
    private const val LIVE_ALERTS_SETTINGS_ACTION = "oplus.fluid.seeding.settings.main"

    private val romVersion by lazy {
        sequenceOf("ro.build.version.oplusrom.display", "ro.build.version.oplusrom", "ro.build.version.opporom")
            .mapNotNull { readSystemProperty(it)?.let(::colorOsMajorVersion) }
            .firstOrNull() ?: Build.DISPLAY.orEmpty().takeIf {
                it.trimStart().startsWith("ColorOS", ignoreCase = true)
            }?.let(::colorOsMajorVersion)
    }

    val isColorOs15: Boolean get() = romVersion == 15
    val isColorOs16: Boolean get() = romVersion?.let { it == 16 } ?: (Build.VERSION.SDK_INT == 36)

    private fun readSystemProperty(key: String): String? = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Navigates directly to ColorOS 16's native Live Alerts settings screen where users can disable
     * the 5-minute automatic capsule-to-bubble collapse without hooking SystemUI.
     */
    suspend fun openLiveAlertsSettings(context: Context): Boolean {
        val directOpened = runCatching {
            context.startActivity(
                Intent(LIVE_ALERTS_SETTINGS_ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
        if (directOpened) return true

        val rootOpened = withContext(Dispatchers.IO) {
            runCatching {
                val proc = ProcessBuilder("su", "-c", "am start -a $LIVE_ALERTS_SETTINGS_ACTION")
                    .redirectErrorStream(true)
                    .start()
                proc.waitFor() == 0
            }.getOrDefault(false)
        }
        if (rootOpened) return true

        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        return false
    }
}

private val colorOsVersionPattern = Regex("^(?:ColorOS\\s*)?V?(\\d{1,2})(?=$|[.\\s_+-])", RegexOption.IGNORE_CASE)

internal fun colorOsMajorVersion(version: String): Int? =
    colorOsVersionPattern.find(version.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it >= 5 }

internal class ColorOs16DebugGesture {
    private var taps = 0
    private var lastTapMs = 0L

    fun tap(nowMs: Long): Boolean {
        if (nowMs - lastTapMs !in 0..1_000L) taps = 0
        lastTapMs = nowMs
        if (++taps < 5) return false
        taps = 0
        return true
    }
}
