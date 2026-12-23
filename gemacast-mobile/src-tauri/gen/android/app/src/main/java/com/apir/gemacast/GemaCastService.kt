package com.apir.gemacast

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject

class GemaCastService : Service() {
    companion object {
        const val CHANNEL_ID = "GemaCastChannel"
        const val NOTIFICATION_ID = 1
        const val AUTO_MIC_DEMAND_PORT = 17879
        // PC sends a 50 ms heartbeat while CABLE Output is active and repeats the
        // explicit stop transition. 450 ms is nine missed heartbeats: enough to
        // survive a Wi-Fi hiccup, short enough to release HFP/SCO well under a
        // second even if every stop packet were lost.
        private const val AUTO_MIC_DEMAND_TIMEOUT_MS = 450L
        @Volatile
        var isRunning = false
            private set

        // Automatic phone -> PC microphone mode. The service stays in the
        // foreground with the microphone type while armed, listens for the PC's
        // `micDemand` UDP beacon on port 17879, and starts/stops capture without
        // opening the app. Settings live in MicrophoneAutoStore SharedPreferences.
        @Volatile var microphoneAutoEnabled = false
        @Volatile var microphoneAutoArmed = false
        @Volatile var microphonePcDemand = false
        @Volatile var microphoneAutoStarted = false
        @Volatile var microphoneAutoSuppressed = false

        // Phone -> PC microphone state. Read by MainActivity.getMicrophoneCaptureState().
        @Volatile var microphoneActive = false
        @Volatile var microphoneYielded = false
        @Volatile var microphoneYieldReason: String? = null
        @Volatile var microphoneAutoResume = true
        @Volatile var microphonePeakDb = -96f
        @Volatile var microphoneRmsDb = -96f
        @Volatile var microphoneError: String? = null
        @Volatile var microphoneNoiseSuppression = false
        @Volatile var microphoneAgc = false
        @Volatile var microphoneAec = false
        @Volatile var microphoneInputDevice = "手机内置麦克风"
        @Volatile var microphoneInputBluetooth = false
        @Volatile var microphonePreferBluetoothMic = true

        /**
         * How long a paused stream keeps its MediaSession and notification.
         *
         * The glasses send play/pause as media keys, so a wake-up only exists
         * while a *live* session is registered: a released MediaSessionCompat
         * cannot come back, and the media panel disappears with it. A timeout
         * here therefore turns into "double-tap does nothing", and it does so
         * silently — the user only notices after being away longer than the
         * timeout, which is exactly when they expect it to work.
         *
         * So there is no timeout: a dormant stream keeps both until the user
         * disconnects, the PC stops the stream, or Android tears the service
         * down. `stopStreaming()` and `onTaskRemoved()` are the release sites;
         * they run on a real event rather than on a clock.
         */
        private const val IDLE_RETENTION_MS = -1L

        /** Explicit stop from the notification/tray, as opposed to an idle stop. */
        private const val EXTRA_FINAL = "FINAL_STOP"
        private const val MEDIA_KEY_TAG = "AudioGoMediaKey"
    }

    inner class LocalBinder : Binder() {
        fun getService(): GemaCastService = this@GemaCastService
    }

    private val binder = LocalBinder()

    // Null between streams. `stopStreaming()` releases the session outright rather
    // than merely deactivating it, because `MainActivity` binds with
    // BIND_AUTO_CREATE and Android does not destroy a started+bound service on
    // `stopSelf()` — so `onDestroy()` (the old release site) never runs while the
    // app is in the foreground, and the panel kept rendering a dead session.
    // A released MediaSessionCompat cannot be reactivated, so each stream gets a
    // fresh one via `ensureMediaSession()`; null is the "no session held" guard.
    private var mediaSession: MediaSessionCompat? = null
    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private val outputRouteHandler = Handler(Looper.getMainLooper())
    private val outputDeviceChangeTracker = OutputDeviceChangeTracker()
    private var outputDeviceCallback: AudioDeviceCallback? = null
    private var outputDeviceCheck: Runnable? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var highPerfWifiLock: WifiManager.WifiLock? = null
    private var lowLatencyWifiLock: WifiManager.WifiLock? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    private var isPlayingState = true

    /**
     * True while the PC is only sending silence and Rust suspended the output
     * stream without ending the network session. Keeps playback locks held so
     * the stream wakes as soon as PC audio returns, but mirrors PAUSED to the
     * MediaSession so a glasses double-tap is still delivered as PLAY.
     */
    private var sourceIdle = false

    /** Independent phone -> PC microphone capture; null while the feature is off. */
    @Volatile private var microphoneCapture: MicrophoneCapture? = null

    private var autoMicUdpThread: Thread? = null
    @Volatile private var autoMicUdpSocket: DatagramSocket? = null
    @Volatile private var lastAutoMicDemandAt: Long = 0L
    private val autoMicDemandTimeout: Runnable = object : Runnable {
        override fun run() {
            if (!microphonePcDemand) return
            val remaining = AUTO_MIC_DEMAND_TIMEOUT_MS -
                (SystemClock.elapsedRealtime() - lastAutoMicDemandAt)
            if (remaining <= 0L) {
                handleAutoMicDemand(false, null)
            } else {
                outputRouteHandler.postDelayed(this, remaining)
            }
        }
    }

