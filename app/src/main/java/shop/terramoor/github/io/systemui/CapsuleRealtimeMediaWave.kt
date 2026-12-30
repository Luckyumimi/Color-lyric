package shop.terramoor.github.io.systemui

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import shop.terramoor.github.io.diagnostics.DiagnosticLog
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Captures only the selected player's permitted audio session.
 *
 * The capture lifecycle is independent from capsule visibility and screen state: one Visualizer
 * stays attached to the playing session, and show/hide transitions and lock/unlock only gate frame
 * delivery. Attaching or detaching the audio effect on those transitions could briefly stall the
 * player's audio. All audio framework calls run on a dedicated looper instead of the SystemUI
 * main thread.
 */
internal class CapsuleRealtimeMediaWave(
    context: android.content.Context,
    private val main: Handler,
    private val onLevels: (FloatArray?) -> Unit,
    private val diagnostics: DiagnosticLog,
) : AutoCloseable {
    // An OEM plugin context can return null for applicationContext.
    private val appContext = context.applicationContext ?: context
    private val audio = appContext.getSystemService(AudioManager::class.java)
    private val playerState by lazy { AudioPlaybackConfiguration::class.java.getMethod("getPlayerState") }
    private val clientUid by lazy { AudioPlaybackConfiguration::class.java.getMethod("getClientUid") }
    private val sessionId by lazy { AudioPlaybackConfiguration::class.java.getMethod("getSessionId") }
    private val deviceIds = runCatching {
        AudioPlaybackConfiguration::class.java.getDeclaredField("mDeviceIds").apply { isAccessible = true }
    }.getOrNull()

    private val worker = HandlerThread("CapsuleRealtimeWave", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val workerHandler = Handler(worker.looper)

    // Desired state is written on the caller (main) thread and read on the worker.
    @Volatile private var desiredPackage: String? = null
    @Volatile private var desiredEnabled = false
    @Volatile private var desiredPlaying = false
    @Volatile private var desiredVisible = false
    @Volatile private var deliverVisible = false
    @Volatile private var closed = false
    @Volatile private var capturing = false
    @Volatile private var generation = 0
    @Volatile private var lastFrameAt = 0L

    // Worker-only state.
    private val uidCache = HashMap<String, Int>()
    private var registered = false
    private var visualizer: Visualizer? = null
    private var visualizerSession = -1
    private var captureSize = 0
    private var captureDelayMs = 0
    private var restartAttempts = 0
    private var suppressed = false
    private var reportedCaptureFrame = false
    private var signalSeen = false
    private var captureStartedAt = 0L

    // Main-thread animation and delivery state.
    private val lastDrawn = FloatArray(BAR_COUNT)
    private var targetLevels = FloatArray(BAR_COUNT)
    private var previousAnimationFrame = 0L
    private var animationPosted = false
    private var pendingDelivery: Runnable? = null

    private val animationFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            animationPosted = false
            if (!capturing || !deliverVisible) return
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

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configurations: MutableList<AudioPlaybackConfiguration>?) {
            scheduleReconcile(resetRetries = false)
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (closed || visualizer == null) return
            val now = SystemClock.elapsedRealtime()
            if (!signalSeen && now - captureStartedAt >= SIGNAL_GRACE_MS) {
                releaseVisualizer("未获取到有效音频数据，已切换内置律动")
                suppressed = true
                return
            }
            if (now - lastFrameAt > FRAME_TIMEOUT_MS) {
                if (restartAttempts >= MAX_RESTART_ATTEMPTS) {
                    releaseVisualizer("音频采样中断，已切换内置律动")
                    suppressed = true
                    return
                }
                restartAttempts++
                releaseVisualizer(null)
                workerHandler.postDelayed(reconcile, RETRY_DELAY_MS)
            } else {
                scheduleWatchdog()
            }
        }
    }

    private val reconcile = Runnable { reconcileNow() }

    fun update(packageName: String?, enabled: Boolean, playing: Boolean, visible: Boolean) {
        if (closed) return
        val nextPackage = packageName?.takeIf(String::isNotBlank)
        val stateChanged = desiredPackage != nextPackage || desiredEnabled != enabled ||
            desiredPlaying != playing
        val visibleChanged = desiredVisible != visible
        if (!stateChanged && !visibleChanged) return
        desiredPackage = nextPackage
        desiredEnabled = enabled
        desiredPlaying = playing
        desiredVisible = visible
        val deliver = enabled && playing && visible
        if (deliver != deliverVisible) {
            deliverVisible = deliver
            if (!deliver) clearDelivery()
        }
        // Show/hide transitions only gate frame delivery; they must not restart the capture.
        if (stateChanged) scheduleReconcile(resetRetries = true)
    }

    private fun scheduleReconcile(resetRetries: Boolean) {
        if (closed) return
        workerHandler.removeCallbacks(reconcile)
        workerHandler.post {
            if (resetRetries) {
                restartAttempts = 0
                suppressed = false
            }
            reconcileNow()
        }
    }

    private fun reconcileNow() {
        if (closed) return
        if (audio == null || !desiredEnabled) {
            releaseVisualizer(null)
            unregisterObservers()
            return
        }
        ensureObservers()
        if (suppressed) return
        val owner = desiredPackage
        if (!desiredPlaying || owner == null) {
            releaseVisualizer(null)
            return
        }
        val uid = runCatching {
            uidCache.getOrPut(owner) {
                appContext.packageManager.getApplicationInfo(owner, 0).uid
            }
        }.getOrElse {
            diagnostics.failure("Resolve media waveform player", it)
            releaseVisualizer(null)
            return
        }
        val configs = runCatching { audio.activePlaybackConfigurations }.getOrElse {
            diagnostics.failure("Read media waveform playback sessions", it)
            releaseVisualizer("无法读取播放器音频，已切换内置律动")
            return
        }
        val matches = configs.filter { config ->
            runCatching {
                playerState.invoke(config) == PLAYER_STATE_STARTED && clientUid.invoke(config) == uid &&
                    config.audioAttributes.usage == AudioAttributes.USAGE_MEDIA &&
                    config.audioAttributes.allowedCapturePolicy != AudioAttributes.ALLOW_CAPTURE_BY_NONE
            }.getOrDefault(false)
        }
        val selected = matches.singleOrNull()
        if (selected == null) {
            releaseVisualizer(null)
            return
        }
        val id = runCatching { (sessionId.invoke(selected) as Number).toInt() }.getOrDefault(0)
        if (id <= 0) {
            releaseVisualizer(null)
            return
        }
        if (visualizerSession != id || visualizer == null) startCapture(id, selected)
    }

    private fun ensureObservers() {
        if (!registered) {
            try {
                audio?.registerAudioPlaybackCallback(playbackCallback, workerHandler)
                registered = true
            } catch (failure: RuntimeException) {
                diagnostics.failure("Register media waveform playback observer", failure)
            }
        }
    }

    private fun unregisterObservers() {
        if (registered) runCatching { audio?.unregisterAudioPlaybackCallback(playbackCallback) }
        registered = false
    }

    private fun startCapture(id: Int, config: AudioPlaybackConfiguration) {
        releaseVisualizer(null, notifyMain = false)
        val ticket = ++generation
        var created: Visualizer? = null
        try {
            val capture = Visualizer(id)
            created = capture
            val range = Visualizer.getCaptureSizeRange()
            check(range[0] <= DESIRED_CAPTURE_SIZE && range[1] >= DESIRED_CAPTURE_SIZE) {
                "Required FFT capture size is unavailable"
            }
            val size = largestPowerOfTwoAtMost(DESIRED_CAPTURE_SIZE)
            check(capture.setCaptureSize(size) == Visualizer.SUCCESS) { "Unsupported FFT capture size" }
            val captureRate = minOf(CAPTURE_RATE_MILLIHZ, Visualizer.getMaxCaptureRate())
            captureDelayMs = outputDelay(config)
            check(capture.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(visualizer: Visualizer?, waveform: ByteArray?, samplingRate: Int) = Unit

                override fun onFftDataCapture(source: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (ticket != generation || visualizer !== source || fft == null) return
                    lastFrameAt = SystemClock.elapsedRealtime()
                    restartAttempts = 0
                    val levels = calculate(fft, samplingRate)
                    if (!signalSeen && levels.any { it > 0f }) {
                        signalSeen = true
                        if (!reportedCaptureFrame) {
                            reportedCaptureFrame = true
                            Log.i(TAG, "Realtime media waveform received a nonzero FFT frame")
                        }
                    }
                    if (!deliverVisible) return
                    val delay = captureDelayMs
                    main.post {
                        if (ticket != generation || !deliverVisible) return@post
                        if (delay == 0) publish(levels) else {
                            pendingDelivery?.let(main::removeCallbacks)
                            val delivery = Runnable {
                                if (ticket == generation && deliverVisible) publish(levels)
                            }
                            pendingDelivery = delivery
                            main.postDelayed(delivery, delay.toLong())
                        }
                    }
                }
            }, captureRate, false, true) == Visualizer.SUCCESS) { "Visualizer listener could not start" }
            check(capture.setEnabled(true) == Visualizer.SUCCESS) { "Visualizer could not start" }
            visualizer = capture
            visualizerSession = id
            captureSize = size
            lastFrameAt = SystemClock.elapsedRealtime()
            reportedCaptureFrame = false
            signalSeen = false
            captureStartedAt = SystemClock.elapsedRealtime()
            capturing = true
            scheduleWatchdog()
        } catch (failure: RuntimeException) {
            diagnostics.failure("Start media waveform capture", failure)
            runCatching { created?.release() }
            releaseVisualizer("播放器不允许音频采样，已切换内置律动")
        }
    }

    private fun scheduleWatchdog() {
        workerHandler.removeCallbacks(watchdog)
        workerHandler.postDelayed(watchdog, WATCHDOG_INTERVAL_MS)
    }

    private fun publish(raw: FloatArray) {
        pendingDelivery = null
        targetLevels = raw
        if (!animationPosted) {
            previousAnimationFrame = System.nanoTime()
            animationPosted = true
            Choreographer.getInstance().postFrameCallback(animationFrame)
        }
    }

    private fun clearDelivery() {
        if (Looper.myLooper() == main.looper) {
            finishDelivery()
        } else {
            main.post { finishDelivery() }
        }
    }

    private fun finishDelivery() {
        pendingDelivery?.let(main::removeCallbacks)
        pendingDelivery = null
        if (animationPosted) Choreographer.getInstance().removeFrameCallback(animationFrame)
        animationPosted = false
        lastDrawn.fill(0f)
        targetLevels = FloatArray(BAR_COUNT)
        onLevels(null)
    }

    private fun calculate(fft: ByteArray, samplingRateMilliHz: Int): FloatArray {
        if (captureSize <= 0 || fft.size != captureSize || samplingRateMilliHz <= 0) return FloatArray(BAR_COUNT)
        val nyquist = samplingRateMilliHz / 2000.0
        val boundaries = IntArray(BAND_EDGES.size) { edge ->
            ceil(BAND_EDGES[edge] / (nyquist / (captureSize / 2.0))).toInt()
                .coerceIn(1, captureSize / 2)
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

    private fun releaseVisualizer(message: String?, notifyMain: Boolean = true) {
        generation++
        workerHandler.removeCallbacks(watchdog)
        val previous = visualizer
        val hadCapture = capturing
        visualizer = null
        visualizerSession = -1
        captureSize = 0
        captureDelayMs = 0
        capturing = false
        if (previous != null) {
            runCatching { previous.enabled = false }
            runCatching { previous.release() }
        }
        if (hadCapture && notifyMain) main.post { finishDelivery() }
        if (message != null) diagnostics.note(message)
    }

    override fun close() {
        if (closed) return
        closed = true
        deliverVisible = false
        clearDelivery()
        workerHandler.post {
            releaseVisualizer(null, notifyMain = false)
            unregisterObservers()
            worker.quitSafely()
        }
    }

    private fun largestPowerOfTwoAtMost(value: Int): Int = Integer.highestOneBit(value.coerceAtLeast(1))

    private companion object {
        const val TAG = "CapsuleRealtimeWave"
        const val PLAYER_STATE_STARTED = 2
        const val DESIRED_CAPTURE_SIZE = 1024
        const val CAPTURE_RATE_MILLIHZ = 12_500
        const val ATTACK_MS = 45f
        const val RELEASE_MS = 105f
        const val BLUETOOTH_DELAY_MS = 60
        const val WATCHDOG_INTERVAL_MS = 250L
        const val FRAME_TIMEOUT_MS = 750L
        const val SIGNAL_GRACE_MS = 3_000L
        const val RETRY_DELAY_MS = 1_500L
        const val MAX_RESTART_ATTEMPTS = 3
        const val BAR_COUNT = 6
        val BAND_EDGES = intArrayOf(40, 125, 315, 800, 2_000, 5_000, 16_000)
        val BLUETOOTH_OUTPUTS = setOf(
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
