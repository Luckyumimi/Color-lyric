package shop.terramoor.github.io.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object InstalledLyricsPlayers {
    data class Snapshot(val labels: Map<String, String> = emptyMap(), val apiPlayers: Set<String> = emptySet())

    private val invalidation = MutableStateFlow(0)
    val changes = invalidation.asStateFlow()
    private val loadLock = Mutex()
    private var loadedRevision = -1
    private var registered = false

    @Volatile
    var snapshot = Snapshot()
        private set

    suspend fun load(context: Context): Snapshot = loadLock.withLock {
        val app = context.applicationContext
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
            snapshot = withContext(Dispatchers.IO) {
                val pm = app.packageManager
                val applications = pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
                Snapshot(applications.associate {
                    it.packageName to runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(it.packageName)
                }, applications.filter { it.metaData?.getBoolean("superlyricapi") == true }.mapTo(mutableSetOf()) { it.packageName })
            }
            loadedRevision = revision
        }
        snapshot
    }
}
