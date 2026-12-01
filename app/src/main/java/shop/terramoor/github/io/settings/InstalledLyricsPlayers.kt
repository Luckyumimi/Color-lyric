package shop.terramoor.github.io.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object InstalledLyricsPlayers {
    class Snapshot(val labels: Map<String, String> = emptyMap(), val apiPlayers: Set<String> = emptySet()) {
        private data class Icon(val bitmap: Bitmap?)
        private val icons = LruCache<String, Icon>(96)

        fun cachedIcon(packageName: String): Bitmap? = icons.get(packageName)?.bitmap

        suspend fun icon(context: Context, packageName: String): Bitmap? {
            icons.get(packageName)?.let { return it.bitmap }
            return withContext(Dispatchers.IO) {
                val icon = runCatching {
                    context.packageManager.getApplicationIcon(packageName).toBitmap(80, 80)
                }.getOrNull()
                icons.put(packageName, Icon(icon))
                icon
            }
        }
    }

    private val invalidation = MutableStateFlow(0)
    val changes = invalidation.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val loadLock = Mutex()
    private var loadedRevision = -1
    private var registered = false

    private val snapshot = MutableStateFlow(Snapshot())
    val snapshots = snapshot.asStateFlow()

    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch { load(app) }
    }

    private suspend fun load(app: Context) = loadLock.withLock {
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                    invalidation.value++
                }
            }, filter, Context.RECEIVER_EXPORTED)
            registered = true
        }
        val revision = invalidation.value
        if (revision != loadedRevision) {
            snapshot.value = withContext(Dispatchers.IO) {
                val pm = app.packageManager
                val applications = pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
                Snapshot(applications.associate {
                    it.packageName to runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(it.packageName)
                }, applications.filter { it.metaData?.getBoolean("superlyricapi") == true }.mapTo(mutableSetOf()) { it.packageName })
            }
            loadedRevision = revision
        }
    }
}
