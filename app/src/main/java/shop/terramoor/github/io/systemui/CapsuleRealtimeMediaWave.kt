package shop.terramoor.github.io.systemui

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import shop.terramoor.github.io.diagnostics.DiagnosticLog
import kotlin.math.ceil
import kotlin.math.sqrt

/** Samples the verified player's audio session and keeps the native bars on capture failure. */
internal class CapsuleRealtimeMediaWave(
    context: Context,
    private val main: Handler,
    private val onLevels: (FloatArray?) -> Unit,
    private val diagnostics: DiagnosticLog,
) : AutoCloseable {
    private val appContext = context.applicationContext ?: context
    private val audio = appContext.getSystemService(AudioManager::class.java)
    private val power = appContext.getSystemService(PowerManager::class.java)
    private val keyguard = appContext.getSystemService(KeyguardManager::class.java)
    private val playerState by lazy { AudioPlaybackConfiguration::class.java.getMethod("getPlayerState") }
    private val clientUid by lazy { AudioPlaybackConfiguration::class.java.getMethod("getClientUid") }
    private val sessionId by lazy { AudioPlaybackConfiguration::class.java.getMethod("getSessionId") }
    private val deviceIds by lazy {
        runCatching {
            AudioPlaybackConfiguration::class.java.getDeclaredField("mDeviceIds").apply { isAccessible = true }
        }.getOrNull()
    }

    private data class Request(val owner: String?, val enabled: Boolean, val playing: Boolean, val visible: Boolean) {
        fun canDraw() = enabled && playing && visible && owner != null
    }

    private class Capture(val id: Int, val visualizer: Visualizer, val samplingRate: Int, var delay: Int) {
        val fft = ByteArray(CAPTURE_SIZE)
        var lastSuccessfulRead = 0L
        var reportedCaptureFrame = false
        var pollingFailed = false
    }

    @Volatile private var request = Request(null, false, false, false)
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var closed = false

    // Worker-owned audio state. Changes to the native view never attach or detach an effect.
    private var appliedRequest = request
    private val uidCache = HashMap<String, Int>()
    private var playbackRegistered = false
    private var screenRegistered = false
    private var screenOff = false
    private var attemptedSession: Int? = null
    private var capture: Capture? = null
    private var canPoll = false

    // Main-thread drawing state.
    private val lastDrawn = FloatArray(BAR_COUNT)
    private var targetLevels = FloatArray(BAR_COUNT)
    private var previousAnimationFrame = 0L
    private var animationPosted = false

    private val animationFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            animationPosted = false
            if (!request.canDraw()) return
            val elapsedMs = ((frameTimeNanos - previousAnimationFrame) / 1_000_000f).coerceIn(0f, 50f)
            previousAnimationFrame = frameTimeNanos
            var moving = false
            for (index in lastDrawn.indices) {
                val current = lastDrawn[index]
                val target = targetLevels[index]
                val duration = if (target > current) ATTACK_MS else RELEASE_MS
                val next = target + (current - target) * kotlin.math.exp(-elapsedMs / duration)
                if (kotlin.math.abs(target - next) < 0.003f) {
                    lastDrawn[index] = target
                } else {
                    lastDrawn[index] = next
                    moving = true
                }
            }
            onLevels(lastDrawn.copyOf())
            if (moving) {
                animationPosted = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOff = intent.action == Intent.ACTION_SCREEN_OFF
            applyRequest(refreshPlayback = true)
        }
    }

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configurations: MutableList<AudioPlaybackConfiguration>?) {
            applyRequest(refreshPlayback = true)
        }
    }

    private val updateRequest = Runnable { applyRequest(refreshPlayback = false) }
    private val readFft = Runnable { readFrame() }
    private var pendingDelivery: Runnable? = null

    fun update(packageName: String?, enabled: Boolean, playing: Boolean, visible: Boolean) {
        if (closed) return
        val next = Request(packageName?.takeIf(String::isNotBlank), enabled, playing, visible)
        if (request == next) return
        request = next
        clearDrawing()
        val handler = worker ?: if (enabled && next.owner != null) startWorker() else return
        handler.removeCallbacks(updateRequest)
        handler.post(updateRequest)
    }

    private fun startWorker(): Handler {
        val thread = HandlerThread("ColorLyricWave", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        workerThread = thread
        return Handler(thread.looper).also { worker = it }
    }

    private fun applyRequest(refreshPlayback: Boolean) {
        val next = request
        val previous = appliedRequest
        appliedRequest = next
        if (next.owner != previous.owner || next.enabled != previous.enabled) {
            stopCapture()
            attemptedSession = null
        }
        if (!next.enabled || next.owner == null) {
            unregisterObservers()
            return
        }
        if (!registerObservers()) return
        if (refreshPlayback || next.owner != previous.owner || next.enabled != previous.enabled ||
            next.playing != previous.playing) {
            reconcilePlayback(next)
        }
        // A display transition only changes when FFT data is read and rendered.
        if (next !== previous) {
            cancelReads()
            if (next.canDraw()) capture?.lastSuccessfulRead = SystemClock.elapsedRealtime()
        }
        scheduleRead()
    }

    private fun registerObservers(): Boolean {
        val manager = audio ?: return false
        val handler = worker ?: return false
        if (!playbackRegistered) {
            playbackRegistered = runCatching {
                manager.registerAudioPlaybackCallback(playbackCallback, handler)
                true
            }.getOrElse {
                diagnostics.failure("Register media waveform playback observer", it)
                false
            }
        }
        if (!screenRegistered) {
            screenRegistered = runCatching {
                appContext.registerReceiver(screenReceiver, IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }, null, handler, Context.RECEIVER_NOT_EXPORTED)
                true
            }.getOrElse {
                diagnostics.failure("Register media waveform screen observer", it)
                false
            }
        }
        return playbackRegistered && screenRegistered
    }

    private fun reconcilePlayback(next: Request) {
        if (screenOff || power?.isInteractive != true || keyguard?.isKeyguardLocked == true) {
            stopCapture()
            attemptedSession = null
            return
        }
        val owner = next.owner ?: return
        val uid = runCatching { uidCache.getOrPut(owner) {
            appContext.packageManager.getApplicationInfo(owner, 0).uid
        } }.getOrElse {
            diagnostics.failure("Resolve media waveform player", it)
            stopCapture()
            return
        }
        val configs = runCatching { audio?.activePlaybackConfigurations.orEmpty() }.getOrElse {
            diagnostics.failure("Read media waveform playback sessions", it)
            // Keep the effect attached when the playback service has temporarily failed.
            suspendReads()
            return
        }
        val players = configs.mapNotNull { config ->
            runCatching {
                if (clientUid.invoke(config) != uid || config.audioAttributes.usage != AudioAttributes.USAGE_MEDIA ||
                    config.audioAttributes.allowedCapturePolicy == AudioAttributes.ALLOW_CAPTURE_BY_NONE) return@runCatching null
                val state = (playerState.invoke(config) as Number).toInt()
                val id = (sessionId.invoke(config) as Number).toInt()
                if (id > 0 && (state == PLAYER_STATE_STARTED || state == PLAYER_STATE_PAUSED)) {
                    Player(id, state, config)
                } else null
            }.getOrNull()
        }
        if (capture != null && players.none { it.id == capture?.id }) stopCapture()

        val selected = players.singleOrNull { it.state == PLAYER_STATE_STARTED }
        if (!next.playing || selected == null) {
            suspendReads()
            return
        }
        if (capture?.id != selected.id && attemptedSession != selected.id) {
            stopCapture()
            attemptedSession = selected.id
            startCapture(selected)
        }
        val source = capture?.takeIf { it.id == selected.id }
        if (source == null) {
            suspendReads()
        } else {
            source.delay = outputDelay(selected.config)
            if (!canPoll) source.lastSuccessfulRead = SystemClock.elapsedRealtime()
            canPoll = true
        }
    }

    private data class Player(val id: Int, val state: Int, val config: AudioPlaybackConfiguration)

    private fun startCapture(player: Player) {
        var opening: Visualizer? = null
        try {
            val created = Visualizer(player.id).also { opening = it }
            val range = Visualizer.getCaptureSizeRange()
            check(CAPTURE_SIZE in range[0]..range[1]) { "Required FFT capture size is unavailable" }
            check(created.setCaptureSize(CAPTURE_SIZE) == Visualizer.SUCCESS) { "Unsupported FFT capture size" }
            val rate = created.samplingRate
            check(rate > 0) { "Visualizer sampling rate is unavailable" }
            check(created.setEnabled(true) == Visualizer.SUCCESS) { "Visualizer could not start" }
            capture = Capture(player.id, created, rate, 0)
        } catch (failure: RuntimeException) {
            runCatching { opening?.release() }
            diagnostics.failure("Start media waveform capture", failure)
            diagnostics.note("播放器音频采样无法启动，已恢复系统律动")
        }
    }

    private fun scheduleRead() {
        val handler = worker ?: return
        if (request === appliedRequest && request.canDraw() && canPoll && capture?.pollingFailed == false &&
            !handler.hasCallbacks(readFft)) {
            handler.postDelayed(readFft, CAPTURE_INTERVAL_MS)
        }
    }

    private fun readFrame() {
        val source = capture ?: return
        val current = appliedRequest
        if (request !== current || !current.canDraw() || !canPoll || source.pollingFailed) return
        val success = runCatching { source.visualizer.getFft(source.fft) == Visualizer.SUCCESS }.getOrDefault(false)
        val now = SystemClock.elapsedRealtime()
        if (success) {
            source.lastSuccessfulRead = now
            val levels = calculate(source.fft, source.samplingRate)
            if (!source.reportedCaptureFrame && levels.any { it > 0f }) {
                source.reportedCaptureFrame = true
                Log.i(TAG, "Realtime media waveform received a nonzero FFT frame")
            }
            val deliver = Runnable {
                pendingDelivery = null
                main.post {
                    if (request === current) publish(levels)
                }
            }
            if (source.delay == 0) deliver.run() else {
                pendingDelivery?.let { worker?.removeCallbacks(it) }
                pendingDelivery = deliver
                worker?.postDelayed(deliver, source.delay.toLong())
            }
        } else if (now - source.lastSuccessfulRead > FRAME_TIMEOUT_MS) {
            // Recreating an insert effect during playback can disrupt audio output.
            source.pollingFailed = true
            suspendReads()
            diagnostics.note("音频采样中断，已恢复系统律动")
        }
        scheduleRead()
    }

    private fun publish(levels: FloatArray) {
        targetLevels = levels
        if (!animationPosted) {
            previousAnimationFrame = System.nanoTime()
            animationPosted = true
            Choreographer.getInstance().postFrameCallback(animationFrame)
        }
    }

    private fun calculate(fft: ByteArray, samplingRateMilliHz: Int): FloatArray {
        val nyquist = samplingRateMilliHz / 2000.0
        val boundaries = IntArray(BAND_EDGES.size) { edge ->
            ceil(BAND_EDGES[edge] / (nyquist / (CAPTURE_SIZE / 2.0))).toInt()
                .coerceIn(1, CAPTURE_SIZE / 2)
        }
        return FloatArray(BAR_COUNT) { band ->
            var power = 0.0
            for (bin in boundaries[band] until boundaries[band + 1]) {
                val real = fft[bin * 2].toInt()
                val imaginary = fft[bin * 2 + 1].toInt()
                val binPower = real * real + imaginary * imaginary
                if (binPower > 2) power += binPower
            }
            val amplitude = sqrt(power) / 128.0
            val energy = ((amplitude - 0.015).coerceAtLeast(0.0) / 0.985).coerceIn(0.0, 1.0)
            (energy / (0.4 + 0.6 * energy)).toFloat()
        }
    }

    private fun outputDelay(config: AudioPlaybackConfiguration): Int {
        val ids = runCatching { deviceIds?.get(config) as? IntArray }.getOrNull() ?: return 0
        val outputs = runCatching { audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty() }.getOrDefault(emptyArray())
        return if (ids.any { id -> outputs.any { it.id == id && it.type in BLUETOOTH_OUTPUTS } }) BLUETOOTH_DELAY_MS else 0
    }

    private fun cancelReads() {
        worker?.removeCallbacks(readFft)
        pendingDelivery?.let { worker?.removeCallbacks(it) }
        pendingDelivery = null
    }

    private fun suspendReads() {
        if (!canPoll) return
        canPoll = false
        cancelReads()
        val current = appliedRequest
        main.post {
            if (request === current) clearDrawing()
        }
    }

    private fun stopCapture() {
        suspendReads()
        val previous = capture ?: return
        capture = null
        runCatching { previous.visualizer.release() }
    }

    private fun unregisterObservers() {
        if (playbackRegistered) runCatching { audio?.unregisterAudioPlaybackCallback(playbackCallback) }
        playbackRegistered = false
        if (screenRegistered) runCatching { appContext.unregisterReceiver(screenReceiver) }
        screenRegistered = false
        screenOff = false
    }

    private fun clearDrawing() {
        if (animationPosted) Choreographer.getInstance().removeFrameCallback(animationFrame)
        animationPosted = false
        lastDrawn.fill(0f)
        onLevels(null)
    }

    override fun close() {
        if (closed) return
        update(null, false, false, false)
        closed = true
        val thread = workerThread ?: return
        worker?.post { thread.quitSafely() }
    }

    private companion object {
        const val PLAYER_STATE_STARTED = 2
        const val PLAYER_STATE_PAUSED = 3
        const val CAPTURE_SIZE = 1024
        const val CAPTURE_INTERVAL_MS = 80L
        const val ATTACK_MS = 45f
        const val RELEASE_MS = 105f
        const val BLUETOOTH_DELAY_MS = 60
        const val FRAME_TIMEOUT_MS = 750L
        const val BAR_COUNT = 6
        val BAND_EDGES = intArrayOf(40, 125, 315, 800, 2_000, 5_000, 16_000)
        val BLUETOOTH_OUTPUTS = setOf(
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
