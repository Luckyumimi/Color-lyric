package shop.terramoor.github.io.lyrics

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Handler
import android.os.Process
import android.os.SystemClock
import android.util.Log

/** The media-session owner announces its live mode to the capsule, including after either process starts. */
internal object CapsuleLyricModeSync {
    private const val REQUEST = "shop.terramoor.github.io.action.REQUEST_CAPSULE_LYRIC_MODE"
    private const val UPDATE = "shop.terramoor.github.io.action.CAPSULE_LYRIC_MODE"
    private const val SYSTEM_UI = "com.android.systemui"
    private const val ONLY_SUPER_LYRIC = "super_lyric_only"
    private const val SEARCHED_PACKAGES = "searched_packages"
    private const val SENT_AT = "sent_at"

    /**
     * [searchedPackages] are the players the built-in online search looks up. Null when unknown (an older
     * sender) or when lyrics can also come from another source, which makes the list meaningless.
     */
    data class State(val superLyricOnly: Boolean, val searchedPackages: Set<String>?)

    fun registerSystem(context: Context, current: () -> State) = withSystemIdentity {
        registerSystemReceiver(context, current)
    }

    private fun registerSystemReceiver(context: Context, current: () -> State): BroadcastReceiver {
        val systemUiUid = context.packageManager.getPackageUid(SYSTEM_UI, 0)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == REQUEST && sentFromUid == systemUiUid && sentFromPackage == SYSTEM_UI) {
                    // Runs in system_server: an escaping exception would soft-reboot the phone.
                    runCatching { publish(context, current) }
                        .onFailure { Log.w("ColorLyricRelay", "Could not publish capsule lyric mode", it) }
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(REQUEST), "android.permission.STATUS_BAR_SERVICE", null,
            Context.RECEIVER_EXPORTED)
        publish(context, current)
        return receiver
    }

    fun registerSystemUi(context: Context, handler: Handler, apply: (State) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            private var lastUpdate = 0L

            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != UPDATE || sentFromUid != Process.SYSTEM_UID) return
                val sentAt = intent.getLongExtra(SENT_AT, 0L)
                if (sentAt <= lastUpdate || !intent.hasExtra(ONLY_SUPER_LYRIC)) return
                lastUpdate = sentAt
                apply(State(intent.getBooleanExtra(ONLY_SUPER_LYRIC, false),
                    intent.getStringArrayExtra(SEARCHED_PACKAGES)?.toSet()))
            }
        }
        context.registerReceiver(receiver, IntentFilter(UPDATE), "android.permission.MANAGE_USERS", handler,
            Context.RECEIVER_EXPORTED)
        try {
            send(context, Intent(REQUEST).setPackage("android"))
        } catch (failure: Exception) {
            context.unregisterReceiver(receiver)
            throw failure
        }
    }

    fun publish(context: Context, current: () -> State) = withSystemIdentity {
        // Stamp before reading, so a publish that read older state never outranks a newer one.
        val sentAt = SystemClock.elapsedRealtimeNanos()
        val state = current()
        val intent = Intent(UPDATE).setPackage(SYSTEM_UI)
            .putExtra(ONLY_SUPER_LYRIC, state.superLyricOnly)
            .putExtra(SENT_AT, sentAt)
        state.searchedPackages?.let { intent.putExtra(SEARCHED_PACKAGES, it.toTypedArray()) }
        send(context, intent)
    }

    private inline fun <T> withSystemIdentity(action: () -> T): T {
        val identity = Binder.clearCallingIdentity()
        try {
            return action()
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun send(context: Context, intent: Intent) {
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
        context.sendBroadcast(intent, null, options)
    }
}