    /** True once the user hits Disconnect; then a stop really releases everything. */
    private var disconnectRequested = false

    /** Fires [IDLE_RETENTION_MS] after the stream went dormant. */
    private var idleStopRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        registerOutputDeviceCallback()
    }

    // Track output-device additions/removals without exposing any playback state in the UI.
    // Android 26–36 does not expose AAudio's per-stream routing callback; this catches
    // changes to the available output-device set while the Oboe stream remains open.
    private fun outputDeviceDescriptors(): List<OutputDeviceDescriptor> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return emptyList()
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .asSequence()
            .filter { it.isSink }
            .map { device ->
                OutputDeviceDescriptor(device.id, device.type, device.address.orEmpty())
            }
            .toList()
    }

    private fun registerOutputDeviceCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || outputDeviceCallback != null) return

        // Seed before registration so the initial device inventory is not treated as a route change.
        outputDeviceChangeTracker.update(outputDeviceDescriptors())
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                scheduleOutputDeviceCheck()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                scheduleOutputDeviceCheck()
            }
        }
        outputDeviceCallback = callback
        audioManager.registerAudioDeviceCallback(callback, outputRouteHandler)
    }

    private fun scheduleOutputDeviceCheck(delayMs: Long = 550L, force: Boolean = false) {
        outputDeviceCheck?.let(outputRouteHandler::removeCallbacks)
        val check = Runnable {
            outputDeviceCheck = null
            if (!isRunning) return@Runnable
            // Never rebuild the playback session while a new Bluetooth SCO
            // capture is active; that rebuild would bind audio to the SCO
            // endpoint and also add latency to the new microphone start.
            // The next route release will schedule a fresh rebuild.
            if (microphoneCapture?.isRunning == true && microphoneInputBluetooth) return@Runnable
            val changed = outputDeviceChangeTracker.update(outputDeviceDescriptors())
            if (!changed && !force) return@Runnable

            // Rust owns the pending/playing-state decision. Notify it even while paused.
            // The background AudioService rebuilds now or defers until explicit user resume.
            sendUdpCommand("OUTPUT_ROUTE_CHANGED")
        }
        outputDeviceCheck = check
        outputRouteHandler.postDelayed(check, delayMs)
    }

    // Creates the media session if this service is not currently holding one.
    // Idempotent — the START branch may arrive repeatedly for one stream.
    private fun ensureMediaSession(): MediaSessionCompat {
        mediaSession?.let { return it }
        val session = MediaSessionCompat(this, "GemaCastSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    logMediaKey("callback onPlay")
                    sendUdpCommand("RESUME")
                }

                override fun onPause() {
                    logMediaKey("callback onPause")
                    sendUdpCommand("STOP_STREAM")
                }

                override fun onStop() {
                    logMediaKey("callback onStop")
                    sendUdpCommand("DISCONNECT")
                }

                override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
                    @Suppress("DEPRECATION")
                    val event: KeyEvent? =
                        mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    if (event == null) return super.onMediaButtonEvent(mediaButtonEvent)
                    logMediaKey(
                        "event action=${event.action} keyCode=${event.keyCode} " +
                            "repeat=${event.repeatCount} playing=$isPlayingState running=$isRunning"
                    )
                    val isToggleKey = when (event.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PLAY,
                        KeyEvent.KEYCODE_MEDIA_PAUSE,
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                        KeyEvent.KEYCODE_HEADSETHOOK -> true
                        else -> false
                    }
                    if (isToggleKey) {
                        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                            // The Xiaomi AI Glasses send AVRCP PLAY, and MIUI's AVRCP
                            // bridge can hand us KEYCODE_MEDIA_PLAY even while AudioGo
                            // is already playing (its cached active player was null
                            // after an APK reinstall). Treat one press as a real
                            // play/pause toggle instead of letting PLAY no-op.
                            if (isRunning && isPlayingState) {
                                logMediaKey("toggle -> STOP_STREAM")
                                sendUdpCommand("STOP_STREAM")
                            } else {
                                logMediaKey("toggle -> RESUME")
                                sendUdpCommand("RESUME")
                            }
                        }
                        return true
                    }
                    return super.onMediaButtonEvent(mediaButtonEvent)
                }
            })
        }
        mediaSession = session
        return session
    }

    private fun logMediaKey(message: String) {
        android.util.Log.i(MEDIA_KEY_TAG, message)
    }

    // Releases the session and drops it from the system's MediaSessionManager.
    // Null-guarded, so the `stopStreaming()` → `onDestroy()` double-release path
    // is a no-op on the second call.
    private fun releaseMediaSession() {
        val session = mediaSession ?: return
        mediaSession = null
        session.isActive = false
        // Clear the text the panel draws, and disarm the transport controls so a
        // stale panel cannot fire RESUME into a torn-down session.
        session.setMetadata(null)
        session.setCallback(null)
        session.release()
    }

    private fun updatePlaybackState(playing: Boolean) {
        // No session means no stream: nothing to render, nothing to update.
        val session = mediaSession ?: return
        isPlayingState = playing
        val state = if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                // 0f playback speed tells the system the seekbar shouldn't progress
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 0f)
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_STOP
                )
                .build()
        )
        // explicitly clearing duration and providing title/artist
        // to encourage the lockscreen to treat it as a live radio broadcast
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "来自电脑的实时音频")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "AudioGo 实时音频")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, -1L)
                .build()
        )
        if (isRunning) {
            buildAndShowNotification()
        }
    }

    // MainActivity holds the discovery lock only while visible. Keep a separate
    // service-owned lock for the lifetime of an active session (including PAUSED),
    // because the Rust discovery listener and link-recovery path remain active
    // while the media-playback foreground service is alive.
    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifiManager.createMulticastLock(
            "GemaCast::StreamingMulticastLock"
        ).also {
            it.setReferenceCounted(false)
            it.acquire()
        }
    }

    private fun releaseMulticastLock() {
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    private fun logDebugMulticastLockState(phase: String) {
        if (BuildConfig.DEBUG) {
            android.util.Log.i(
                "AudioGoLockTest",
                "SERVICE phase=$phase held=${multicastLock?.isHeld == true}"
            )
        }
    }

    fun debugIsMulticastLockHeld(): Boolean =
        BuildConfig.DEBUG && multicastLock?.isHeld == true

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "GemaCast::StreamingWakeLock"
            ).also {
                // A fixed four-hour timeout silently breaks longer background sessions.
                // This service owns the lock and releases it in stopStreaming() / onDestroy().
                it.acquire()
            }
        }

        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        acquireMulticastLock()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (lowLatencyWifiLock?.isHeld != true) {
                lowLatencyWifiLock = wifiManager.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY,
                    "GemaCast::StreamingLowLatencyWifiLock"
                ).also {
                    it.acquire()
                }
            }
        }

        // API 29–33 can use both locks: low-latency mode while foreground/screen-on,
        // high-performance mode otherwise. Android 14+ aliases HIGH_PERF to LOW_LATENCY,
        // which is screen-on/foreground-only, so don't acquire a redundant lock there.
        if (Build.VERSION.SDK_INT < 34 && highPerfWifiLock?.isHeld != true) {
            @Suppress("DEPRECATION")
            run {
                highPerfWifiLock = wifiManager.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "GemaCast::StreamingHighPerfWifiLock"
                ).also {
                    it.acquire()
                }
            }
        }
    }

    private fun releasePlaybackLocks() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        highPerfWifiLock?.let { if (it.isHeld) it.release() }
        highPerfWifiLock = null
        lowLatencyWifiLock?.let { if (it.isHeld) it.release() }
        lowLatencyWifiLock = null
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                // A permanent loss of audio focus (e.g. another music player was manually started).
                sendUdpCommand("DISCONNECT")
                scope.launch {
                    kotlinx.coroutines.delay(300)
                    stopStreaming()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // A phone call or strong interruption started, pause the stream safely.
                sendUdpCommand("STOP_STREAM")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Notification sound. Do nothing, just mix over it.
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                // The phone call ended or interruption finished. Resume streaming.
                if (isRunning && !isPlayingState) {
                    sendUdpCommand("RESUME")
                }
            }
        }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            audioManager.requestAudioFocus(audioFocusRequest!!)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(audioFocusChangeListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AudioGo 后台音频",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持音频在后台持续传输"
                setShowBadge(false)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private var cachedIpcPort: Int? = null
    private var lastIpcPortFileTime: Long = 0L

    private fun sendUdpCommand(command: String) {
        scope.launch {
            try {
                val ipcPortFile = java.io.File(cacheDir, ".ipc_port")
                if (ipcPortFile.exists()) {
                    val lastModified = ipcPortFile.lastModified()
                    if (cachedIpcPort == null || lastModified > lastIpcPortFileTime) {
                        cachedIpcPort = ipcPortFile.readText().trim().toIntOrNull()
                        lastIpcPortFileTime = lastModified
                    }
                }
                val port = cachedIpcPort ?: return@launch
                
                DatagramSocket().use { socket ->
                    val data = command.toByteArray()
                    val packet = DatagramPacket(data, data.size, InetAddress.getByName("127.0.0.1"), port)
                    socket.send(packet)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun foregroundServiceTypes(): Int {
        var types = 0
        if (isRunning || mediaSession != null) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
        // Auto-armed standby is not recording. Including MICROPHONE here made
        // every background SYNC_PLAYING fail startForeground() with a
        // SecurityException on Android 14+, dropping the player notification.
        if (microphoneActive || microphoneCapture?.isRunning == true) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    private fun startForegroundWithTypes(notification: Notification, types: Int) {
        if (types == 0) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, types)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            // Android 14+ rejects adding the microphone FGS type when the
            // service is started from the background. Keep the media-playback
            // foreground notification working instead of dropping it entirely;
            // microphone capture itself still uses AudioRecord's permission.
            val fallback = types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE.inv()
            if (fallback != 0 && fallback != types) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(NOTIFICATION_ID, notification, fallback)
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                    android.util.Log.w(
                        "GemaCastMic",
                        "Microphone FGS type rejected in background; kept foreground types=$fallback",
                    )
                    return
                } catch (fallbackError: Exception) {
                    fallbackError.printStackTrace()
                }
            }
            e.printStackTrace()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun buildMicrophoneOnlyNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpenIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopMicIntent = Intent(this, GemaCastService::class.java).apply {
            action = "STOP_MICROPHONE"
        }
        val pendingStopMic = PendingIntent.getService(
            this, 6, stopMicIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val capturing = microphoneActive || microphoneCapture?.isRunning == true
        val text = when {
            !capturing && microphoneAutoArmed ->
                "自动待命：电脑开始语音时会自动开启"
            microphoneYielded -> if (microphoneAutoResume) {
                "已让给手机本地应用，结束后自动恢复"
            } else {
                "已让给手机本地应用，点开 AudioGo 手动恢复"
            }
            microphoneError != null -> microphoneError
            else -> "正在把${microphoneInputDevice}的声音发送到电脑…"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AudioGo 麦克风")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_audio)
            .setContentIntent(pendingOpenIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (capturing) {
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止麦克风", pendingStopMic)
        }
        return builder.build()
    }

    private fun showMicrophoneOnlyNotification() {
        val capturing = microphoneActive || microphoneCapture?.isRunning == true
        if (!capturing && !(microphoneAutoArmed && microphoneAutoEnabled)) {
            stopMicrophoneForegroundIfIdle()
            return
        }
        // Armed-but-idle is not recording, so it must NOT claim the MICROPHONE
        // FGS type (Android 14+ rejects that from the background). But
        // ARM_AUTO_MIC / START_MICROPHONE are started with startForegroundService,
        // so every path that enters the service still has to call startForeground
        // promptly. Use the no-extra-permission mediaPlayback type while idle;
        // switch to MICROPHONE only when capture is actually active.
        val types = if (capturing) {
            // Keep mediaPlayback alongside MICROPHONE so a background demand
            // can promote an already-armed mediaPlayback FGS to capture without
            // dropping the type that keeps the service foreground.
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
        startForegroundWithTypes(buildMicrophoneOnlyNotification(), types)
    }

    private fun refreshForegroundNotification() {
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
        } else if (microphoneActive || microphoneCapture?.isRunning == true || microphoneAutoArmed) {
            showMicrophoneOnlyNotification()
        } else {
            stopMicrophoneForegroundIfIdle()
        }
    }

    private fun stopMicrophoneForegroundIfIdle() {
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
            return
        }
        if (microphoneAutoArmed && microphoneAutoEnabled) {
            showMicrophoneOnlyNotification()
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        stopSelf()
    }

    private fun resetMicrophoneState() {
        microphoneActive = false
        microphoneYielded = false
        microphoneYieldReason = null
        microphonePeakDb = -96f
        microphoneRmsDb = -96f
        microphoneError = null
        microphoneNoiseSuppression = false
        microphoneAgc = false
        microphoneAec = false
        microphoneInputDevice = "手机内置麦克风"
        microphoneInputBluetooth = false
    }

    private fun releaseMicrophoneCapture() {
        val capture = microphoneCapture
        microphoneCapture = null
        try { capture?.stop() } catch (_: Exception) {}
        resetMicrophoneState()
    }

    private fun startMicrophoneCapture(host: String, port: Int, config: MicrophoneConfig) {
        val existing = microphoneCapture
        if (existing != null && existing.isRunning) {
            // Already capturing but yielded to a local app: let the user resume now.
            existing.resumeFromYield()
            microphoneYielded = false
            microphoneYieldReason = null
            microphoneError = null
            outputRouteHandler.post { refreshForegroundNotification() }
            return
        }

        microphoneAutoResume = config.autoResume
        microphonePreferBluetoothMic = config.preferBluetoothMic
        resetMicrophoneState()
        microphoneActive = true

        val captureHolder = arrayOfNulls<MicrophoneCapture>(1)
        val capture = MicrophoneCapture(
            applicationContext,
            host,
            port,
            config,
            onError = { message ->
                if (microphoneCapture === captureHolder[0]) {
                    microphoneActive = false
                }
                if (microphoneCapture === captureHolder[0]) {
                    microphoneError = message
                    microphonePeakDb = -96f
                    microphoneRmsDb = -96f
                    microphoneNoiseSuppression = false
                    microphoneAgc = false
                    microphoneAec = false
                    microphoneCapture = null
                    microphoneAutoStarted = false
                    outputRouteHandler.post { stopMicrophoneForegroundIfIdle() }
                }
            },
            onLevel = { peak, rms ->
                if (microphoneCapture === captureHolder[0]) {
                    microphoneActive = true
                    microphonePeakDb = peak
                    microphoneRmsDb = rms
                }
            },
            onEffects = { effects ->
                if (microphoneCapture === captureHolder[0]) {
                    microphoneNoiseSuppression = effects.noiseSuppression
                    microphoneAgc = effects.agc
                    microphoneAec = effects.aec
                }
            },
            onConnectionState = { connected ->
                if (microphoneCapture === captureHolder[0]) {
                    microphoneError = if (connected) null else "正在重连电脑…"
                    outputRouteHandler.post {
                        if (microphoneCapture === captureHolder[0] &&
                            (microphoneActive || microphoneCapture?.isRunning == true || microphoneAutoArmed)
                        ) refreshForegroundNotification()
                    }
                }
            },
            onYield = { yielded, reason ->
                if (microphoneCapture === captureHolder[0]) {
                    microphoneYielded = yielded
                    microphoneYieldReason = reason
                    if (yielded) {
                        microphoneError = null
                        microphonePeakDb = -96f
                        microphoneRmsDb = -96f
                        microphoneNoiseSuppression = false
                        microphoneAgc = false
                        microphoneAec = false
                    }
                    outputRouteHandler.post {
                        if (microphoneCapture === captureHolder[0] &&
                            (microphoneActive || microphoneCapture?.isRunning == true || microphoneAutoArmed)
                        ) refreshForegroundNotification()
                    }
                }
            },
            onInputDevice = { name, bluetooth ->
                if (microphoneCapture === captureHolder[0]) {
                    microphoneInputDevice = name
                    microphoneInputBluetooth = bluetooth
                    outputRouteHandler.post {
                        if (microphoneCapture === captureHolder[0] &&
                            (microphoneActive || microphoneCapture?.isRunning == true || microphoneAutoArmed)
                        ) refreshForegroundNotification()
                    }
                }
            },
            onBluetoothRouteReleased = {
                // MIUI leaves the existing AAudio track attached to the dead SCO
                // endpoint after the Bluetooth microphone stops. Waiting ~800 ms
                // lets A2DP reconnect first; rebuilding after 150 ms (old 1.9)
                // attached the new track to a route that did not exist yet and
                // left the phone silent until the next reconnection.
                android.util.Log.i("GemaCastMic", "Bluetooth route released -> output route rebuild scheduled in 900 ms")
                scheduleOutputDeviceCheck(900L, force = true)
            },
        )
        captureHolder[0] = capture
        microphoneCapture = capture
        capture.start()
        // Enter the microphone foreground type synchronously in onStartCommand.
        // Start the worker first so Bluetooth SCO setup overlaps notification
        // building (about 100-200 ms saved on every automatic start).
        refreshForegroundNotification()
    }

    private fun stopMicrophoneCapture() {
        val wasAutoStarted = microphoneAutoStarted
        microphoneAutoStarted = false
        // Stopping during an active PC request suppresses the next repeated
        // demand beacon until the PC releases the mic, so "停止" stays stopped.
        if (microphonePcDemand) microphoneAutoSuppressed = true
        releaseMicrophoneCapture()
        if (wasAutoStarted && microphoneAutoArmed) {
            outputRouteHandler.post {
                if (microphoneAutoArmed && !microphonePcDemand) refreshForegroundNotification()
            }
        }
        stopMicrophoneForegroundIfIdle()
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun armAutoMicrophone() {
        val settings = MicrophoneAutoStore.load(this)
        microphoneAutoEnabled = settings.enabled
        val canArm = settings.enabled && settings.host.isNotBlank() && hasMicrophonePermission()
        if (!canArm) {
            microphoneAutoArmed = false
            microphonePcDemand = false
            microphoneAutoSuppressed = false
            cancelAutoMicDemandTimeout()
            stopAutoMicrophoneListener()
            if (isRunning || mediaSession != null) {
                buildAndShowNotification()
            } else if (microphoneActive || microphoneCapture?.isRunning == true) {
                showMicrophoneOnlyNotification()
            } else {
                stopMicrophoneForegroundIfIdle()
            }
            return
        }
        microphoneAutoArmed = true
        ensureAutoMicrophoneListener()
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
        } else {
            showMicrophoneOnlyNotification()
        }
        android.util.Log.i(
            "GemaCastMic",
            "Auto microphone armed for ${settings.host}:${settings.port} pcId=${settings.pcId}"
        )
    }

    private fun disarmAutoMicrophone() {
        microphoneAutoEnabled = false
        microphoneAutoArmed = false
        microphonePcDemand = false
        microphoneAutoSuppressed = false
        cancelAutoMicDemandTimeout()
        stopAutoMicrophoneListener()
        if (microphoneAutoStarted) {
            microphoneAutoStarted = false
            releaseMicrophoneCapture()
        }
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
        } else {
            stopMicrophoneForegroundIfIdle()
        }
        android.util.Log.i("GemaCastMic", "Auto microphone disarmed")
    }

    private fun cancelAutoMicDemandTimeout() {
        outputRouteHandler.removeCallbacks(autoMicDemandTimeout)
    }

    private fun scheduleAutoMicDemandTimeout() {
        outputRouteHandler.removeCallbacks(autoMicDemandTimeout)
        outputRouteHandler.postDelayed(autoMicDemandTimeout, AUTO_MIC_DEMAND_TIMEOUT_MS)
    }

    private fun ensureAutoMicrophoneListener() {
        if (autoMicUdpThread?.isAlive == true) return
        val thread = Thread({
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), AUTO_MIC_DEMAND_PORT))
                    soTimeout = 1000
                }
                autoMicUdpSocket = socket
                android.util.Log.i("GemaCastMic", "Auto microphone listening on UDP $AUTO_MIC_DEMAND_PORT")
                val buffer = ByteArray(2048)
                while (microphoneAutoArmed) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    } catch (_: SocketException) {
                        break
                    }
                    val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    val json = try {
                        JSONObject(text)
                    } catch (_: Exception) {
                        continue
                    }
                    if (json.optString("type") != "micDemand") continue
                    val settings = MicrophoneAutoStore.load(applicationContext)
                    if (!settings.enabled || settings.host.isBlank()) continue
                    val packetPcId = json.optString("device_id", "")
                    if (settings.pcId.isNotBlank() && packetPcId.isNotBlank() &&
                        packetPcId != settings.pcId
                    ) continue
                    val inUse = json.optBoolean("in_use", false)
                    val remoteHost = packet.address?.hostAddress?.takeIf { it.isNotBlank() }
                    outputRouteHandler.post { handleAutoMicDemand(inUse, remoteHost) }
                }
            } catch (error: Exception) {
                android.util.Log.w("GemaCastMic", "Auto microphone listener stopped", error)
            } finally {
                try { autoMicUdpSocket?.close() } catch (_: Exception) {}
            }
        }, "GemaCast-AutoMicUdp")
        thread.isDaemon = true
        autoMicUdpThread = thread
        thread.start()
    }

    private fun stopAutoMicrophoneListener() {
        val thread = autoMicUdpThread
        autoMicUdpThread = null
        val socket = autoMicUdpSocket
        autoMicUdpSocket = null
        try { socket?.close() } catch (_: Exception) {}
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(250) } catch (_: InterruptedException) {}
        }
    }

    private fun handleAutoMicDemand(inUse: Boolean, remoteHost: String?) {
        if (!microphoneAutoArmed) return
        if (inUse) {
            microphonePcDemand = true
            lastAutoMicDemandAt = SystemClock.elapsedRealtime()
            scheduleAutoMicDemandTimeout()
            if (!remoteHost.isNullOrBlank()) {
                MicrophoneAutoStore.updateEndpoint(applicationContext, remoteHost, 17878)
            }
            if (microphoneAutoSuppressed) return
            val existing = microphoneCapture
            if (existing != null && existing.isRunning) return
            if (!hasMicrophonePermission()) return
            val settings = MicrophoneAutoStore.load(applicationContext)
            val host = remoteHost?.takeIf { it.isNotBlank() } ?: settings.host
            if (host.isBlank()) return
            val port = if (remoteHost.isNullOrBlank()) settings.port else 17878
            microphoneAutoStarted = true
            startMicrophoneCapture(host, port, settings.config)
            android.util.Log.i("GemaCastMic", "PC microphone demand -> auto capture started ($host:$port)")
        } else {
            microphonePcDemand = false
            microphoneAutoSuppressed = false
            cancelAutoMicDemandTimeout()
            if (microphoneAutoStarted) {
                microphoneAutoStarted = false
                releaseMicrophoneCapture()
                refreshForegroundNotification()
                android.util.Log.i("GemaCastMic", "PC microphone demand ended -> auto capture stopped")
            }
        }
    }

    private fun buildAndShowNotification() {
        // `MediaStyle().setMediaSession(token)` captures the token at build time.
        // A fresh session per stream means a fresh token, and the START branch
        // calls `ensureMediaSession()` BEFORE `updatePlaybackState(true)` — that
        // order is load-bearing; inverting it would bind the notification to a
        // session that is not the one the panel controls.
        val sessionToken = mediaSession?.sessionToken
        if (sessionToken == null) {
            if (microphoneActive || microphoneCapture?.isRunning == true) {
                showMicrophoneOnlyNotification()
            }
            return
        }
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpenIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = Intent(this, GemaCastService::class.java).apply { action = "USER_DISCONNECT" }
        val pendingDisconnectIntent = PendingIntent.getService(this, 1, disconnectIntent, PendingIntent.FLAG_IMMUTABLE)

        val playPauseActionText = if (isPlayingState) "暂停" else "继续播放"
        val playPauseIcon = if (isPlayingState) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseIntent = Intent(this, GemaCastService::class.java).apply { action = if (isPlayingState) "USER_PAUSE" else "USER_RESUME" }
        val pendingPlayPauseIntent = PendingIntent.getService(this, 4, playPauseIntent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AudioGo")
            .setContentText(
                when {
                    isPlayingState -> if (microphoneActive) "正在接收电脑音频 · 麦克风已开启" else "正在接收电脑音频…"
                    sourceIdle -> "电脑端无声音，出声后自动继续"
                    microphoneActive -> "已暂停电脑音频 · 麦克风已开启"
                    else -> "已暂停（点播放或双击眼镜继续）"
                }
            )
            // Small icons are alpha-only and always tinted white: an adaptive
            // launcher icon renders as a plain white square here.
            .setSmallIcon(R.drawable.ic_stat_audio)
            .setContentIntent(pendingOpenIntent)
            // Always ongoing: a swipeable notification lets Android drop the
            // MediaStyle panel, and a dropped panel is exactly the state where
            // the glasses have nothing to send play/pause to.
            .setOngoing(true)
            .setSilent(true)
            .addAction(playPauseIcon, playPauseActionText, pendingPlayPauseIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "断开连接", pendingDisconnectIntent)
            .setStyle(
                MediaStyle()
                    .setShowActionsInCompactView(0, 1)
                    .setMediaSession(sessionToken)
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForegroundWithTypes(notification, foregroundServiceTypes())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        android.util.Log.i("AudioGoLockTest", "SERVICE event=onStartCommand action=${intent?.action} flags=$flags startId=$startId running=$isRunning playing=$isPlayingState")

        if (intent == null || intent.action.isNullOrEmpty()) {
            // Sticky restart of an armed automatic microphone. Only microphone
            // capture uses START_STICKY, so restore it from durable preferences.
            val settings = MicrophoneAutoStore.load(this)
            if (settings.enabled) {
                armAutoMicrophone()
                return START_STICKY
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == "ARM_AUTO_MIC") {
            armAutoMicrophone()
            return START_STICKY
        }
        if (intent.action == "DISARM_AUTO_MIC") {
            disarmAutoMicrophone()
            return START_NOT_STICKY
        }

        if (intent.action == "START_MICROPHONE") {
            val host = intent.getStringExtra("MIC_HOST")?.trim().orEmpty()
            val port = intent.getIntExtra("MIC_PORT", 17878)
            if (host.isEmpty() || port !in 1..65535) {
                microphoneError = "电脑地址或麦克风端口无效"
                stopSelf()
                return START_NOT_STICKY
            }
            val config = MicrophoneAutoStore.FIXED_CONFIG
            microphoneAutoStarted = false
            MicrophoneAutoStore.updateEndpoint(applicationContext, host, port)
            startMicrophoneCapture(host, port, config)
            return START_NOT_STICKY
        }
        if (intent.action == "STOP_MICROPHONE") {
            stopMicrophoneCapture()
            return if (microphoneAutoArmed) START_STICKY else START_NOT_STICKY
        }

        if (intent?.action == "SYNC_SOURCE_IDLE") {
            if (isRunning) {
                sourceIdle = true
                // Keep wake/WiFi/multicast locks and the foreground service
                // alive; only mirror PAUSED to MediaSession/notification so the
                // glasses send PLAY on the next double-tap.
                updatePlaybackState(false)
            }
            android.util.Log.i("AudioGoLockTest", "SERVICE event=source-idle running=$isRunning")
            return START_NOT_STICKY
        }

        val currentState = when {
            !isRunning -> PlaybackState.STOPPED
            isPlayingState -> PlaybackState.PLAYING
            else -> PlaybackState.PAUSED
        }
        val transition = PlaybackStateReducer.reduce(currentState, intent?.action)

        val finalStop = intent?.getBooleanExtra(EXTRA_FINAL, false) == true
        if (intent?.action == "USER_DISCONNECT") {
            disconnectRequested = true
        }
        if (transition.state != PlaybackState.STOPPED) {
            cancelIdleStop()
            if (intent?.action == "SYNC_PLAYING" || intent?.action == "SYNC_PAUSED") {
                // Rust answered; whatever the user asked for is now settled.
                disconnectRequested = false
            }
        }

        transition.command?.let { command ->
            sendUdpCommand(command)
            // Rust owns authoritative state. Keep the current MediaSession state
            // until the frontend acknowledges the command with a SYNC action.
            return START_NOT_STICKY
        }

        if (transition.cleanup) {
            // A stop is not always "done with this app". Pausing, Rust-side
            // teardown, and an idle drop all land here; only an explicit
            // Disconnect (or the retention timer) may release the MediaSession,
            // because the glasses can only wake a session that still exists.
            if (disconnectRequested || finalStop) {
                stopStreaming()
            } else {
                enterDormant()
            }
            return START_NOT_STICKY
        }

        when (transition.state) {
            PlaybackState.PAUSED -> {
                sourceIdle = false
                // Playback stops, but discovery/link recovery must still work in
                // the background while this session remains connected and resumable.
                releasePlaybackLocks()
                if (isRunning) acquireMulticastLock()
                updatePlaybackState(false)
                scheduleIdleStop()
            }
            PlaybackState.PLAYING -> {
                sourceIdle = false
                isRunning = true
                // Auto microphone must be armed by the native service itself,
                // not only by the WebView. After boot restore the Activity is
                // moved to the background immediately; if WebView JS has not
                // called configureAutoMicrophone yet, PC voice input would get
                // no response until the user manually opens AudioGo.
                if (!microphoneAutoArmed) {
                    val micSettings = MicrophoneAutoStore.load(this)
                    if (micSettings.enabled && micSettings.host.isNotBlank() && hasMicrophonePermission()) {
                        microphoneAutoEnabled = true
                        microphoneAutoArmed = true
                        ensureAutoMicrophoneListener()
                        android.util.Log.i(
                            "GemaCastMic",
                            "Auto microphone armed by service for ${micSettings.host}:${micSettings.port}",
                        )
                    }
                }
                // Must precede `updatePlaybackState(true)` below — see the token
                // note in `buildAndShowNotification()`.
                ensureMediaSession().isActive = true
                acquireWakeLock()
                // Always hold audio focus while audio is playing. Measured on the
                // Xiaomi 13 Ultra (Android 16): without focus the system applies
                // AudioHardening "background playback would be muted, level:
                // partial" and pins the session's PortVol to about -27 dB, so the
                // stream arrives but is barely audible until the gain slider is
                // pushed far up. Focus is released again in PAUSED/STOPPED.
                requestAudioFocus()
                updatePlaybackState(true)
            }
            PlaybackState.STOPPED -> stopStreaming()
        }
        logDebugMulticastLockState(transition.state.name)
        return START_NOT_STICKY
    }

    /**
     * Keeps the panel alive after the stream stops, without keeping audio alive.
     *
     * The MediaSession stays registered and the notification stays up (paused),
     * so a glasses double-tap still reaches [ensureMediaSession]'s `onPlay` and
     * sends RESUME. Playback locks are dropped — nothing is streaming, so the
     * Wi-Fi locks and wake lock would only drain the battery.
     */
    private fun enterDormant() {
        val session = mediaSession
        if (session == null) {
            // Nothing worth keeping — fall through to a real teardown.
            stopStreaming()
            return
        }
        isRunning = false
        sourceIdle = false
        releasePlaybackLocks()
        releaseMulticastLock()
        isPlayingState = false
        session.isActive = true
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(
                    PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    0f
                )
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_STOP
                )
                .build()
        )
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "来自电脑的实时音频")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "AudioGo 实时音频")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, -1L)
                .build()
        )
        buildAndShowNotification()
        scheduleIdleStop()
        android.util.Log.i("AudioGoLockTest", "SERVICE event=dormant retentionMs=$IDLE_RETENTION_MS")
    }

    private fun scheduleIdleStop() {
        cancelIdleStop()
        // IDLE_RETENTION_MS <= 0 means "keep the session until a real event ends
        // it"; see the constant. Nothing to schedule in that case.
        if (IDLE_RETENTION_MS <= 0L) {
            android.util.Log.i("AudioGoLockTest", "SERVICE event=dormant retention=unbounded")
            return
        }
        val runnable = Runnable {
            idleStopRunnable = null
            android.util.Log.i("AudioGoLockTest", "SERVICE event=idle-stop after retention")
            stopStreaming()
        }
        idleStopRunnable = runnable
        outputRouteHandler.postDelayed(runnable, IDLE_RETENTION_MS)
    }

    private fun cancelIdleStop() {
        idleStopRunnable?.let(outputRouteHandler::removeCallbacks)
        idleStopRunnable = null
    }

    private fun stopStreaming() {
        cancelIdleStop()
        // Explicit disconnect / final teardown ends both directions. Merely pausing
        // playback goes through enterDormant() and leaves the microphone untouched.
        microphoneAutoStarted = false
        if (microphonePcDemand) microphoneAutoSuppressed = true
        releaseMicrophoneCapture()
        disconnectRequested = false
        isRunning = false
        isPlayingState = false
        sourceIdle = false
        // Post the terminal state first so any attached controller observes
        // STATE_STOPPED, then drop the session entirely. Deactivating alone is
        // not enough: an unreleased session stays in MediaSessionManager and OEM
        // panels keep rendering its last-known metadata.
        mediaSession?.let { session ->
            session.isActive = false
            session.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setState(PlaybackStateCompat.STATE_STOPPED, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 0f)
                    .build()
            )
        }
        releaseMediaSession()
        releasePlaybackLocks()
        releaseMulticastLock()
        logDebugMulticastLockState("STOPPED")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (microphoneAutoArmed && microphoneAutoEnabled) {
            // Audio streaming ended, but automatic microphone mode still needs
            // the foreground service (and its microphone type) to listen for the
            // PC's micDemand beacon and to open AudioRecord from the background.
            showMicrophoneOnlyNotification()
        } else {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        android.util.Log.i("AudioGoLockTest", "SERVICE event=onUnbind running=$isRunning multicastHeld=${multicastLock?.isHeld == true}")
        return super.onUnbind(intent)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // The foreground service owns playback independently of the Activity task.
        // Swiping the UI from recents must not disconnect an active stream.
        // The notification's explicit Disconnect action remains the stop path.
        logDebugMulticastLockState("TASK_REMOVED")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        android.util.Log.i("AudioGoLockTest", "SERVICE event=onDestroy running=$isRunning multicastHeld=${multicastLock?.isHeld == true}")
        outputDeviceCallback?.let(audioManager::unregisterAudioDeviceCallback)
        outputDeviceCallback = null
        outputDeviceCheck?.let(outputRouteHandler::removeCallbacks)
        outputDeviceCheck = null
        cancelIdleStop()
        cancelAutoMicDemandTimeout()
        microphoneAutoArmed = false
        microphonePcDemand = false
        microphoneAutoStarted = false
        stopAutoMicrophoneListener()
        releaseMicrophoneCapture()
        super.onDestroy()
        isRunning = false
        releasePlaybackLocks()
        releaseMulticastLock()
        releaseMediaSession()
        scope.cancel()
    }
}
