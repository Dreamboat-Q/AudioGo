package com.apir.gemacast

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioTrack
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.util.Log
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
import android.content.Context
import android.net.wifi.WifiManager

class GemaCastService : Service() {
    companion object {
        const val CHANNEL_ID = "GemaCastChannel"
        const val NOTIFICATION_ID = 1
        const val AUTO_MIC_DEMAND_PORT = AutoMicCoordinator.DEMAND_PORT
        @Volatile
        var isRunning = false
            private set

        /**
         * Process-wide playback flag for worker threads that must not depend
         * on MainActivity's service binding being established yet.
         */
        @Volatile
        private var playingNow = false

        fun isPlayingNowGlobal(): Boolean = playingNow

        // Automatic phone -> PC microphone mode. The service stays in the
        // foreground with the microphone type while armed, listens for the PC's
        // `micDemand` UDP beacon on port 17879, and starts/stops capture without
        // opening the app. Settings live in MicrophoneAutoStore SharedPreferences.
        @Volatile var microphoneAutoState = AutoMicState()
        val microphoneAutoEnabled: Boolean get() = microphoneAutoState.enabled
        val microphoneAutoArmed: Boolean get() = microphoneAutoState.armed
        val microphonePcDemand: Boolean get() = microphoneAutoState.pcDemand
        val microphoneAutoStarted: Boolean get() = microphoneAutoState.autoStarted
        val microphoneAutoSuppressed: Boolean get() = microphoneAutoState.suppressed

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
        private const val ACTION_RECLAIM_MEDIA_PANEL = "RECLAIM_MEDIA_PANEL"
        /**
         * How long a RESUME sender waits for the backend's FAIL/OK/FORWARDED
         * reply. Usually arrives within milliseconds; a slow failed reconnect
         * can legitimately take several seconds, and the reply is handled off
         * the FIFO send worker so later commands are never blocked by it.
         */
        private const val RESUME_REPLY_TIMEOUT_MS = 20_000
        private const val RESUME_ACK_TIMEOUT_MS = 350
        /** Poll cadence while waiting for a short system sound to release focus. */
        private const val FOCUS_RECOVERY_POLL_MS = 250L
        /** Let the interrupting app's audio track register/stop before judging it gone. */
        private const val FOCUS_RECOVERY_MIN_SETTLE_MS = 400L
        /**
         * How long an AUDIOFOCUS_LOSS pause may wait to re-acquire focus.
         * Short notification/ringtone sounds release focus in 1-3 s; a real
         * music app keeps playing and AudioGo stays paused instead of stealing
         * focus back in a loop.
         */
        private const val FOCUS_RECOVERY_TIMEOUT_MS = 12_000L
        /** Let our own paused output disappear before looking for other media. */
        private const val PAUSED_YIELD_SETTLE_MS = 1_000L
        /** Require another app's playback config to persist across two checks. */
        private const val PAUSED_YIELD_CONFIRM_MS = 700L
        /** While yielded, re-check periodically so a missed callback can't hide our card forever. */
        private const val PAUSED_YIELD_RECHECK_MS = 5_000L
        /** Ignore config churn around our short silent media-button reclaim track. */
        private const val SELF_PLAYBACK_SUPPRESS_MS = 2_000L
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
    /**
     * True once startForeground succeeded while requesting MICROPHONE alongside
     * mediaPlayback (only allowed while the app is visible or recently tapped in
     * the foreground). Android 17/HyperOS then keeps granting the app-op for
     * AudioRecord even when a later micDemand arrives from the background; losing
     * this type makes audioserver silence the new recorder and our yield logic
     * stops capture ("microphone silent while PC voice input is active").
     */
    private var microphoneFgsTypeHeld = false
    /** True once startForeground() has posted the current foreground notification. */
    private var foregroundNotificationShown = false
    /** Foreground service types the system currently holds for this service. */
    private var foregroundTypesActive = 0
    private var mediaStateSequence = 0L
    private val outputRouteHandler = Handler(Looper.getMainLooper())
    private val outputDeviceChangeTracker = OutputDeviceChangeTracker()
    private var outputDeviceCallback: AudioDeviceCallback? = null
    private var outputDeviceCheck: Runnable? = null
    private var outputDeviceCheckForcePending = false
    private var mediaRestoreHoldReleaseRunnable: Runnable? = null
    private var a2dpEarlyGateOpenRunnable: Runnable? = null
    private var a2dpRebuildMuteRunnable: Runnable? = null
    /** True while native AudioGo output samples are hard-gated to zero during post-mic A2DP recovery. */
    @Volatile
    private var outputGateClosedForMic = false
    /** Serializes gate state changes with onDestroy so no CLOSE can trail the final OPEN. */
    private val outputGateLock = Any()
    /** Set at the start of onDestroy so late microphone/A2DP callbacks cannot resubmit work. */
    @Volatile
    private var serviceDestroyed = false
    /**
     * Single FIFO worker for output gate UDP commands. They must be sent off
     * the main thread (Android throws NetworkOnMainThreadException for a
     * synchronous DatagramSocket send there), yet close must always reach Rust
     * before a later open. A single-thread executor gives both guarantees.
     */
    private val outputGateExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AudioGoOutputGate").apply { isDaemon = true }
    }
    /**
     * Single FIFO worker for native media commands (pause/resume/disconnect/route).
     * Rapid glasses double-taps used to launch concurrent coroutines on the IO
     * pool, so RESUME could reach Rust before the STOP_STREAM it was meant to
     * follow. One thread keeps submission order; UDP sends are non-blocking.
     */
    private val mediaCommandExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AudioGoMediaCommand").apply { isDaemon = true }
    }
    /** Elapsed-realtime when the current post-mic A2DP protection started. */
    private var a2dpHoldStartedAt = 0L
    /** A route callback arrived while the recovery hold was active and must be retried after release. */
    private var outputRouteDeferredByHold = false
    /** Main-thread invariant guard: no closed output gate may outlive capture + recovery hold. */
    private var outputGateWatchdogRunnable: Runnable? = null
    private var mediaButtonReclaimRunnable: Runnable? = null
    private var screenOffReceiver: BroadcastReceiver? = null
    private var audioPlaybackCallback: AudioManager.AudioPlaybackCallback? = null
    /**
     * True only after another app's USAGE_MEDIA playback has stayed active
     * long enough to be real (not our own pause/reclaim transition), while
     * AudioGo is paused. Dropping MediaStyle then keeps HyperOS from falling
     * back to AudioGo's paused card after the other app pauses. Paused AudioGo
     * by itself always keeps its own MediaStyle player card.
     */
    private var yieldedToOtherMedia = false
    private var mediaYieldCheckRunnable: Runnable? = null
    /** Elapsed time when AudioGo last entered paused; resets only on play->pause. */
    private var pausedAtElapsed = 0L
    /** First time a candidate other-app playback config was seen while paused. */
    private var pausedYieldCandidateAt = 0L
    /** First time other-media playback looked stopped while our card was yielded. */
    private var pausedYieldRestoreCandidateAt = 0L
    /** Ignore playback-config callbacks caused by our own pause/reclaim track. */
    private var suppressYieldUntilElapsed = 0L
    /** True around our own silent AudioTrack used to reclaim the media-button route. */
    @Volatile private var mediaButtonReclaimTrackActive = false
    /** Last non-zero STREAM_MUSIC index seen in normal mode, for route-return recovery. */
    private var lastPositiveMediaVolume = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var highPerfWifiLock: WifiManager.WifiLock? = null
    private var lowLatencyWifiLock: WifiManager.WifiLock? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    @Volatile
    private var isPlayingState = true
        set(value) {
            field = value
            playingNow = value
        }

    /** Read by MainActivity's notification-open resume loop on a worker thread. */
    fun isPlayingNow(): Boolean = isPlayingState
    /** Pure focus-interruption guard; see AudioFocusGuard. */
    private val audioFocusGuard = AudioFocusGuard()
    /** True while this service owns an AudioFocusRequest. */
    private var audioFocusHeld = false
    /** Pending re-acquisition of focus after an AUDIOFOCUS_LOSS pause. */
    private var focusRecoveryRunnable: Runnable? = null
    private var focusRecoveryStartedAt = 0L
    private var focusRecoveryWaitingLogged = false
    /**
     * Monotonic token for native playback commands. A backend RESUME result is
     * only allowed to roll the optimistic PLAYING state back when it still
     * belongs to the latest transition (a newer pause/resume/stop wins).
     */
    private var mediaControlEpoch = 0L

    /**
     * True while the PC is only sending silence and Rust suspended the output
     * stream without ending the network session. Keeps playback locks held so
     * the stream wakes as soon as PC audio returns, but mirrors PAUSED to the
     * MediaSession so a glasses double-tap is still delivered as PLAY.
     */
    private var sourceIdle = false

    /**
     * True after a PC-only link drop (reboot / app restart) while Wi-Fi is
     * still up. Keeps the foreground service, wake/Wi-Fi/multicast locks and
     * MediaSession PLAYING so the phone does not auto-pause; the notification
     * says it is reconnecting. Cleared on Playing/Paused/SourceIdle/Stopped.
     */
    private var reconnecting = false

    /** Independent phone -> PC microphone capture; null while the feature is off. */
    @Volatile private var microphoneCapture: MicrophoneCapture? = null

    @Volatile private var lastMicrophoneReleaseAt: Long = 0L

    /** Owns automatic-microphone state, UDP listener and demand/start timers. */
    private val autoMic: AutoMicCoordinator by lazy { AutoMicCoordinator(autoMicHost) }

    /** True once the user hits Disconnect; then a stop really releases everything. */
    private var disconnectRequested = false

    /** Fires [IDLE_RETENTION_MS] after the stream went dormant. */
    private var idleStopRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        NativeBridge.register(applicationContext)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        lastPositiveMediaVolume = getSharedPreferences("gemacast_volume", MODE_PRIVATE)
            .getInt("last_media_volume", 0)
        val initialVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (audioManager.mode == AudioManager.MODE_NORMAL && initialVolume > 0) {
            lastPositiveMediaVolume = initialVolume
            getSharedPreferences("gemacast_volume", MODE_PRIVATE)
                .edit().putInt("last_media_volume", initialVolume).apply()
        }
        createNotificationChannel()
        registerOutputDeviceCallback()
        registerScreenOffReceiver()
        registerAudioPlaybackCallback()
        resetOutputGateOnServiceCreate()
    }

    /**
     * A fresh service instance owns no microphone capture, so any Rust gate
     * state left over from a previous service instance in the same process
     * must be reset to open before this instance can play audio.
     */
    private fun resetOutputGateOnServiceCreate() {
        outputGateClosedForMic = false
        submitOutputGate(allowAfterDestroy = true) {
            val sent = sendUdpCommandNow("OUTPUT_UNMUTE_AFTER_MIC")
            Log.i("GemaCastMic", "AudioGo output gate reset OPEN on service create (sent=$sent)")
        }
    }

    private fun registerAudioPlaybackCallback() {
        if (audioPlaybackCallback != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val callback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                val now = SystemClock.elapsedRealtime()
                // Ignore config churn caused by our own pause/reclaim track. Do not
                // decide during the settle window: the audio server may still list
                // our own stream for a moment after it was paused, which used to
                // make every pause look like "another app is playing" and strip the
                // paused AudioGo player card.
                if (mediaButtonReclaimTrackActive || now < suppressYieldUntilElapsed) {
                    if (!isPlayingState && !yieldedToOtherMedia) {
                        val remaining = maxOf(300L, suppressYieldUntilElapsed - now)
                        schedulePausedYieldCheck("playback_changed_self_track", remaining)
                    }
                    if (yieldedToOtherMedia && !isPlayingState && mediaSession != null) {
                        scheduleMediaButtonReclaim("other_media_stopped", 900L)
                    }
                    return
                }
                // Only a paused/idle AudioGo yields. While playing we own the card.
                if (!isPlayingState && !yieldedToOtherMedia) {
                    schedulePausedYieldCheck("playback_changed", 250L)
                }
                if (yieldedToOtherMedia && !isPlayingState && mediaSession != null) {
                    // Music paused: reclaim the headset/media-button route the
                    // same way screen-off and reconnect already do, so a glasses
                    // double-tap still reaches AudioGo. The delayed runnable
                    // re-checks active playback itself, because the config list
                    // may still contain the pausing app inside this callback.
                    scheduleMediaButtonReclaim("other_media_stopped", 600L)
                }
            }
        }
        try {
            audioManager.registerAudioPlaybackCallback(callback, outputRouteHandler)
            audioPlaybackCallback = callback
        } catch (error: Exception) {
            Log.w(MEDIA_KEY_TAG, "playback callback register failed: ${error.message}")
        }
    }

    private fun schedulePausedYieldCheck(reason: String, delayMs: Long) {
        mediaYieldCheckRunnable?.let(outputRouteHandler::removeCallbacks)
        val runnable = Runnable {
            mediaYieldCheckRunnable = null
            evaluatePausedYield(reason)
        }
        mediaYieldCheckRunnable = runnable
        outputRouteHandler.postDelayed(runnable, delayMs)
    }

    private fun hasActiveOtherMediaPlayback(): Boolean = try {
        audioManager.activePlaybackConfigurations.any {
            it.audioAttributes?.usage == AudioAttributes.USAGE_MEDIA
        }
    } catch (_: Exception) {
        false
    }

    private fun evaluatePausedYield(reason: String) {
        if (serviceDestroyed || isPlayingState) return
        val now = SystemClock.elapsedRealtime()
        if (yieldedToOtherMedia) {
            // Safety net for ROMs/audio-server states that skip the playback
            // callback. Requiring the absence of other media across a full
            // confirmation window (plus the recheck inside reclaim) prevents a
            // brief gap between tracks/ads from flashing our card back.
            if (hasActiveOtherMediaPlayback()) {
                pausedYieldRestoreCandidateAt = 0L
                schedulePausedYieldCheck("yielded_recheck", PAUSED_YIELD_RECHECK_MS)
                return
            }
            if (pausedYieldRestoreCandidateAt == 0L) {
                pausedYieldRestoreCandidateAt = now
                schedulePausedYieldCheck("yielded_restore_confirm", PAUSED_YIELD_CONFIRM_MS)
                return
            }
            val remainingConfirmMs = PAUSED_YIELD_CONFIRM_MS - (now - pausedYieldRestoreCandidateAt)
            if (remainingConfirmMs > 0L) {
                schedulePausedYieldCheck("yielded_restore_confirm", remainingConfirmMs)
                return
            }
            pausedYieldRestoreCandidateAt = 0L
            scheduleMediaButtonReclaim("yielded_recheck", 0L)
            schedulePausedYieldCheck("yielded_recheck", PAUSED_YIELD_RECHECK_MS)
            return
        }
        val settleUntil = maxOf(pausedAtElapsed + PAUSED_YIELD_SETTLE_MS, suppressYieldUntilElapsed)
        if (now < settleUntil) {
            schedulePausedYieldCheck(reason, settleUntil - now)
            return
        }
        val usages = try {
            audioManager.activePlaybackConfigurations
                .mapNotNull { it.audioAttributes?.usage }
        } catch (_: Exception) {
            emptyList()
        }
        // Public activePlaybackConfigurations only includes actively playing,
        // unmuted players, so a cleanly paused AudioGo stream is absent. Requiring
        // the config to stay active for a confirmation window still filters out
        // transient teardown/reclaim churn and a pausing app's lingering entry.
        val hasActiveMediaPlayback = usages.any { it == AudioAttributes.USAGE_MEDIA }
        if (!hasActiveMediaPlayback) {
            pausedYieldCandidateAt = 0L
            pausedYieldRestoreCandidateAt = 0L
            return
        }
        if (pausedYieldCandidateAt == 0L) {
            pausedYieldCandidateAt = now
            pausedYieldRestoreCandidateAt = 0L
            schedulePausedYieldCheck(reason, PAUSED_YIELD_CONFIRM_MS)
            return
        }
        val remainingConfirmMs = PAUSED_YIELD_CONFIRM_MS - (now - pausedYieldCandidateAt)
        if (remainingConfirmMs > 0L) {
            schedulePausedYieldCheck(reason, remainingConfirmMs)
            return
        }
        if (!NotificationUpdatePolicy.shouldYieldPausedCard(
                isPlayingState,
                yieldedToOtherMedia,
                hasActiveMediaPlayback,
            )
        ) {
            return
        }
        if (audioFocusGuard.recoveringFromPermanentLoss) {
            // Real music is playing, not a short ringtone: stop the auto-recovery
            // window so pausing the music never makes AudioGo auto-resume and
            // steal the paused music card back.
            abortPermanentFocusRecovery("other media playing")
        }
        yieldedToOtherMedia = true
        pausedYieldCandidateAt = 0L
        pausedYieldRestoreCandidateAt = 0L
        logMediaKey(
            "yield panel to other media reason=$reason paused=true " +
                "usages=${activePlaybackUsages()}"
        )
        if (mediaSession != null) {
            buildAndShowNotification()
        }
        schedulePausedYieldCheck("yielded_recheck", PAUSED_YIELD_RECHECK_MS)
    }

    // Android routes media keys to the last app that played audio. While AudioGo
    // is dormant and another app (e.g. a video client) played later, the glasses
    // key goes to that app and AudioGo never sees it. Re-publishing our own
    // playback client history when the glasses reconnect or the screen locks
    // (only when no other app is currently playing) reclaims the key route.
    // The media panel itself is never reclaimed here: doing that while paused
    // steals a paused music app's player card.
    private fun registerScreenOffReceiver() {
        if (screenOffReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        scheduleMediaButtonReclaim("screen_off", 600L)
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        // Re-assert media-key routing after unlock, but leave the
                        // system media panel with whichever app last owned it.
                        scheduleMediaButtonReclaim("user_present", 900L)
                    }
                }
            }
        }
        screenOffReceiver = receiver
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    /**
     * Makes AudioGo's MediaSession the top entry of the system media panel again
     * while AudioGo is actively playing.
     *
     * MediaSessionStack moves whichever session last published a playback state to
     * the top. Publishing while AudioGo is paused/dormant is exactly what stole a
     * paused music app's player card (and rebuilt the notification every 15 s in
     * 4.2). Never republish in those states: if another app owns the panel, leave
     * it there; if AudioGo still owns it, its existing PAUSED state stays enough
     * for the glasses double-tap. Playing transitions already publish state in
     * [updatePlaybackState].
     */
    fun reclaimMediaPanel(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            outputRouteHandler.post { reclaimMediaPanel(reason) }
            return
        }
        val session = mediaSession ?: return
        if (!NotificationUpdatePolicy.shouldReclaimMediaPanel(isRunning, isPlayingState, sourceIdle)) {
            logMediaKey(
                "panel reclaim skipped reason=$reason not_playing " +
                    "running=$isRunning playing=$isPlayingState idle=$sourceIdle"
            )
            return
        }
        session.isActive = true
        publishPlaybackState(session, playing = true)
        buildAndShowNotification()
        logMediaKey("panel reclaim reason=$reason playing=true running=true")
    }

    private fun scheduleMediaButtonReclaim(reason: String, delayMs: Long) {
        // Paused sessions deliberately keep isRunning=true (the notification is
        // still a foreground service), so only the playing state blocks reclaim.
        if (isPlayingState || mediaSession == null) return
        mediaButtonReclaimRunnable?.let(outputRouteHandler::removeCallbacks)
        val runnable = Runnable {
            mediaButtonReclaimRunnable = null
            if (isPlayingState || mediaSession == null) return@Runnable
            val otherMediaPlaying = hasActiveOtherMediaPlayback()
            if (NotificationUpdatePolicy.shouldRestorePausedMediaStyle(
                    isPlayingState,
                    yieldedToOtherMedia,
                    otherMediaPlaying,
                )
            ) {
                yieldedToOtherMedia = false
                pausedYieldCandidateAt = 0L
                pausedYieldRestoreCandidateAt = 0L
                buildAndShowNotification()
                Log.i(MEDIA_KEY_TAG, "paused card restored reason=$reason")
            }
            if (otherMediaPlaying) {
                Log.i(MEDIA_KEY_TAG, "reclaim skipped reason=$reason other_audio=true")
                return@Runnable
            }
            scope.launch(Dispatchers.IO) {
                if (isPlayingState) return@launch
                var track: AudioTrack? = null
                mediaButtonReclaimTrackActive = true
                suppressYieldUntilElapsed = maxOf(
                    suppressYieldUntilElapsed,
                    SystemClock.elapsedRealtime() + SELF_PLAYBACK_SUPPRESS_MS,
                )
                try {
                    val sampleRate = 16000
                    val minBuffer = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    ).coerceAtLeast(320)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(minBuffer)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    val silence = ByteArray(maxOf(320, minBuffer / 2))
                    track.play()
                    track.write(silence, 0, silence.size)
                    Thread.sleep(120L)
                    track.stop()
                    Log.i(MEDIA_KEY_TAG, "reclaim ok reason=$reason")
                } catch (error: Exception) {
                    Log.w(MEDIA_KEY_TAG, "reclaim failed reason=$reason error=${error.message}")
                } finally {
                    try {
                        track?.release()
                    } catch (_: Exception) {
                    }
                    outputRouteHandler.postDelayed({
                        mediaButtonReclaimTrackActive = false
                    }, 800L)
                }
            }
        }
        mediaButtonReclaimRunnable = runnable
        outputRouteHandler.postDelayed(runnable, delayMs)
    }

    // Track output-device additions/removals without exposing any playback state in the UI.
    // Android 26–36 does not expose AAudio's per-stream routing callback; this catches
    // changes to the available output-device set while the Oboe stream remains open.
    private fun outputDeviceDescriptors(): List<OutputDeviceDescriptor> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return emptyList()
        return trackedOutputDeviceDescriptors(
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        )
    }

    private fun trackedOutputDeviceDescriptors(
        outputDevices: Array<out AudioDeviceInfo>
    ): List<OutputDeviceDescriptor> {
        val allSinks = outputDevices.asSequence()
            .filter { it.isSink }
            .map { device ->
                OutputDeviceDescriptor(device.id, device.type, device.address.orEmpty())
            }
            .toList()
        val hasA2dp = outputDevices.any { isA2dpOutputType(it.type) }
        return filterTrackedOutputDevices(
            allSinks,
            modeNormal = audioManager.mode == AudioManager.MODE_NORMAL,
            hasA2dp = hasA2dp,
        )
    }

    private fun registerOutputDeviceCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || outputDeviceCallback != null) return

        // Seed before registration so the initial device inventory is not treated as a route change.
        outputDeviceChangeTracker.update(outputDeviceDescriptors())
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                scheduleOutputDeviceCheck()
                val headsetAdded = addedDevices.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (headsetAdded) {
                    scheduleMediaButtonReclaim("headset_reconnected", 800L)
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (removedDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP } &&
                    A2dpRecoveryHold.isHeld(microphoneCaptureGeneration)
                ) {
                    // If A2DP disappears after we opened the gate early, close it
                    // before AudioPolicy reroutes the live track to the speaker.
                    a2dpEarlyGateOpenRunnable?.let(outputRouteHandler::removeCallbacks)
                    a2dpEarlyGateOpenRunnable = null
                    muteMediaForA2dpRebuild(
                        microphoneCaptureGeneration,
                        "A2DP removed during mic restore",
                    )
                }
                scheduleOutputDeviceCheck()
            }
        }
        outputDeviceCallback = callback
        audioManager.registerAudioDeviceCallback(callback, outputRouteHandler)
    }

    private var a2dpRouteBouncePending = false
    private var a2dpRouteRestoreRunnable: Runnable? = null
    private var a2dpReadyRetryRunnable: Runnable? = null
    private var a2dpBounceVerifyRunnable: Runnable? = null
    private var a2dpRouteSuspendedByBounce = false
    private var a2dpBounceAttempts = 0
    @Volatile private var microphoneCaptureGeneration = 0L

    // Android 12+ real A2DP profile reconnect. AudioManager.setBluetoothA2dpOn()
    // is a no-op there, so the legacy route "bounce" never tore down the A2DP
    // stream: the HAL reported signal while the glasses stayed silent. Hidden
    // but greylisted BluetoothA2dp.connect()/disconnect() perform an actual
    // profile reconnect so the headset rebuilds its playback path.
    private var a2dpProfileProxy: BluetoothProfile? = null
    private var a2dpProfileDevice: BluetoothDevice? = null
    private var a2dpReconnectPending = false
    private var a2dpReconnectAttempts = 0
    private var a2dpReconnectStepRunnable: Runnable? = null
    private var a2dpReconnectVerifyRunnable: Runnable? = null
    private var a2dpRouteReadyRunnable: Runnable? = null
    private var a2dpPostReconnectSettleUntil = 0L
    private var a2dpReconnectToken = 0L
    private var a2dpReconnectReleasedGeneration = 0L
    private var a2dpReconnectAttempt = 0
    private var a2dpReconnectPhase = "idle"
    private var a2dpReconnectPhaseStarted = 0L
    private var a2dpSawDisconnected = false

    private val a2dpProfileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.A2DP) return
            a2dpProfileProxy = proxy
            Log.i("GemaCastMic", "A2DP profile proxy connected")
            if (a2dpReconnectPending && a2dpReconnectPhase == "wait_proxy") {
                scheduleA2dpReconnectTick(a2dpReconnectToken, 0L)
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProfileProxy = null
                Log.w("GemaCastMic", "A2DP profile proxy disconnected")
            }
        }
    }

    private fun scheduleOutputDeviceCheck(delayMs: Long = 550L, force: Boolean = false) {
        if (!force && outputDeviceCheckForcePending) {
            // A forced rebuild is already queued (e.g. right after the A2DP
            // route became ready). Do not let an AudioDeviceCallback replace
            // it with a delayed non-forced check; that check would then be
            // swallowed by the post-reconnect settle window and the player
            // would stay on the dead SCO route (observed in cycle 8).
            Log.i("GemaCastMic", "Output route callback ignored: forced rebuild already queued")
            return
        }
        outputDeviceCheck?.let(outputRouteHandler::removeCallbacks)
        val check = Runnable {
            outputDeviceCheck = null
            outputDeviceCheckForcePending = false
            if (!isRunning) return@Runnable
            // Never rebuild the playback session while a new Bluetooth SCO
            // capture is active or handshaking; that rebuild would bind audio
            // to the SCO endpoint and also add latency to the new microphone
            // start. The next route release will schedule a fresh rebuild.
            val bluetoothMicBusy = microphoneCapture?.isRunning == true &&
                (microphoneInputBluetooth || audioManager.mode != AudioManager.MODE_NORMAL)
            if (bluetoothMicBusy) return@Runnable
            if (!force && (a2dpReconnectPending || a2dpRouteReadyRunnable != null)) {
                Log.i(
                    "GemaCastMic",
                    "Output route change ignored while A2DP reconnect wait active",
                )
                return@Runnable
            }
            val outputDevices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            } else {
                emptyArray()
            }
            val descriptors = trackedOutputDeviceDescriptors(outputDevices)
            val a2dpActive = outputDevices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            }
            val changed = outputDeviceChangeTracker.update(descriptors)
            if (!changed && !force) return@Runnable
            if (!force && changed &&
                SystemClock.uptimeMillis() < a2dpPostReconnectSettleUntil &&
                a2dpActive && audioManager.mode == AudioManager.MODE_NORMAL &&
                !isBluetoothMicBusy()
            ) {
                // A2DP re-enumeration right after our profile reconnect fires
                // AudioDeviceCallback once more. The stream we just rebuilt is
                // already on A2DP; rebuilding again would cut audio for another
                // ~0.3-0.5 s. Ignore only benign churn while A2DP stays active.
                Log.i(
                    "GemaCastMic",
                    "Output route change ignored during post-reconnect A2DP settle",
                )
                return@Runnable
            }

            // Safety net for SCO -> A2DP transitions (our mic and other apps'
            // calls): MIUI restores the media bucket to 0 on the dead SCO route
            // in some races. Restore the last normal positive index before
            // rebuilding playback, and log the exact state for later diagnosis.
            val mediaVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val mediaMuted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            } else false
            val mediaRestoreHeld = A2dpRecoveryHold.isHeld(microphoneCaptureGeneration)
            // Hard-gate our own samples first; never touch system media volume here.
            if (mediaRestoreHeld) {
                muteMediaForA2dpRebuild(microphoneCaptureGeneration, "output route check hold")
            }
            if (audioManager.mode == AudioManager.MODE_NORMAL && a2dpActive) {
                if (mediaRestoreHeld) {
                    // The native output gate stays closed until the rebuilt
                    // stream is bound to A2DP and the recovery hold is released.
                    Log.i(
                        "GemaCastMic",
                        "Media volume $mediaVolume muted=$mediaMuted under A2DP recovery hold; deferring",
                    )
                } else if (mediaVolume > 0) {
                    lastPositiveMediaVolume = mediaVolume
                    getSharedPreferences("gemacast_volume", MODE_PRIVATE)
                        .edit().putInt("last_media_volume", mediaVolume).apply()
                } else if (lastPositiveMediaVolume > 0) {
                    Log.w(
                        "GemaCastMic",
                        "Media volume is 0 after route return (a2dp=$a2dpActive muted=$mediaMuted); " +
                            "restoring index $lastPositiveMediaVolume",
                    )
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        lastPositiveMediaVolume,
                        0,
                    )
                }
            }
            Log.i(
                "GemaCastMic",
                "Output route check changed=$changed force=$force a2dp=$a2dpActive " +
                    "mode=${audioManager.mode} mediaVol=$mediaVolume muted=$mediaMuted " +
                    "lastPositive=$lastPositiveMediaVolume hold=$mediaRestoreHeld " +
                    "devices=" + descriptors.joinToString(",", "[", "]") { "${it.id}:${it.type}" },
            )

            // Rust owns the pending/playing-state decision. Notify it even while paused.
            // The background AudioService rebuilds now or defers until explicit user resume.
            // The restore hold stays in place until the A2DP profile verify (or
            // legacy bounce verify) confirms the rebuilt route is really stable.
            val scoOn = isBluetoothScoActive()
            if (!mediaRestoreHeld || A2dpRoutePolicy.canRebuildPlayback(
                    audioManager.mode == AudioManager.MODE_NORMAL,
                    a2dpActive,
                    scoOn,
                )
            ) {
                outputRouteDeferredByHold = false
                sendUdpCommand("OUTPUT_ROUTE_CHANGED")
            } else {
                outputRouteDeferredByHold = true
                if (scoOn &&
                    A2dpRoutePolicy.isStaleSco(
                        audioManager.mode == AudioManager.MODE_NORMAL,
                        scoOn,
                        isBluetoothMicBusy(),
                    )
                ) {
                    clearStaleBluetoothSco("output route check")
                    scheduleOutputDeviceCheck(220L, force = true)
                }
                Log.i(
                    "GemaCastMic",
                    "Output route rebuild deferred while mic restore hold active: " +
                        "a2dp=$a2dpActive mode=${audioManager.mode} scoOn=$scoOn",
                )
            }
        }
        outputDeviceCheck = check
        outputDeviceCheckForcePending = force
        if (delayMs <= 0L && Looper.myLooper() === outputRouteHandler.looper) {
            // We are already on the route handler; run immediately instead of
            // queueing behind callback traffic (saves ~80 ms on recovery).
            check.run()
        } else {
            outputRouteHandler.postDelayed(check, delayMs)
        }
    }

    private fun scheduleMediaRestoreHoldRelease(
        reason: String,
        delayMs: Long,
        force: Boolean = false,
    ) {
        if (serviceDestroyed) return
        mediaRestoreHoldReleaseRunnable?.let(outputRouteHandler::removeCallbacks)
        val generation = microphoneCaptureGeneration
        val release = Runnable {
            mediaRestoreHoldReleaseRunnable = null
            if (generation != microphoneCaptureGeneration) {
                Log.i("GemaCastMic", "A2DP media restore hold release skipped: newer microphone capture active")
                return@Runnable
            }
            val routeReady = hasA2dpOutput() &&
                audioMode() == AudioManager.MODE_NORMAL &&
                !isBluetoothMicBusy()
            val waitedMs = SystemClock.elapsedRealtime() - a2dpHoldStartedAt
            if (!force && !routeReady && waitedMs < 15_000L) {
                // Route flapped again after the verify (observed on HyperOS 4):
                // keep the native output gate closed instead of reopening it
                // onto a dead A2DP route / the phone speaker, and re-check shortly.
                Log.i(
                    "GemaCastMic",
                    "A2DP recovery hold deferred: route not stable after ${waitedMs} ms",
                )
                scheduleMediaRestoreHoldRelease("deferred: $reason", 500L, force = false)
                return@Runnable
            }
            Log.i(
                "GemaCastMic",
                "A2DP recovery hold releasing (force=$force routeReady=$routeReady waited=${waitedMs}ms): $reason",
            )
            A2dpRecoveryHold.release(reason, generation)
            restoreMediaAfterA2dpRebuild(reason)
            a2dpHoldStartedAt = 0L
            flushDeferredOutputRouteCheckAfterHold(reason)
        }
        mediaRestoreHoldReleaseRunnable = release
        outputRouteHandler.postDelayed(release, delayMs)
        Log.i("GemaCastMic", "A2DP media restore hold release scheduled in ${delayMs} ms: $reason")
    }

    /**
     * A forced route check that ran while the recovery hold deferred the rebuild
     * must not be lost when the hold ends; otherwise the playback track stays on
     * the pre-recovery route even though the gate reopened.
     */
    private fun flushDeferredOutputRouteCheckAfterHold(reason: String) {
        if (!outputRouteDeferredByHold) return
        if (serviceDestroyed || !isRunning) {
            outputRouteDeferredByHold = false
            return
        }
        val bluetoothMicBusy = microphoneCapture?.isRunning == true &&
            (microphoneInputBluetooth || audioMode() != AudioManager.MODE_NORMAL)
        if (bluetoothMicBusy) return
        outputRouteDeferredByHold = false
        Log.i("GemaCastMic", "Retrying deferred output route rebuild after hold release: $reason")
        scheduleOutputDeviceCheck(80L, force = true)
    }

    private fun cancelEarlyOutputGateOpen() {
        a2dpEarlyGateOpenRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpEarlyGateOpenRunnable = null
    }

    /**
     * Open the sample gate shortly after the rebuilt output stream is requested,
     * instead of waiting for the 1.6 s A2DP profile verify. The hold itself stays
     * active until verify, and A2DP removal closes the gate again, so a route flap
     * still cannot leak through the phone speaker.
     */
    private fun scheduleEarlyOutputGateOpen(token: Long, attempt: Int, delayMs: Long = 300L) {
        cancelEarlyOutputGateOpen()
        val runnable = Runnable {
            a2dpEarlyGateOpenRunnable = null
            if (token != a2dpReconnectToken) return@Runnable
            val gen = a2dpReconnectReleasedGeneration
            if (gen != microphoneCaptureGeneration) return@Runnable
            if (!isRunning) return@Runnable
            if (!A2dpRecoveryHold.isHeld(gen)) return@Runnable
            if (isBluetoothMicBusy()) {
                Log.i("GemaCastMic", "A2DP early gate open skipped: Bluetooth mic busy")
                return@Runnable
            }
            val proxy = a2dpProfileProxy
            val device = a2dpProfileDevice
            val state = if (proxy != null && device != null) {
                try { proxy.getConnectionState(device) } catch (_: Exception) { -1 }
            } else -1
            val a2dpActive = hasA2dpOutput()
            val mode = audioMode()
            val scoOn = isBluetoothScoActive()
            val ok = A2dpRoutePolicy.shouldOpenGate(
                profileConnected = state == BluetoothProfile.STATE_CONNECTED,
                a2dpListed = a2dpActive,
                modeNormal = mode == AudioManager.MODE_NORMAL,
                scoOn = scoOn,
                micBusy = isBluetoothMicBusy(),
            )
            if (!ok) {
                Log.i(
                    "GemaCastMic",
                    "A2DP early gate open deferred: state=${a2dpConnectionStateName(state)} " +
                        "a2dp=$a2dpActive mode=$mode scoOn=$scoOn attempt=$attempt",
                )
                return@Runnable
            }
            Log.i(
                "GemaCastMic",
                "A2DP early gate open ok=true state=connected a2dp=true mode=0 " +
                    "attempt=$attempt; hold kept until verify",
            )
            restoreMediaAfterA2dpRebuild("early rebuilt stream on A2DP attempt=$attempt")
        }
        a2dpEarlyGateOpenRunnable = runnable
        outputRouteHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelScheduledMediaRestoreHoldRelease() {
        mediaRestoreHoldReleaseRunnable?.let(outputRouteHandler::removeCallbacks)
        mediaRestoreHoldReleaseRunnable = null
    }

    private fun releaseMediaRestoreHoldNow(reason: String, allowAfterDestroy: Boolean = false) {
        cancelScheduledMediaRestoreHoldRelease()
        A2dpRecoveryHold.release(reason)
        restoreMediaAfterA2dpRebuild(reason, allowAfterDestroy)
        a2dpHoldStartedAt = 0L
        flushDeferredOutputRouteCheckAfterHold(reason)
    }

    /**
     * Single entry point for entering post-mic A2DP recovery. Every acquisition
     * closes the native gate, records the start time once and arms the 20 s
     * safety release, so no path (route callback, mid-capture disconnect,
     * profile retry) can leave the gate closed without a release timer.
     */
    private fun acquireA2dpRecoveryHold(generation: Long, reason: String) {
        if (serviceDestroyed) return
        if (generation != microphoneCaptureGeneration) return
        val alreadyHeld = A2dpRecoveryHold.isHeld(generation)
        A2dpRecoveryHold.hold(generation, reason)
        if (!alreadyHeld || a2dpHoldStartedAt == 0L) {
            a2dpHoldStartedAt = SystemClock.elapsedRealtime()
            scheduleMediaRestoreHoldRelease("safety timeout", 20_000L, force = true)
        }
        muteMediaForA2dpRebuild(generation, reason)
    }

    private fun submitOutputGate(allowAfterDestroy: Boolean = false, task: () -> Unit): Boolean =
        synchronized(outputGateLock) {
            if (serviceDestroyed && !allowAfterDestroy) return false
            try {
                outputGateExecutor.execute {
                    try {
                        task()
                    } catch (error: Exception) {
                        Log.w("GemaCastMic", "Output gate command failed", error)
                    }
                }
                true
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                false
            }
        }

    /**
     * Root fix for the post-mic phone-speaker leak: ask Rust to gate AudioGo's
     * own playback samples to pure zeros for the whole Bluetooth A2DP recovery
     * window, instead of muting system STREAM_MUSIC.
     *
     * Why not system mute: HyperOS 4 keeps separate STREAM_MUSIC volume buckets
     * per output device (A2DP ~30, speaker ~70). setStreamVolume(0) only zeroed
     * the A2DP bucket, and even ADJUST_MUTE (3.5) was reset to unmuted while the
     * A2DP profile was reconnecting, so the old/new AudioTrack still played out
     * of the speaker for ~0.6-0.8 s. Gating the source samples works regardless
     * of routing and never touches other apps' volume (e.g. Douyin).
     */
    private fun muteMediaForA2dpRebuild(generation: Long, reason: String = "A2DP rebuild") {
        if (serviceDestroyed) return
        if (generation != microphoneCaptureGeneration) return
        if (!A2dpRecoveryHold.isHeld(generation)) return
        val changed = !outputGateClosedForMic
        if (!changed) return
        outputGateClosedForMic = true
        // Queue on the single FIFO gate worker: off the main thread, strictly
        // before any later unmute command, normally delivered within a few ms.
        val submitted = submitOutputGate {
            val sent = sendUdpCommandNow("OUTPUT_SILENCE_FOR_MIC")
            Log.i(
                "GemaCastMic",
                "AudioGo output gate CLOSED for mic cleanup " +
                    "(sent=$sent): $reason",
            )
        }
        if (!submitted) {
            outputGateClosedForMic = false
            Log.w("GemaCastMic", "Output gate CLOSE skipped: service/executor stopped")
        } else {
            armOutputGateWatchdog()
        }
    }

    /**
     * Close the native output gate as soon as a microphone capture attempt is
     * about to begin, before any route negotiation can reroute the live track.
     * Works for both glasses and built-in capture without touching system
     * STREAM_MUSIC (HyperOS per-device volume buckets must never be rewritten).
     */
    private fun silenceOutputForMic(generation: Long, reason: String = "microphone capture starting") {
        if (serviceDestroyed) return
        if (generation != microphoneCaptureGeneration) return
        val changed = !outputGateClosedForMic
        outputGateClosedForMic = true
        // Block the capture thread briefly until the gate command has actually
        // been sent, so MODE_IN_COMMUNICATION (set right after this callback)
        // cannot race ahead of the hard mute on devices that reroute faster.
        val sentDone = java.util.concurrent.CountDownLatch(1)
        val submitted = submitOutputGate {
            try {
                val sent = sendUdpCommandNow("OUTPUT_SILENCE_FOR_MIC")
                if (changed) {
                    Log.i(
                        "GemaCastMic",
                        "AudioGo output gate CLOSED before microphone capture " +
                            "(sent=$sent): $reason",
                    )
                }
            } finally {
                sentDone.countDown()
            }
        }
        if (!submitted) {
            if (changed) outputGateClosedForMic = false
            Log.w("GemaCastMic", "Output gate CLOSE skipped before capture: service/executor stopped")
            return
        }
        armOutputGateWatchdog()
        try {
            if (!sentDone.await(80, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                Log.w("GemaCastMic", "Output gate command timed out before microphone capture")
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun restoreMediaAfterA2dpRebuild(reason: String, allowAfterDestroy: Boolean = false) {
        if (serviceDestroyed && !allowAfterDestroy) return
        a2dpRebuildMuteRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpRebuildMuteRunnable = null
        if (!outputGateClosedForMic) return
        val submitted = submitOutputGate(allowAfterDestroy) {
            val sent = sendUdpCommandNow("OUTPUT_UNMUTE_AFTER_MIC")
            Log.i(
                "GemaCastMic",
                "AudioGo output gate OPEN after mic cleanup (sent=$sent): $reason",
            )
        }
        if (submitted) {
            outputGateClosedForMic = false
            cancelOutputGateWatchdog()
        } else {
            // Keep the flag set so a later path can retry the OPEN instead of
            // leaving Rust silenced with Android believing the gate is open.
            Log.w("GemaCastMic", "Output gate OPEN skipped: service/executor stopped")
        }
    }

    /**
     * The native gate can only reopen through an explicit UDP command. This
     * watchdog enforces one invariant on the main thread: a closed gate must
     * belong to an active capture or to a current recovery hold younger than
     * the 25 s hard cap. If neither holds, it releases the hold and opens the
     * gate instead of leaving AudioGo permanently silent.
     */
    private fun armOutputGateWatchdog() {
        if (serviceDestroyed) return
        outputRouteHandler.post {
            if (serviceDestroyed || !outputGateClosedForMic) return@post
            if (outputGateWatchdogRunnable != null) return@post
            val watchdog = object : Runnable {
                override fun run() {
                    if (outputGateWatchdogRunnable !== this) return
                    if (serviceDestroyed || !outputGateClosedForMic) {
                        outputGateWatchdogRunnable = null
                        return
                    }
                    val captureActive = microphoneCapture?.isRunning == true
                    val held = A2dpRecoveryHold.isHeld(microphoneCaptureGeneration)
                    val now = SystemClock.elapsedRealtime()
                    val heldMs = if (a2dpHoldStartedAt > 0L) now - a2dpHoldStartedAt else Long.MAX_VALUE
                    if (captureActive || (held && heldMs < 25_000L)) {
                        outputRouteHandler.postDelayed(this, 1_000L)
                        return
                    }
                    outputGateWatchdogRunnable = null
                    Log.w(
                        "GemaCastMic",
                        "Output gate watchdog releasing stuck gate " +
                            "(capture=$captureActive held=$held heldMs=$heldMs)",
                    )
                    releaseMediaRestoreHoldNow("output gate watchdog")
                }
            }
            outputGateWatchdogRunnable = watchdog
            outputRouteHandler.postDelayed(watchdog, 1_000L)
        }
    }

    private fun cancelOutputGateWatchdog() {
        outputRouteHandler.post {
            outputGateWatchdogRunnable?.let(outputRouteHandler::removeCallbacks)
            outputGateWatchdogRunnable = null
        }
    }

    private fun cancelPendingA2dpBounceForNewCapture() {
        val hadPendingRestore = a2dpRouteRestoreRunnable != null
        val hadReadyRetry = a2dpReadyRetryRunnable != null
        val hadProfileReconnect = a2dpReconnectPending
        cancelScheduledMediaRestoreHoldRelease()
        cancelEarlyOutputGateOpen()
        A2dpRecoveryHold.release("newer microphone capture started")
        restoreMediaAfterA2dpRebuild("newer microphone capture started")
        a2dpHoldStartedAt = 0L
        a2dpRouteRestoreRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpRouteRestoreRunnable = null
        a2dpReadyRetryRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpReadyRetryRunnable = null
        a2dpBounceVerifyRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpBounceVerifyRunnable = null
        a2dpRouteBouncePending = false
        a2dpBounceAttempts = 0
        cancelA2dpProfileReconnect("newer microphone capture started")
        a2dpReconnectAttempts = 0
        if (hadPendingRestore || hadReadyRetry || hadProfileReconnect) {
            Log.i("GemaCastMic", "A2DP recovery cancelled: newer microphone capture started")
        }
    }

    private fun restoreA2dpAfterBuiltinFallback() {
        if (serviceDestroyed) return
        if (a2dpReconnectPending) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            hasBluetoothConnectPermission()
        ) {
            val proxy = a2dpProfileProxy
            val device = a2dpProfileDevice
            if (proxy != null && device != null) {
                val state = try {
                    proxy.getConnectionState(device)
                } catch (_: Exception) { -1 }
                if (state != BluetoothProfile.STATE_CONNECTED) {
                    val ok = invokeA2dpProfileMethod(proxy, "connect", device)
                    Log.i("GemaCastMic", "A2DP profile restored after built-in fallback ok=$ok")
                    scheduleOutputDeviceCheck(600L, force = true)
                    return
                }
            }
        }
        if (!a2dpRouteSuspendedByBounce || a2dpRouteBouncePending) return
        try {
            @Suppress("DEPRECATION")
            audioManager.setBluetoothA2dpOn(true)
        } catch (error: Exception) {
            Log.w("GemaCastMic", "A2DP route restore failed after built-in fallback", error)
        }
        a2dpRouteSuspendedByBounce = false
        Log.i("GemaCastMic", "A2DP media route restored after built-in fallback")
        scheduleOutputDeviceCheck(600L, force = true)
    }

    private fun scheduleA2dpRestoreWatchdog() {
        if (serviceDestroyed) return
        if (!a2dpRouteSuspendedByBounce) return
        outputRouteHandler.postDelayed({
            if (!a2dpRouteSuspendedByBounce || a2dpRouteBouncePending) return@postDelayed
            if (microphoneCapture?.isRunning == true) return@postDelayed
            try {
                @Suppress("DEPRECATION")
                audioManager.setBluetoothA2dpOn(true)
            } catch (_: Exception) {}
            a2dpRouteSuspendedByBounce = false
            Log.i("GemaCastMic", "A2DP media route restored by idle watchdog")
            scheduleOutputDeviceCheck(200L, force = true)
        }, 1_800L)
    }

    private fun audioMode(): Int = try {
        audioManager.mode
    } catch (_: Exception) {
        AudioManager.MODE_NORMAL
    }

    @Suppress("DEPRECATION")
    private fun isBluetoothScoActive(): Boolean = try {
        audioManager.isBluetoothScoOn
    } catch (_: Exception) {
        false
    }

    @Suppress("DEPRECATION")
    private fun clearStaleBluetoothSco(reason: String) {
        try {
            audioManager.stopBluetoothSco()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                audioManager.isBluetoothScoOn = false
            }
        } catch (error: Exception) {
            Log.w("GemaCastMic", "Could not stop stale Bluetooth SCO ($reason)", error)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                audioManager.clearCommunicationDevice()
            } catch (error: Exception) {
                Log.w("GemaCastMic", "Could not clear stale communication device ($reason)", error)
            }
        }
    }

    private fun hasA2dpOutput(): Boolean = try {
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
    } catch (_: Exception) {
        false
    }

    // After HFP/SCO releases, HyperOS can start the A2DP stream in an offloaded
    // state where the HAL reports signal but the glasses stay silent until the
    // Bluetooth link is reconnected. Cycling the media route away from A2DP and
    // back forcibly stops and restarts the A2DP stream without touching pairing.
    // Right after SCO release A2DP or MODE_NORMAL may not be ready yet; poll for
    // it instead of skipping the bounce (which rebuilt AAudio on an uncycled
    // A2DP stream and left the glasses silent).
    private fun bounceBluetoothA2dpRouteAfterMic(
        releasedGeneration: Long,
        resetAttempts: Boolean = true,
    ) {
        if (serviceDestroyed) return
        if (releasedGeneration != microphoneCaptureGeneration) {
            Log.i("GemaCastMic", "A2DP route bounce skipped: newer microphone capture active")
            return
        }
        acquireA2dpRecoveryHold(releasedGeneration, "bluetooth route released")
        if (a2dpRouteBouncePending) return
        if (resetAttempts) a2dpBounceAttempts = 0
        if (a2dpRouteSuspendedByBounce) {
            // A previous bounce was cancelled by a newer capture and left A2DP
            // disabled. Restore it before waiting for the route to reappear.
            try {
                @Suppress("DEPRECATION")
                audioManager.setBluetoothA2dpOn(true)
            } catch (_: Exception) {}
            a2dpRouteSuspendedByBounce = false
        }
        // The A2DP profile handshake (connect + codec config) is the slowest
        // part of the post-mic return (~2.3 s on HyperOS 4). Start it as soon
        // as SCO is torn down instead of first waiting for AudioService to
        // expose an A2DP route (which only happens at the very end of that
        // handshake anyway). waitForA2dpRouteThenRebuild() still gates the
        // output rebuild on the real route, so this only overlaps the wait.
        // (Verified on device: waiting for SCO state 10 before reconnecting
        // delayed the total return from ~3.4 s to ~4.2 s because the profile
        // handshake no longer overlapped SCO teardown.)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            hasBluetoothConnectPermission() &&
            bluetoothAdapterOrNull()?.isEnabled == true
        ) {
            Log.i("GemaCastMic", "SCO released -> starting A2DP profile reconnect immediately")
            startA2dpProfileReconnect(releasedGeneration, resetAttempts)
            return
        }
        val a2dpActive = hasA2dpOutput()
        val mode = audioMode()
        if (!a2dpActive || mode != AudioManager.MODE_NORMAL) {
            Log.i(
                "GemaCastMic",
                "A2DP route not ready after SCO release (a2dp=$a2dpActive mode=$mode); waiting before bounce",
            )
            scheduleA2dpReadyBounce(releasedGeneration, 0L)
            return
        }
        startA2dpRecoveryAfterMic(releasedGeneration)
    }

    private fun scheduleA2dpReadyBounce(releasedGeneration: Long, waitedMs: Long) {
        if (releasedGeneration != microphoneCaptureGeneration) {
            Log.i("GemaCastMic", "A2DP route bounce skipped: newer microphone capture active")
            return
        }
        a2dpReadyRetryRunnable?.let(outputRouteHandler::removeCallbacks)
        val pollMs = 150L
        val timeoutMs = 2_500L
        if (waitedMs >= timeoutMs) {
            a2dpReadyRetryRunnable = null
            if (releasedGeneration != microphoneCaptureGeneration) return
            if (!isRunning) return
            Log.w(
                "GemaCastMic",
                "A2DP route still not ready after ${waitedMs} ms; restoring route without bounce",
            )
            restoreA2dpAfterDeferredTimeout(releasedGeneration)
            return
        }
        val retry = Runnable {
            a2dpReadyRetryRunnable = null
            if (releasedGeneration != microphoneCaptureGeneration) {
                Log.i("GemaCastMic", "A2DP route bounce skipped: newer microphone capture active")
                return@Runnable
            }
            if (!isRunning) return@Runnable
            val a2dpActive = hasA2dpOutput()
            val mode = audioMode()
            if (a2dpActive && mode == AudioManager.MODE_NORMAL) {
                Log.i(
                    "GemaCastMic",
                    "A2DP route ready after ${waitedMs + pollMs} ms; starting post-mic recovery",
                )
                startA2dpRecoveryAfterMic(releasedGeneration)
            } else {
                scheduleA2dpReadyBounce(releasedGeneration, waitedMs + pollMs)
            }
        }
        a2dpReadyRetryRunnable = retry
        outputRouteHandler.postDelayed(retry, pollMs)
    }

    private fun restoreA2dpAfterDeferredTimeout(releasedGeneration: Long) {
        if (releasedGeneration != microphoneCaptureGeneration) return
        if (a2dpRouteRestoreRunnable != null || a2dpRouteBouncePending || a2dpReconnectPending) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            hasBluetoothConnectPermission() &&
            bluetoothAdapterOrNull()?.isEnabled == true
        ) {
            Log.i(
                "GemaCastMic",
                "A2DP route still not ready after wait timeout; trying direct profile reconnect",
            )
            startA2dpProfileReconnect(releasedGeneration)
            return
        }
        try {
            @Suppress("DEPRECATION")
            audioManager.setBluetoothA2dpOn(true)
        } catch (error: Exception) {
            Log.w("GemaCastMic", "A2DP route restore failed after deferred timeout", error)
        }
        a2dpRouteSuspendedByBounce = false
        Log.i("GemaCastMic", "A2DP media route ensured after wait timeout -> output rebuild scheduled in 300 ms")
        scheduleOutputDeviceCheck(300L, force = true)
        scheduleMediaRestoreHoldRelease("A2DP route wait timeout fallback", 1_200L)
    }

    private fun startA2dpRouteBounce(releasedGeneration: Long) {
        if (releasedGeneration != microphoneCaptureGeneration) {
            Log.i("GemaCastMic", "A2DP route bounce skipped: newer microphone capture active")
            return
        }
        acquireA2dpRecoveryHold(releasedGeneration, "A2DP route bounce")
        if (a2dpRouteBouncePending) return
        a2dpRouteBouncePending = true
        a2dpRouteSuspendedByBounce = true
        a2dpBounceAttempts += 1
        val attempt = a2dpBounceAttempts
        Log.i(
            "GemaCastMic",
            "SCO released -> cycling A2DP media route before rebuild (attempt=$attempt)",
        )
        try {
            @Suppress("DEPRECATION")
            audioManager.setBluetoothA2dpOn(false)
        } catch (error: Exception) {
            Log.w("GemaCastMic", "A2DP route bounce could not leave A2DP", error)
        }
        val restore = Runnable {
            a2dpRouteRestoreRunnable = null
            // A newer Bluetooth capture may start inside the 450 ms quiet
            // window, possibly before cancelPendingA2dpBounceForNewCapture()
            // could see this Runnable. Never restore A2DP over that capture:
            // its own route release, built-in fallback or the idle watchdog
            // will bring A2DP back.
            val newerCapture = releasedGeneration != microphoneCaptureGeneration
            val bluetoothMicBusy = newerCapture || (
                microphoneCapture?.isRunning == true &&
                    (microphoneInputBluetooth || audioMode() != AudioManager.MODE_NORMAL)
                )
            if (bluetoothMicBusy) {
                a2dpRouteBouncePending = false
                Log.i(
                    "GemaCastMic",
                    if (newerCapture) "A2DP route bounce skipped: newer microphone capture active"
                    else "A2DP route restore skipped: newer Bluetooth capture active",
                )
                return@Runnable
            }
            try {
                @Suppress("DEPRECATION")
                audioManager.setBluetoothA2dpOn(true)
            } catch (error: Exception) {
                Log.w("GemaCastMic", "A2DP route bounce could not restore A2DP", error)
            }
            a2dpRouteBouncePending = false
            a2dpRouteSuspendedByBounce = false
            Log.i(
                "GemaCastMic",
                "A2DP media route restored -> output rebuild scheduled in 600 ms (attempt=$attempt)",
            )
            scheduleOutputDeviceCheck(600L, force = true)
            scheduleA2dpBounceVerify(releasedGeneration)
        }
        a2dpRouteRestoreRunnable = restore
        outputRouteHandler.postDelayed(restore, 450L)
    }

    private fun scheduleA2dpBounceVerify(releasedGeneration: Long) {
        a2dpBounceVerifyRunnable?.let(outputRouteHandler::removeCallbacks)
        val verify = Runnable {
            a2dpBounceVerifyRunnable = null
            if (releasedGeneration != microphoneCaptureGeneration) {
                Log.i("GemaCastMic", "A2DP post-mic verify skipped: newer microphone capture active")
                return@Runnable
            }
            if (!isRunning) return@Runnable
            if (microphoneCapture?.isRunning == true &&
                (microphoneInputBluetooth || audioMode() != AudioManager.MODE_NORMAL)
            ) {
                return@Runnable
            }
            val a2dpActive = hasA2dpOutput()
            val mode = audioMode()
            val mediaVolume = try {
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            } catch (_: Exception) {
                -1
            }
            val mediaMuted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try { audioManager.isStreamMute(AudioManager.STREAM_MUSIC) } catch (_: Exception) { false }
            } else false
            val scoOn = isBluetoothScoActive()
            val ok = A2dpRoutePolicy.legacyVerifyOk(
                a2dpListed = a2dpActive,
                modeNormal = mode == AudioManager.MODE_NORMAL,
                scoOn = scoOn,
            )
            Log.i(
                "GemaCastMic",
                "A2DP post-mic verify ok=$ok attempt=$a2dpBounceAttempts " +
                    "a2dp=$a2dpActive mode=$mode scoOn=$scoOn " +
                    "mediaVol=$mediaVolume muted=$mediaMuted",
            )
            if (ok) {
                val verifiedAttempt = a2dpBounceAttempts
                a2dpBounceAttempts = 0
                scheduleMediaRestoreHoldRelease(
                    "A2DP post-mic verify ok attempt=$verifiedAttempt",
                    0L,
                )
            } else if (a2dpBounceAttempts < 2) {
                Log.w("GemaCastMic", "A2DP post-mic route not settled; retrying bounce")
                bounceBluetoothA2dpRouteAfterMic(releasedGeneration, resetAttempts = false)
            } else {
                Log.w(
                    "GemaCastMic",
                    "A2DP post-mic verify still not settled after attempt=$a2dpBounceAttempts; " +
                        "rebuilding on current route",
                )
                scheduleOutputDeviceCheck(300L, force = true)
                scheduleMediaRestoreHoldRelease("A2DP legacy verify failed fallback", 1_200L)
            }
        }
        a2dpBounceVerifyRunnable = verify
        outputRouteHandler.postDelayed(verify, 1_600L)
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun bluetoothAdapterOrNull(): BluetoothAdapter? = try {
        (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    } catch (_: Exception) {
        null
    }

    private fun isBluetoothMicBusy(): Boolean =
        microphoneCapture?.isRunning == true &&
            (microphoneInputBluetooth || audioMode() != AudioManager.MODE_NORMAL)

    private fun startA2dpRecoveryAfterMic(releasedGeneration: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (hasBluetoothConnectPermission()) {
                startA2dpProfileReconnect(releasedGeneration)
                return
            }
            Log.w(
                "GemaCastMic",
                "BLUETOOTH_CONNECT not granted; using legacy A2DP rebuild path",
            )
        }
        startA2dpRouteBounce(releasedGeneration)
    }

    private fun cancelA2dpProfileReconnect(reason: String) {
        val hadPending = a2dpReconnectPending ||
            a2dpReconnectStepRunnable != null ||
            a2dpReconnectVerifyRunnable != null
        a2dpReconnectToken += 1
        a2dpReconnectStepRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpReconnectStepRunnable = null
        a2dpReconnectVerifyRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpReconnectVerifyRunnable = null
        a2dpRouteReadyRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpRouteReadyRunnable = null
        cancelEarlyOutputGateOpen()
        a2dpReconnectPending = false
        a2dpReconnectPhase = "idle"
        if (hadPending) {
            Log.i("GemaCastMic", "A2DP profile reconnect cancelled: $reason")
        }
    }

    private fun startA2dpProfileReconnect(
        releasedGeneration: Long,
        resetAttempts: Boolean = true,
    ) {
        if (serviceDestroyed) return
        if (releasedGeneration != microphoneCaptureGeneration) {
            Log.i("GemaCastMic", "A2DP profile reconnect skipped: newer microphone capture active")
            return
        }
        acquireA2dpRecoveryHold(releasedGeneration, "A2DP profile reconnect")
        cancelEarlyOutputGateOpen()
        if (a2dpReconnectPending) return
        if (resetAttempts) a2dpReconnectAttempts = 0
        a2dpReconnectAttempts += 1
        val attempt = a2dpReconnectAttempts
        val adapter = bluetoothAdapterOrNull()
        if (adapter == null || !adapter.isEnabled) {
            Log.w("GemaCastMic", "A2DP profile reconnect unavailable: adapter null/off; rebuilding")
            scheduleOutputDeviceCheck(300L, force = true)
            scheduleMediaRestoreHoldRelease("adapter unavailable fallback", 1_200L)
            return
        }
        a2dpReconnectPending = true
        a2dpReconnectReleasedGeneration = releasedGeneration
        a2dpReconnectAttempt = attempt
        a2dpReconnectToken += 1
        a2dpReconnectPhaseStarted = SystemClock.uptimeMillis()
        a2dpSawDisconnected = false
        val token = a2dpReconnectToken
        Log.i(
            "GemaCastMic",
            "SCO released -> reconnecting A2DP profile before output rebuild " +
                "(attempt=$attempt proxy=${a2dpProfileProxy != null})",
        )
        if (a2dpProfileProxy == null) {
            a2dpReconnectPhase = "wait_proxy"
            val requested = try {
                adapter.getProfileProxy(this, a2dpProfileListener, BluetoothProfile.A2DP)
            } catch (error: Exception) {
                Log.w("GemaCastMic", "A2DP profile proxy request failed", error)
                false
            }
            if (!requested) {
                a2dpReconnectPending = false
                a2dpReconnectPhase = "idle"
                Log.w("GemaCastMic", "A2DP profile proxy not requested; rebuilding on current route")
                scheduleOutputDeviceCheck(300L, force = true)
                scheduleMediaRestoreHoldRelease("proxy unavailable fallback", 1_200L)
                return
            }
            scheduleA2dpReconnectTick(token, 120L)
        } else {
            a2dpReconnectPhase = "prepare"
            scheduleA2dpReconnectTick(token, 0L)
        }
    }

    private fun scheduleA2dpReconnectTick(token: Long, delayMs: Long) {
        a2dpReconnectStepRunnable?.let(outputRouteHandler::removeCallbacks)
        val tick = Runnable {
            a2dpReconnectStepRunnable = null
            stepA2dpProfileReconnect(token)
        }
        a2dpReconnectStepRunnable = tick
        outputRouteHandler.postDelayed(tick, delayMs)
    }

    private fun stepA2dpProfileReconnect(token: Long) {
        if (token != a2dpReconnectToken || !a2dpReconnectPending) return
        val gen = a2dpReconnectReleasedGeneration
        if (gen != microphoneCaptureGeneration) {
            cancelA2dpProfileReconnect("newer microphone capture active")
            return
        }
        if (!isRunning) {
            // Mic cleanup can race app startup before playback connects (observed
            // on 3.7): there is no stream to leak, so cancel the route cycle and
            // release the output hold immediately instead of stalling 20 s.
            cancelA2dpProfileReconnect("service stopped")
            scheduleMediaRestoreHoldRelease("playback not running", 0L, force = true)
            return
        }
        if (isBluetoothMicBusy()) {
            scheduleA2dpReconnectTick(token, 120L)
            return
        }
        val now = SystemClock.uptimeMillis()
        val proxy = a2dpProfileProxy
        if (proxy == null) {
            if (a2dpReconnectPhase != "wait_proxy") {
                a2dpReconnectPhase = "wait_proxy"
                a2dpReconnectPhaseStarted = now
            }
            if (now - a2dpReconnectPhaseStarted > 2_000L) {
                fallbackAfterA2dpProfileReconnect("proxy_timeout")
            } else {
                scheduleA2dpReconnectTick(token, 100L)
            }
            return
        }
        if (a2dpReconnectPhase == "wait_proxy") {
            a2dpReconnectPhase = "prepare"
        }
        when (a2dpReconnectPhase) {
            "prepare" -> {
                val device = try {
                    proxy.connectedDevices.firstOrNull()
                } catch (error: Exception) {
                    Log.w("GemaCastMic", "A2DP connected devices unavailable", error)
                    null
                } ?: a2dpProfileDevice
                if (device == null) {
                    fallbackAfterA2dpProfileReconnect("no_a2dp_device")
                    return
                }
                a2dpProfileDevice = device
                val state = try {
                    proxy.getConnectionState(device)
                } catch (_: Exception) { -1 }
                Log.i(
                    "GemaCastMic",
                    "A2DP profile reconnect start attempt=$a2dpReconnectAttempt " +
                        "state=${a2dpConnectionStateName(state)}",
                )
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    val requested = invokeA2dpProfileMethod(proxy, "disconnect", device)
                    Log.i("GemaCastMic", "A2DP profile disconnect requested ok=$requested")
                    if (!requested) {
                        fallbackAfterA2dpProfileReconnect("disconnect_rejected")
                        return
                    }
                }
                a2dpReconnectPhase = "wait_disconnected"
                a2dpReconnectPhaseStarted = now
                scheduleA2dpReconnectTick(token, 80L)
            }
            "wait_disconnected" -> {
                val device = a2dpProfileDevice
                if (device == null) {
                    fallbackAfterA2dpProfileReconnect("no_a2dp_device")
                    return
                }
                val state = try {
                    proxy.getConnectionState(device)
                } catch (_: Exception) { -1 }
                if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    a2dpSawDisconnected = true
                    Log.i(
                        "GemaCastMic",
                        "A2DP profile disconnected in ${now - a2dpReconnectPhaseStarted} ms",
                    )
                    a2dpReconnectPhase = "connect"
                    scheduleA2dpReconnectTick(token, 30L)
                } else if (a2dpSawDisconnected && state == BluetoothProfile.STATE_CONNECTED) {
                    finishA2dpProfileReconnect(token)
                } else if (now - a2dpReconnectPhaseStarted > 2_000L) {
                    Log.w(
                        "GemaCastMic",
                        "A2DP disconnect timeout state=${a2dpConnectionStateName(state)}",
                    )
                    fallbackAfterA2dpProfileReconnect("disconnect_timeout")
                } else {
                    scheduleA2dpReconnectTick(token, 80L)
                }
            }
            "connect" -> {
                val device = a2dpProfileDevice
                if (device == null) {
                    fallbackAfterA2dpProfileReconnect("no_a2dp_device")
                    return
                }
                val state = try {
                    proxy.getConnectionState(device)
                } catch (_: Exception) { -1 }
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    finishA2dpProfileReconnect(token)
                    return
                }
                if (state == BluetoothProfile.STATE_CONNECTING) {
                    a2dpReconnectPhase = "wait_connected"
                    a2dpReconnectPhaseStarted = now
                    scheduleA2dpReconnectTick(token, 150L)
                    return
                }
                val requested = invokeA2dpProfileMethod(proxy, "connect", device)
                Log.i(
                    "GemaCastMic",
                    "A2DP profile connect requested ok=$requested state=${a2dpConnectionStateName(state)}",
                )
                if (!requested) {
                    fallbackAfterA2dpProfileReconnect("connect_rejected")
                    return
                }
                a2dpReconnectPhase = "wait_connected"
                a2dpReconnectPhaseStarted = now
                scheduleA2dpReconnectTick(token, 150L)
            }
            "wait_connected" -> {
                val device = a2dpProfileDevice
                if (device == null) {
                    fallbackAfterA2dpProfileReconnect("no_a2dp_device")
                    return
                }
                val state = try {
                    proxy.getConnectionState(device)
                } catch (_: Exception) { -1 }
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    Log.i(
                        "GemaCastMic",
                        "A2DP profile connected in ${now - a2dpReconnectPhaseStarted} ms",
                    )
                    finishA2dpProfileReconnect(token)
                } else if (now - a2dpReconnectPhaseStarted > 4_500L) {
                    Log.w(
                        "GemaCastMic",
                        "A2DP reconnect timeout state=${a2dpConnectionStateName(state)}",
                    )
                    fallbackAfterA2dpProfileReconnect("connect_timeout")
                } else {
                    scheduleA2dpReconnectTick(token, 150L)
                }
            }
            else -> scheduleA2dpReconnectTick(token, 100L)
        }
    }

    private fun finishA2dpProfileReconnect(token: Long) {
        if (token != a2dpReconnectToken) return
        a2dpReconnectPending = false
        a2dpReconnectPhase = "done"
        val attempt = a2dpReconnectAttempt
        Log.i(
            "GemaCastMic",
            "A2DP profile reconnect done attempt=$attempt; waiting for A2DP route before output rebuild",
        )
        waitForA2dpRouteThenRebuild(token, attempt, 0L, sawAbsent = false)
    }

    /**
     * The profile can report CONNECTED while AudioService has not yet routed
     * media back to A2DP (observed 1.7-3.1 s later on HyperOS 4). Worse,
     * getDevices(OUTPUTS) can still list the old A2DP entry until AudioService
     * processes our disconnect, so a bare "A2DP is listed" check is a false
     * positive and rebuilding there binds Oboe to the wrong route. Wait until
     * AudioService has first removed A2DP (disconnect handled) and then
     * re-listed it (new connection active), then rebuild exactly once.
     */
    private fun waitForA2dpRouteThenRebuild(
        token: Long,
        attempt: Int,
        waitedMs: Long,
        sawAbsent: Boolean,
    ) {
        if (token != a2dpReconnectToken) return
        val gen = a2dpReconnectReleasedGeneration
        if (gen != microphoneCaptureGeneration) {
            Log.i("GemaCastMic", "A2DP post-reconnect rebuild skipped: newer microphone capture active")
            return
        }
        if (!isRunning) return
        val a2dpListed = hasA2dpOutput()
        val sawAbsentNow = sawAbsent || !a2dpListed
        val mode = audioMode()
        val modeNormal = mode == AudioManager.MODE_NORMAL
        val scoOn = isBluetoothScoActive()
        val micBusy = isBluetoothMicBusy()
        if (A2dpRoutePolicy.isStaleSco(modeNormal, scoOn, micBusy) && waitedMs % 800L == 0L) {
            Log.i(
                "GemaCastMic",
                "Stale Bluetooth SCO still active after mic (waited=${waitedMs}ms); clearing before A2DP rebuild",
            )
            clearStaleBluetoothSco("post-mic A2DP wait")
        }
        if (waitedMs > 0L && waitedMs % 800L == 0L) {
            Log.i(
                "GemaCastMic",
                "A2DP route wait ${waitedMs}ms listed=$a2dpListed sawAbsent=$sawAbsentNow " +
                    "mode=$mode scoOn=$scoOn micBusy=$micBusy",
            )
        }
        if (A2dpRoutePolicy.shouldRebuild(a2dpListed, sawAbsentNow, modeNormal, scoOn, micBusy)) {
            Log.i(
                "GemaCastMic",
                "A2DP route ready after ${waitedMs} ms post-reconnect; rebuilding output",
            )
            a2dpRouteReadyRunnable = null
            a2dpPostReconnectSettleUntil = SystemClock.uptimeMillis() + 2_500L
            scheduleOutputDeviceCheck(0L, force = true)
            scheduleEarlyOutputGateOpen(token, attempt)
            scheduleA2dpProfileVerify(token, attempt, 1_600L)
            return
        }
        val timeoutMs = 3_500L
        if (waitedMs >= timeoutMs) {
            a2dpRouteReadyRunnable = null
            Log.w(
                "GemaCastMic",
                "A2DP route not ready after ${waitedMs} ms post-reconnect " +
                    "(listed=$a2dpListed sawAbsent=$sawAbsentNow mode=$mode scoOn=$scoOn); rebuilding anyway",
            )
            if (A2dpRoutePolicy.isStaleSco(modeNormal, scoOn, micBusy)) {
                clearStaleBluetoothSco("post-mic A2DP wait timeout")
            }
            a2dpPostReconnectSettleUntil = SystemClock.uptimeMillis() + 2_500L
            scheduleOutputDeviceCheck(0L, force = true)
            scheduleEarlyOutputGateOpen(token, attempt)
            scheduleA2dpProfileVerify(token, attempt, 1_200L)
            return
        }
        val pollMs = 40L
        val next = Runnable {
            waitForA2dpRouteThenRebuild(token, attempt, waitedMs + pollMs, sawAbsentNow)
        }
        a2dpRouteReadyRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpRouteReadyRunnable = next
        outputRouteHandler.postDelayed(next, pollMs)
    }

    private fun scheduleA2dpProfileVerify(token: Long, attempt: Int, delayMs: Long = 1_600L) {
        a2dpReconnectVerifyRunnable?.let(outputRouteHandler::removeCallbacks)
        val verify = Runnable {
            a2dpReconnectVerifyRunnable = null
            if (token != a2dpReconnectToken) return@Runnable
            val gen = a2dpReconnectReleasedGeneration
            if (gen != microphoneCaptureGeneration) {
                Log.i("GemaCastMic", "A2DP profile verify skipped: newer microphone capture active")
                return@Runnable
            }
            if (!isRunning) return@Runnable
            val proxy = a2dpProfileProxy
            val device = a2dpProfileDevice
            val state = if (proxy != null && device != null) {
                try { proxy.getConnectionState(device) } catch (_: Exception) { -1 }
            } else -1
            val playing = if (proxy != null && device != null) {
                try {
                    (proxy as? BluetoothA2dp)?.isA2dpPlaying(device) ?: false
                } catch (_: Exception) { false }
            } else false
            val a2dpActive = hasA2dpOutput()
            val mode = audioMode()
            val scoOn = isBluetoothScoActive()
            val mediaVolume = try {
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            } catch (_: Exception) { -1 }
            val mediaMuted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try { audioManager.isStreamMute(AudioManager.STREAM_MUSIC) } catch (_: Exception) { false }
            } else false
            val ok = A2dpRoutePolicy.verifyOk(
                profileConnected = state == BluetoothProfile.STATE_CONNECTED,
                a2dpListed = a2dpActive,
                modeNormal = mode == AudioManager.MODE_NORMAL,
                scoOn = scoOn,
            )
            Log.i(
                "GemaCastMic",
                "A2DP profile verify ok=$ok state=${a2dpConnectionStateName(state)} " +
                    "playing=$playing a2dp=$a2dpActive mode=$mode scoOn=$scoOn " +
                    "mediaVol=$mediaVolume muted=$mediaMuted attempt=$attempt",
            )
            if (ok) {
                a2dpReconnectAttempts = 0
                scheduleMediaRestoreHoldRelease(
                    "A2DP profile verify ok attempt=$attempt",
                    0L,
                )
            } else if (attempt < 2) {
                Log.w("GemaCastMic", "A2DP profile verify not settled; retrying reconnect")
                startA2dpProfileReconnect(gen, resetAttempts = false)
            } else {
                // Never leave the hold/gate waiting on the 20 s safety timeout
                // after the final verify attempt failed: release it through the
                // normal fallback path and rebuild on the current route.
                Log.w(
                    "GemaCastMic",
                    "A2DP profile verify still not settled after attempt=$attempt; rebuilding on current route",
                )
                fallbackAfterA2dpProfileReconnect("profile_verify_failed")
            }
        }
        a2dpReconnectVerifyRunnable = verify
        outputRouteHandler.postDelayed(verify, delayMs)
    }

    private fun fallbackAfterA2dpProfileReconnect(reason: String) {
        Log.w("GemaCastMic", "A2DP profile reconnect failed: $reason; rebuilding on current route")
        val proxy = a2dpProfileProxy
        val device = a2dpProfileDevice
        cancelA2dpProfileReconnect("fallback:$reason")
        if (proxy != null && device != null) {
            val state = try {
                proxy.getConnectionState(device)
            } catch (_: Exception) { -1 }
            if (state != BluetoothProfile.STATE_CONNECTED) {
                invokeA2dpProfileMethod(proxy, "connect", device)
            }
        }
        try {
            @Suppress("DEPRECATION")
            audioManager.setBluetoothA2dpOn(true)
        } catch (_: Exception) {}
        scheduleOutputDeviceCheck(300L, force = true)
        scheduleMediaRestoreHoldRelease("A2DP reconnect failed fallback", 1_200L)
    }

    private fun invokeA2dpProfileMethod(
        proxy: BluetoothProfile,
        methodName: String,
        device: BluetoothDevice,
    ): Boolean {
        return try {
            val method = proxy.javaClass.getMethod(methodName, BluetoothDevice::class.java)
            (method.invoke(proxy, device) as? Boolean) ?: false
        } catch (error: Throwable) {
            val cause = if (error is java.lang.reflect.InvocationTargetException) {
                error.targetException ?: error
            } else {
                error
            }
            Log.w(
                "GemaCastMic",
                "A2DP profile $methodName failed: ${cause.javaClass.simpleName}: ${cause.message}",
            )
            false
        }
    }

    private fun a2dpConnectionStateName(state: Int): String = when (state) {
        BluetoothProfile.STATE_DISCONNECTED -> "disconnected"
        BluetoothProfile.STATE_CONNECTING -> "connecting"
        BluetoothProfile.STATE_CONNECTED -> "connected"
        BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
        else -> "unknown($state)"
    }

    // Creates the media session if this service is not currently holding one.
    // Idempotent — the START branch may arrive repeatedly for one stream.
    private fun playerOpenIntent(): Intent = Intent(this, MainActivity::class.java).apply {
        action = MainActivity.ACTION_OPEN_PLAYER
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
    }

    private fun ensureMediaSession(): MediaSessionCompat {
        mediaSession?.let { return it }
        val openIntent = playerOpenIntent()
        val pendingOpenIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val session = MediaSessionCompat(this, "GemaCastSession").apply {
            // Tapping the system media panel card opens AudioGo, like audio-share's
            // MediaSessionService setSessionActivity(). Without this the card is inert.
            setSessionActivity(pendingOpenIntent)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    resumeFromNativeControl("callback onPlay")
                }

                override fun onPause() {
                    pauseFromNativeControl("callback onPause")
                }

                override fun onStop() {
                    // System media-session teardown (overnight notification
                    // cleanup, OEM reclaim) used to disconnect and kill the
                    // whole process. A screen-off stop is indistinguishable
                    // from that cleanup, so ignore it and keep both playing
                    // state and notification intact; a screen-on stop only
                    // pauses. Only an explicit Disconnect / in-app stop ends
                    // the session.
                    val screenInteractive = isScreenInteractive()
                    if (AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(
                            isRunning,
                            isPlayingState,
                            screenInteractive,
                        )
                    ) {
                        logMediaKey("callback onStop -> pause (never disconnect/exit)")
                        pauseFromNativeControl("callback onStop")
                    } else {
                        logMediaKey(
                            "callback onStop ignored running=$isRunning playing=$isPlayingState screenInteractive=$screenInteractive"
                        )
                        if (!screenInteractive && isRunning && isPlayingState && !serviceDestroyed) {
                            buildAndShowNotification()
                        }
                    }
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
                                pauseFromNativeControl("toggle")
                            } else {
                                resumeFromNativeControl("toggle")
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

    private fun publishPlaybackState(session: MediaSessionCompat, playing: Boolean) {
        mediaStateSequence += 1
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
                // A fresh sequence every publish guarantees MediaSessionStack sees a
                // state change and pushes this session back to the top of the panel,
                // even when PLAYING/PAUSED itself is unchanged (needed after unlock or
                // another app stole the media panel stack during the night).
                .setExtras(Bundle().apply {
                    putLong("audiogo_state_sequence", mediaStateSequence)
                    putLong("audiogo_state_at_ms", System.currentTimeMillis())
                })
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
    }

    private fun updatePlaybackState(playing: Boolean) {
        // No session means no stream: nothing to render, nothing to update.
        val session = mediaSession ?: return
        val wasPlaying = isPlayingState
        isPlayingState = playing
        publishPlaybackState(session, playing)
        if (isRunning) {
            buildAndShowNotification()
        }
        if (!playing) {
            if (wasPlaying || pausedAtElapsed == 0L) {
                pausedAtElapsed = SystemClock.elapsedRealtime()
                pausedYieldCandidateAt = 0L
                pausedYieldRestoreCandidateAt = 0L
            }
            // Keep the paused MediaStyle player card until another app's active
            // playback config persists past the settle + confirmation windows.
            schedulePausedYieldCheck("paused", PAUSED_YIELD_SETTLE_MS)
        } else {
            cancelMediaYieldCheck()
            pausedAtElapsed = 0L
            pausedYieldCandidateAt = 0L
            pausedYieldRestoreCandidateAt = 0L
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
                // A permanent LOSS is not always "another music player took
                // over". MIUI's theme/ringtone preview requests AUDIOFOCUS_GAIN
                // for a short notification sound and Android delivers LOSS to
                // us. Pause output but keep the session and re-acquire focus
                // once the other sound ends; never disconnect here.
                val shouldRecover = audioFocusGuard.onPermanentLoss(isRunning, isPlayingState)
                abandonAudioFocus()
                if (shouldRecover) {
                    logMediaKey(
                        "audio focus LOSS -> pause/recover playing=$isPlayingState " +
                            "mode=${audioManager.mode} musicActive=${audioManager.isMusicActive}"
                    )
                    if (isPlayingState) {
                        // Keep playback locks for the short recovery window so
                        // the retry timer still runs with the screen off.
                        pauseForNativeControl(
                            "audio focus loss",
                            abandonFocus = true,
                            keepPlaybackLocks = true,
                        )
                    }
                    schedulePermanentFocusRecovery()
                } else {
                    // A queued LOSS can arrive just after the user paused and we
                    // abandoned focus. It must not tear down the dormant session.
                    logMediaKey("audio focus LOSS ignored running=$isRunning playing=$isPlayingState")
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // A phone call or strong interruption started: pause locally and
                // remember that WE paused so the matching GAIN can resume it. Do
                // not abandon focus here: Android delivers GAIN to the request we
                // already hold when the interruption finishes.
                if (audioFocusGuard.onTransientLoss(isRunning, isPlayingState)) {
                    pauseForNativeControl("audio focus transient loss", abandonFocus = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Notification sound. Do nothing, just mix over it.
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                // Resume ONLY if a focus-loss callback is what paused us.
                // A manually paused user must never be woken by a stray GAIN.
                if (audioFocusGuard.onGain(isRunning, isPlayingState)) {
                    resumeFromNativeControl("audio focus gain")
                }
            }
        }
    }

    /**
     * Starts the bounded poll that re-acquires focus after an AUDIOFOCUS_LOSS
     * pause. Waiting for other active playback to disappear avoids cutting off
     * a ringtone/notification preview and avoids stealing focus from a real
     * music app that was just started by the user.
     */
    private fun schedulePermanentFocusRecovery() {
        cancelFocusRecovery()
        focusRecoveryStartedAt = SystemClock.elapsedRealtime()
        scheduleFocusRecoveryTick(FOCUS_RECOVERY_POLL_MS)
    }

    private fun scheduleFocusRecoveryTick(delayMs: Long) {
        val runnable = object : Runnable {
            override fun run() {
                focusRecoveryRunnable = null
                if (!audioFocusGuard.recoveringFromPermanentLoss) return
                if (!isRunning || isPlayingState) {
                    if (isPlayingState) audioFocusGuard.onPlayingConfirmed()
                    return
                }
                val elapsed = SystemClock.elapsedRealtime() - focusRecoveryStartedAt
                if (elapsed >= FOCUS_RECOVERY_TIMEOUT_MS) {
                    abortPermanentFocusRecovery("timeout after ${elapsed}ms")
                    return
                }
                val busy = elapsed < FOCUS_RECOVERY_MIN_SETTLE_MS || hasOtherActivePlayback()
                if (busy) {
                    if (elapsed >= FOCUS_RECOVERY_MIN_SETTLE_MS && !focusRecoveryWaitingLogged) {
                        focusRecoveryWaitingLogged = true
                        logMediaKey(
                            "audio focus recovery waiting: mode=${audioManager.mode} " +
                                "musicActive=${audioManager.isMusicActive} " +
                                "usages=${activePlaybackUsages()}"
                        )
                    }
                    scheduleFocusRecoveryTick(FOCUS_RECOVERY_POLL_MS)
                    return
                }
                if (focusRecoveryWaitingLogged) {
                    focusRecoveryWaitingLogged = false
                    logMediaKey("audio focus recovery: other audio ended after ${elapsed}ms")
                }
                when (requestAudioFocus()) {
                    AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                        logMediaKey("audio focus recovery granted after ${elapsed}ms")
                        resumeFromNativeControl("audio focus recovered")
                    }
                    AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                        logMediaKey("audio focus recovery delayed after ${elapsed}ms")
                        val remaining = (FOCUS_RECOVERY_TIMEOUT_MS - elapsed).coerceAtLeast(1L)
                        val timeoutRunnable = Runnable {
                            focusRecoveryRunnable = null
                            abortPermanentFocusRecovery("delayed focus not granted in ${remaining}ms")
                        }
                        focusRecoveryRunnable = timeoutRunnable
                        outputRouteHandler.postDelayed(timeoutRunnable, remaining)
                    }
                    else -> scheduleFocusRecoveryTick(FOCUS_RECOVERY_POLL_MS)
                }
            }
        }
        focusRecoveryRunnable = runnable
        outputRouteHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelFocusRecovery() {
        focusRecoveryRunnable?.let(outputRouteHandler::removeCallbacks)
        focusRecoveryRunnable = null
        focusRecoveryWaitingLogged = false
    }

    private fun abortPermanentFocusRecovery(reason: String) {
        cancelFocusRecovery()
        if (!audioFocusGuard.recoveringFromPermanentLoss) return
        audioFocusGuard.onPermanentRecoveryTimeout()
        abandonAudioFocus()
        // The focus-loss pause kept playback locks for a short recovery
        // window; a real music app won, so return to a normal dormant pause.
        releasePlaybackLocks()
        logMediaKey("audio focus recovery aborted: $reason")
    }

    private fun hasOtherActivePlayback(): Boolean {
        val mode = audioManager.mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) {
            return true
        }
        if (audioManager.isMusicActive) return true
        return try {
            audioManager.activePlaybackConfigurations.any { config ->
                val usage = config.audioAttributes?.usage
                usage != null &&
                    usage != AudioAttributes.USAGE_MEDIA &&
                    usage != AudioAttributes.USAGE_UNKNOWN
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun activePlaybackUsages(): String = try {
        audioManager.activePlaybackConfigurations.joinToString(prefix = "[", postfix = "]") { config ->
            config.audioAttributes?.usage?.toString() ?: "?"
        }
    } catch (_: Exception) {
        "error"
    }

    private fun requestAudioFocus(): Int {
        if (audioFocusHeld) return AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            audioFocusRequest = request
            val result = audioManager.requestAudioFocus(request)
            audioFocusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ||
                result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
            return result
        } else {
            @Suppress("DEPRECATION")
            val result = audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
            audioFocusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            return result
        }
    }

    private fun abandonAudioFocus() {
        val request = audioFocusRequest
        audioFocusRequest = null
        audioFocusHeld = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            request?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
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
        try {
            mediaCommandExecutor.execute {
                try {
                    sendUdpCommandNow(command)
                } catch (e: Exception) {
                    Log.w("GemaCastMic", "UDP command $command failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            Log.w("GemaCastMic", "UDP command $command dropped: service executor stopped")
        }
    }

    /**
     * Sends RESUME with [epoch] from an ephemeral loopback socket and waits
     * asynchronously for Rust's result. Without a WebView, a backend RESUME
     * failure answers FAIL so the optimistic PLAYING state can roll back to
     * PAUSED instead of leaving the panel "playing" with no audio. With a live
     * WebView Rust answers FORWARDED; a frontend failure syncs SYNC_PAUSED back
     * through the normal native sync path instead.
     */
    private fun sendResumeCommand(epoch: Long) {
        try {
            mediaCommandExecutor.execute {
                val port = resolveIpcPort()
                if (port == null) {
                    Log.w("GemaCastMic", "RESUME #$epoch not sent: IPC port unavailable")
                    rollbackResumeFailure(epoch, "RESUME not sent: IPC port unavailable")
                    return@execute
                }
                val socket = try {
                    DatagramSocket(null).apply {
                        bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
                        soTimeout = RESUME_ACK_TIMEOUT_MS
                    }
                } catch (e: Exception) {
                    Log.w(
                        "GemaCastMic",
                        "RESUME #$epoch reply socket failed: ${e.javaClass.simpleName}: ${e.message}",
                    )
                    rollbackResumeFailure(epoch, "RESUME reply socket failed")
                    return@execute
                }
                val message = "RESUME #$epoch"
                try {
                    val data = message.toByteArray()
                    socket.send(DatagramPacket(data, data.size, InetAddress.getByName("127.0.0.1"), port))
                } catch (e: Exception) {
                    Log.w("GemaCastMic", "$message send failed: ${e.javaClass.simpleName}: ${e.message}")
                    try { socket.close() } catch (_: Exception) {}
                    rollbackResumeFailure(epoch, "RESUME send failed")
                    return@execute
                }
                val buffer = ByteArray(128)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    val reply = String(packet.data, 0, packet.length).trim()
                    handleCommandReply(reply)
                    if (reply == "RESUME_RESULT #$epoch ACCEPTED") {
                        // New backend acknowledged; wait for the final OK/FAIL.
                        scope.launch {
                            try {
                                socket.soTimeout = RESUME_REPLY_TIMEOUT_MS
                                val finalPacket = DatagramPacket(ByteArray(128), 128)
                                socket.receive(finalPacket)
                                handleCommandReply(String(finalPacket.data, 0, finalPacket.length).trim())
                            } catch (_: java.net.SocketTimeoutException) {
                                Log.w("GemaCastMic", "RESUME #$epoch final reply timeout")
                                rollbackResumeFailure(epoch, "backend RESUME reply timeout")
                            } catch (e: Exception) {
                                Log.w(
                                    "GemaCastMic",
                                    "RESUME #$epoch final reply failed: ${e.javaClass.simpleName}: ${e.message}",
                                )
                                rollbackResumeFailure(epoch, "RESUME reply failed")
                            } finally {
                                try { socket.close() } catch (_: Exception) {}
                            }
                        }
                    } else {
                        try { socket.close() } catch (_: Exception) {}
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    // Legacy backend only understands the plain RESUME string
                    // and never replies. Fall back instead of leaving the key
                    // dead if an older backend process is still serving IPC.
                    try { socket.close() } catch (_: Exception) {}
                    val sent = sendUdpCommandNow("RESUME")
                    Log.i(
                        "GemaCastMic",
                        "RESUME #$epoch no ACK -> legacy plain RESUME sent=$sent; trusting optimistic state",
                    )
                    if (!sent) rollbackResumeFailure(epoch, "legacy RESUME send failed")
                } catch (e: Exception) {
                    try { socket.close() } catch (_: Exception) {}
                    Log.w(
                        "GemaCastMic",
                        "RESUME #$epoch reply failed: ${e.javaClass.simpleName}: ${e.message}",
                    )
                    rollbackResumeFailure(epoch, "RESUME reply failed")
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            Log.w("GemaCastMic", "RESUME #$epoch dropped: service executor stopped")
        }
    }

    private fun rollbackResumeFailure(epoch: Long, reason: String) {
        outputRouteHandler.post {
            if (epoch != mediaControlEpoch || !isPlayingState || !isRunning) return@post
            logMediaKey("$reason -> rollback PAUSED (seq=$epoch)")
            applyPausedState()
            scheduleIdleStop()
        }
    }

    private fun handleCommandReply(reply: String) {
        val prefix = "RESUME_RESULT #"
        if (!reply.startsWith(prefix)) return
        val rest = reply.substring(prefix.length)
        val separator = rest.indexOf(' ')
        if (separator <= 0) return
        val seq = rest.substring(0, separator).toLongOrNull() ?: return
        val outcome = rest.substring(separator + 1).trim().uppercase()
        outputRouteHandler.post {
            if (seq != mediaControlEpoch || !isPlayingState || !isRunning) return@post
            when (outcome) {
                "FAIL" -> {
                    logMediaKey("backend RESUME failed -> rollback PAUSED (seq=$seq)")
                    applyPausedState()
                    scheduleIdleStop()
                }
                "ACCEPTED", "OK", "FORWARDED" -> logMediaKey("backend RESUME $outcome (seq=$seq)")
            }
        }
    }

    @Synchronized
    private fun resolveIpcPort(): Int? {
        val ipcPortFile = java.io.File(cacheDir, ".ipc_port")
        if (ipcPortFile.exists()) {
            val lastModified = ipcPortFile.lastModified()
            if (cachedIpcPort == null || lastModified > lastIpcPortFileTime) {
                cachedIpcPort = ipcPortFile.readText().trim().toIntOrNull()
                lastIpcPortFileTime = lastModified
            }
        } else {
            cachedIpcPort = null
            lastIpcPortFileTime = 0L
        }
        return cachedIpcPort
    }

    @Synchronized
    private fun sendUdpCommandNow(command: String): Boolean {
        return try {
            val port = resolveIpcPort() ?: return false
            DatagramSocket().use { socket ->
                val data = command.toByteArray()
                val packet = DatagramPacket(data, data.size, InetAddress.getByName("127.0.0.1"), port)
                socket.send(packet)
            }
            true
        } catch (e: Exception) {
            Log.w("GemaCastMic", "UDP command $command failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun foregroundServiceTypes(): Int {
        var types = 0
        if (isRunning || mediaSession != null) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
        // Android 17/HyperOS only lets a background service add the MICROPHONE
        // FGS type if the app already holds it (acquired while visible) or the
        // user just interacted with it. Capture started later from a PC
        // micDemand therefore inherits an already-held type instead of being
        // rejected, silenced by audioserver and yielded as "local app in use".
        val micWork = microphoneActive || microphoneCapture?.isRunning == true ||
            (microphoneAutoArmed && microphoneAutoEnabled)
        val tileTapAt = AudioGoTileService.lastUserInteractionAt
        val recentTileTap = tileTapAt > 0L && SystemClock.elapsedRealtime() - tileTapAt < 5000L
        val micTypeContext = microphoneFgsTypeHeld || MainActivity.isUiVisible || recentTileTap
        if (micWork && micTypeContext && hasMicrophonePermission()) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    private fun startForegroundWithTypes(notification: Notification, types: Int) {
        if (types == 0) return
        // Once the foreground service is up with the same types, update the
        // notification in place. Calling startForeground() again on every
        // play/pause update makes HyperOS rebuild the media notification and
        // collapse the open notification shade while the user taps a button.
        if (!NotificationUpdatePolicy.shouldCallStartForeground(
                foregroundNotificationShown,
                foregroundTypesActive,
                types,
            )
        ) {
            try {
                val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.notify(NOTIFICATION_ID, notification)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return
        }
        val wantsMic = types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0
        fun invoke(foregroundTypes: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, foregroundTypes)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundNotificationShown = true
            foregroundTypesActive = foregroundTypes
        }
        try {
            invoke(types)
            if (wantsMic && !microphoneFgsTypeHeld) {
                microphoneFgsTypeHeld = true
                Log.i("GemaCastMic", "Microphone FGS type held (types=$types)")
            }
        } catch (e: SecurityException) {
            if (wantsMic) microphoneFgsTypeHeld = false
            // Android 14+ rejects adding the microphone FGS type when the
            // service is started from the background. Keep the media-playback
            // foreground notification working instead of dropping it entirely.
            val fallback = types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE.inv()
            if (fallback != 0 && fallback != types) {
                try {
                    invoke(fallback)
                    android.util.Log.w(
                        "GemaCastMic",
                        "Microphone FGS type rejected in background (types=$types); kept foreground types=$fallback",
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

    /**
     * Re-applies the foreground notification while MainActivity is actually in front
     * so the service acquires the MICROPHONE FGS type while Android still allows it.
     * Later background micDemand beacons then reuse that held type.
     */
    fun promoteMicrophoneFgsType(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            outputRouteHandler.post { promoteMicrophoneFgsType(reason) }
            return
        }
        if (microphoneFgsTypeHeld) return
        if (!MainActivity.isUiVisible || !hasMicrophonePermission()) return
        val micWork = microphoneActive || microphoneCapture?.isRunning == true ||
            (microphoneAutoArmed && microphoneAutoEnabled)
        if (!micWork) return
        Log.i(
            "GemaCastMic",
            "Promote microphone FGS type reason=$reason active=$microphoneActive armed=$microphoneAutoArmed running=$isRunning",
        )
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
        } else {
            showMicrophoneOnlyNotification()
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
        // Must keep mediaPlayback alongside MICROPHONE (when we already hold it)
        // so a later background demand reuses the held mic type without dropping the
        // mediaPlayback type that keeps the service foreground.
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (foregroundServiceTypes() and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        startForegroundWithTypes(buildMicrophoneOnlyNotification(), types)
    }

    private fun refreshForegroundNotification() {
        if (serviceDestroyed) return
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
        } else if (microphoneActive || microphoneCapture?.isRunning == true || microphoneAutoArmed) {
            showMicrophoneOnlyNotification()
        } else {
            stopMicrophoneForegroundIfIdle()
        }
    }

    private fun stopMicrophoneForegroundIfIdle() {
        if (serviceDestroyed) return
        if (isRunning || mediaSession != null) {
            buildAndShowNotification()
            return
        }
        if (microphoneAutoArmed && microphoneAutoEnabled) {
            showMicrophoneOnlyNotification()
            return
        }
        try {
            foregroundNotificationShown = false
            foregroundTypesActive = 0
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
        lastMicrophoneReleaseAt = SystemClock.elapsedRealtime()
        val capture = microphoneCapture
        microphoneCapture = null
        try { capture?.stop() } catch (_: Exception) {}
        resetMicrophoneState()
        scheduleA2dpRestoreWatchdog()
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

        microphoneCaptureGeneration += 1
        val captureGeneration = microphoneCaptureGeneration
        cancelPendingA2dpBounceForNewCapture()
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
            authTokenProvider = { MicrophoneAutoStore.sessionToken(applicationContext) },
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
                    autoMic.onCaptureError()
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
                    if (!bluetooth) {
                        outputRouteHandler.post { restoreA2dpAfterBuiltinFallback() }
                    }
                }
            },
            onMicOutputGateClose = {
                silenceOutputForMic(captureGeneration, "microphone capture starting")
            },
            onMicOutputGateAbortOpen = {
                if (captureGeneration == microphoneCaptureGeneration) {
                    A2dpRecoveryHold.release(
                        "microphone capture ended without Bluetooth route",
                        captureGeneration,
                    )
                    restoreMediaAfterA2dpRebuild("microphone capture ended without Bluetooth route")
                    flushDeferredOutputRouteCheckAfterHold("microphone capture ended")
                }
            },
            onBluetoothCleanupStarting = {
                if (serviceDestroyed) {
                    Log.i("GemaCastMic", "Bluetooth cleanup callback ignored: service destroyed")
                } else if (captureGeneration != microphoneCaptureGeneration) {
                    Log.i("GemaCastMic", "Bluetooth cleanup callback ignored: newer capture active")
                } else {
                    android.util.Log.i(
                        "GemaCastMic",
                        "Bluetooth post-capture cleanup starting -> early A2DP profile reconnect",
                    )
                    acquireA2dpRecoveryHold(captureGeneration, "bluetooth cleanup starting")
                    outputRouteHandler.post { startA2dpProfileReconnect(captureGeneration) }
                }
            },
            onBluetoothRouteReleased = {
                // MIUI leaves the existing AAudio track attached to the dead SCO
                // endpoint after the Bluetooth microphone stops. Waiting ~800 ms
                // lets A2DP reconnect first; rebuilding after 150 ms (old 1.9)
                // attached the new track to a route that did not exist yet and
                // left the phone silent until the next reconnection.
                android.util.Log.i("GemaCastMic", "Bluetooth route released -> A2DP route cycle before output rebuild")
                // SCO is already torn down here; run on the main handler so the
                // gate close and route recovery run in order without racing.
                val gen = captureGeneration
                if (!serviceDestroyed && gen == microphoneCaptureGeneration) {
                    outputRouteHandler.post { bounceBluetoothA2dpRouteAfterMic(gen) }
                }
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
        val wasAutoStarted = autoMic.onManualStop()
        releaseMicrophoneCapture()
        if (wasAutoStarted && autoMicArmed()) {
            outputRouteHandler.post {
                if (autoMicArmed() && !microphonePcDemand) refreshForegroundNotification()
            }
        }
        stopMicrophoneForegroundIfIdle()
    }

    private fun autoMicArmed(): Boolean = autoMic.snapshot.armed

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun armAutoMicrophone() {
        autoMic.arm()
    }

    private fun disarmAutoMicrophone() {
        autoMic.disarm()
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
        val openIntent = playerOpenIntent()
        val pendingOpenIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = Intent(this, GemaCastService::class.java).apply { action = "USER_DISCONNECT" }
        val pendingDisconnectIntent = PendingIntent.getService(
            this, 1, disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Swiping the MediaStyle player card / notification away delivers this
        // delete intent even when the system does not call MediaSession.onStop.
        // It maps to the same explicit teardown as the tile stop action.
        val dismissIntent = Intent(this, GemaCastService::class.java).apply { action = "USER_DISMISS" }
        val pendingDismissIntent = PendingIntent.getService(
            this, 7, dismissIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val playPauseActionText = if (isPlayingState) "暂停" else "继续播放"
        val playPauseIcon = if (isPlayingState) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseIntent = Intent(this, GemaCastService::class.java).apply { action = if (isPlayingState) "USER_PAUSE" else "USER_RESUME" }
        val pendingPlayPauseIntent = PendingIntent.getService(
            this, 4, playPauseIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AudioGo")
            .setContentText(
                when {
                    reconnecting -> if (microphoneActive) "等待电脑重连 · 麦克风已开启" else "电脑未响应，正在自动重连…"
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
            // Dismissible + deleteIntent mirrors audio-share/Media3: while paused
            // the user can swipe the player card away and it really stops/closes
            // AudioGo. When another app owns the system player card, swiping that
            // card never reaches this notification and leaves AudioGo untouched.
            .setOngoing(false)
            .setDeleteIntent(pendingDismissIntent)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(playPauseIcon, playPauseActionText, pendingPlayPauseIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "断开连接", pendingDisconnectIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        // While paused and another app is playing, omit MediaStyle so HyperOS does
        // not keep offering AudioGo's paused card instead of the music app's card.
        // The ordinary foreground notification, its buttons and the live
        // MediaSession stay available for resume / glasses double-tap / swipe-close.
        if (NotificationUpdatePolicy.shouldAttachMediaStyle(isPlayingState, yieldedToOtherMedia)) {
            builder.setStyle(
                MediaStyle()
                    .setShowActionsInCompactView(0, 1)
                    .setMediaSession(sessionToken)
            )
        }
        val notification = builder.build()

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
            autoMic.clearAutoStarted()
            MicrophoneAutoStore.updateEndpoint(applicationContext, host, port)
            startMicrophoneCapture(host, port, config)
            return START_NOT_STICKY
        }
        if (intent.action == "STOP_MICROPHONE") {
            stopMicrophoneCapture()
            return if (microphoneAutoArmed) START_STICKY else START_NOT_STICKY
        }
        if (intent.action == ACTION_RECLAIM_MEDIA_PANEL) {
            reclaimMediaPanel("command")
            return START_NOT_STICKY
        }
        if (intent?.action == "USER_DISMISS" &&
            AudioGoLifecyclePolicy.shouldIgnoreDismiss(isScreenInteractive())
        ) {
            // The foreground notification cannot be swiped away while the
            // screen is on; a dismiss arriving with the screen off is the
            // system cleaning the panel overnight. Never treat that as the
            // user closing AudioGo — keep the service, session and process.
            android.util.Log.i(
                MEDIA_KEY_TAG,
                "USER_DISMISS ignored while screen off (system cleanup) " +
                    "running=$isRunning session=${mediaSession != null}"
            )
            if (!serviceDestroyed && (isRunning || mediaSession != null)) {
                buildAndShowNotification()
            }
            return START_NOT_STICKY
        }

        if (intent?.action == "SYNC_SOURCE_IDLE") {
            if (isRunning) {
                sourceIdle = true
                reconnecting = false
                mediaControlEpoch += 1
                cancelFocusRecovery()
                audioFocusGuard.onStopped()
                abandonAudioFocus()
                // Keep wake/WiFi/multicast locks and the foreground service
                // alive; only mirror PAUSED to MediaSession/notification so the
                // glasses send PLAY on the next double-tap.
                updatePlaybackState(false)
                android.util.Log.i("AudioGoLockTest", "SERVICE event=source-idle running=$isRunning")
            } else {
                android.util.Log.i("AudioGoLockTest", "SERVICE event=source-idle ignored: not running")
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (intent?.action == "SYNC_RECONNECTING") {
            if (mediaSession == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            applyReconnectingState()
            logDebugMulticastLockState("RECONNECTING")
            return START_NOT_STICKY
        }

        val currentState = when {
            !isRunning -> PlaybackState.STOPPED
            isPlayingState -> PlaybackState.PLAYING
            else -> PlaybackState.PAUSED
        }
        val transition = PlaybackStateReducer.reduce(currentState, intent?.action)

        val finalStop = intent?.getBooleanExtra(EXTRA_FINAL, false) == true
        if (intent?.action == "USER_DISCONNECT" || intent?.action == "USER_DISMISS") {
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
            if (command == "RESUME") {
                // Notification / mini-player play uses the same epoch-tagged
                // RESUME as the glasses so a backend failure can roll back.
                logMediaKey("${intent?.action} -> RESUME")
                cancelIdleStop()
                applyPlayingState()
                sendResumeCommand(mediaControlEpoch)
                return START_NOT_STICKY
            }
            sendUdpCommand(command)
            // Rust owns authoritative state when its WebView-backed sync is alive.
            // But a background service often outlives the Activity/WebView (swiped
            // from recents, reclaimed overnight), and then SYNC_* never arrives.
            // Apply the deterministic local state immediately so the next toggle
            // (glasses double-tap / notification) sees the right playing state.
            when (intent?.action) {
                "USER_PAUSE" -> {
                    cancelFocusRecovery()
                    audioFocusGuard.onManualPause()
                    applyPausedState()
                }
                "USER_RESUME" -> applyPlayingState()
                "USER_DISCONNECT" -> stopStreaming()
                "USER_DISMISS" -> {
                    stopStreaming()
                    AudioGoProcessExit.schedule("player_dismissed")
                }
            }
            return START_NOT_STICKY
        }

        if (transition.cleanup) {
            // A stop is not always "done with this app". Pausing, Rust-side
            // teardown, and an idle drop all land here; only an explicit
            // Disconnect (or the retention timer) may release the MediaSession,
            // because the glasses can only wake a session that still exists.
            // A null session means the local Disconnect path already tore it
            // down; don't let the later Rust SYNC_STOPPED resurrect a dormant one.
            if (disconnectRequested || finalStop || mediaSession == null) {
                stopStreaming()
            } else {
                enterDormant()
            }
            return START_NOT_STICKY
        }

        when (transition.state) {
            PlaybackState.PAUSED -> {
                if (mediaSession == null && !isRunning) {
                    // Stale SYNC_PAUSED (or a failed start from a stopped state)
                    // must not leave an empty started service alive with no session.
                    stopSelf()
                    return START_NOT_STICKY
                }
                // A transient loss keeps its AudioFocusRequest so Android can deliver the
                // matching GAIN. A permanent-loss pause (notification/ringtone
                // recovery) already abandoned focus and owns its own retry timer,
                // so neither case abandons again here; its short recovery window
                // also keeps the playback locks so the retry timer survives screen-off.
                val keepFocusForFocusLoss = audioFocusGuard.pausedForFocusLoss
                val keepLocksForFocusRecovery = audioFocusGuard.recoveringFromPermanentLoss
                applyPausedState(
                    abandonFocus = !keepFocusForFocusLoss,
                    releaseLocks = !keepLocksForFocusRecovery,
                )
                scheduleIdleStop()
            }
            PlaybackState.PLAYING -> applyPlayingState()
            PlaybackState.STOPPED -> stopStreaming()
        }
        logDebugMulticastLockState(transition.state.name)
        return START_NOT_STICKY
    }

    // User/MediaSession controls must not wait for the WebView-backed Rust ack:
    // after the Activity is reclaimed there is no WebView to answer, which used
    // to leave isPlayingState stuck at true and turn every double-tap into
    // another STOP_STREAM (audible pause, no way to resume). Rust SYNC_* still
    // overwrites this state when the WebView is alive.
    private fun resumeFromNativeControl(source: String) {
        logMediaKey("$source -> RESUME")
        cancelIdleStop()
        cancelFocusRecovery()
        applyPlayingState()
        sendResumeCommand(mediaControlEpoch)
    }

    private fun pauseFromNativeControl(source: String) {
        cancelFocusRecovery()
        audioFocusGuard.onManualPause()
        pauseForNativeControl(source, abandonFocus = true)
    }

    private fun isScreenInteractive(): Boolean = try {
        (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
    } catch (_: Exception) {
        true
    }

    private fun pauseForNativeControl(
        source: String,
        abandonFocus: Boolean,
        keepPlaybackLocks: Boolean = false,
    ) {
        logMediaKey("$source -> STOP_STREAM")
        sendUdpCommand("STOP_STREAM")
        sourceIdle = false
        applyPausedState(abandonFocus, releaseLocks = !keepPlaybackLocks)
        scheduleIdleStop()
    }

    private fun applyPausedState(abandonFocus: Boolean = true, releaseLocks: Boolean = true) {
        mediaControlEpoch += 1
        sourceIdle = false
        reconnecting = false
        if (abandonFocus) abandonAudioFocus()
        if (releaseLocks) {
            // Playback stops, but discovery/link recovery must still work in
            // the background while this session remains connected and resumable.
            releasePlaybackLocks()
            if (isRunning) acquireMulticastLock()
        }
        updatePlaybackState(false)
    }

    private fun applyPlayingState() {
        cancelFocusRecovery()
        cancelMediaYieldCheck()
        yieldedToOtherMedia = false
        pausedAtElapsed = 0L
        pausedYieldCandidateAt = 0L
        pausedYieldRestoreCandidateAt = 0L
        mediaControlEpoch += 1
        audioFocusGuard.onPlayingConfirmed()
        sourceIdle = false
        reconnecting = false
        isRunning = true
        disconnectRequested = false
        // Auto microphone must be armed by the native service itself,
        // not only by the WebView. After boot restore the Activity is
        // moved to the background immediately; if WebView JS has not
        // called configureAutoMicrophone yet, PC voice input would get
        // no response until the user manually opens AudioGo.
        autoMic.armFromServiceIfNeeded()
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

    /**
     * PC rebooted or AudioGo restarted while Wi-Fi is still connected. Keep
     * the foreground service and wake/Wi-Fi/multicast locks so Presence and
     * auto-resume run promptly with the screen off, and keep MediaSession
     * PLAYING so Android does not show/behave as auto-paused. Audio focus is
     * intentionally not held while there is no PC audio; the next Playing sync
     * re-requests it.
     */
    private fun applyReconnectingState() {
        cancelFocusRecovery()
        cancelMediaYieldCheck()
        cancelIdleStop()
        yieldedToOtherMedia = false
        pausedAtElapsed = 0L
        pausedYieldCandidateAt = 0L
        pausedYieldRestoreCandidateAt = 0L
        mediaControlEpoch += 1
        audioFocusGuard.onStopped()
        abandonAudioFocus()
        sourceIdle = false
        reconnecting = true
        isRunning = true
        disconnectRequested = false
        autoMic.armFromServiceIfNeeded()
        mediaSession?.isActive = true
        acquireWakeLock()
        updatePlaybackState(true)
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
        mediaControlEpoch += 1
        cancelFocusRecovery()
        audioFocusGuard.onStopped()
        abandonAudioFocus()
        isRunning = false
        sourceIdle = false
        reconnecting = false
        releasePlaybackLocks()
        releaseMulticastLock()
        logDebugMulticastLockState("STOPPED")
        isPlayingState = false
        cancelMediaYieldCheck()
        yieldedToOtherMedia = false
        pausedAtElapsed = SystemClock.elapsedRealtime()
        pausedYieldCandidateAt = 0L
        pausedYieldRestoreCandidateAt = 0L
        session.isActive = true
        publishPlaybackState(session, playing = false)
        buildAndShowNotification()
        schedulePausedYieldCheck("dormant", PAUSED_YIELD_SETTLE_MS)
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

    private fun cancelMediaYieldCheck() {
        mediaYieldCheckRunnable?.let(outputRouteHandler::removeCallbacks)
        mediaYieldCheckRunnable = null
    }

    private fun stopStreaming() {
        mediaControlEpoch += 1
        cancelFocusRecovery()
        cancelMediaYieldCheck()
        yieldedToOtherMedia = false
        pausedAtElapsed = 0L
        pausedYieldCandidateAt = 0L
        pausedYieldRestoreCandidateAt = 0L
        audioFocusGuard.onStopped()
        cancelIdleStop()
        releaseMediaRestoreHoldNow("stopStreaming")
        // Explicit disconnect / final teardown ends both directions. Merely pausing
        // playback goes through enterDormant() and leaves the microphone untouched.
        autoMic.onStreamingStopped()
        releaseMicrophoneCapture()
        disconnectRequested = false
        isRunning = false
        isPlayingState = false
        sourceIdle = false
        reconnecting = false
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
        abandonAudioFocus()
        if (microphoneAutoArmed && microphoneAutoEnabled) {
            // Audio streaming ended, but automatic microphone mode still needs
            // the foreground service (and its held microphone type) to listen for
            // the PC's micDemand beacon and to open AudioRecord from the background.
            // Do NOT stopForeground(REMOVE) first: that discards the MICROPHONE
            // FGS type and the next background demand is rejected and silenced.
            showMicrophoneOnlyNotification()
        } else {
            try {
                foregroundNotificationShown = false
                foregroundTypesActive = 0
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
        // Stop accepting late microphone/A2DP callbacks before tearing down.
        // Capture.stop() can finish its Bluetooth cleanup on a worker thread
        // after shutdown(), and an unguarded execute() there would throw
        // RejectedExecutionException or re-close the output gate.
        synchronized(outputGateLock) {
            serviceDestroyed = true
        }
        cancelEarlyOutputGateOpen()
        outputDeviceCallback?.let(audioManager::unregisterAudioDeviceCallback)
        outputDeviceCallback = null
        outputDeviceCheck?.let(outputRouteHandler::removeCallbacks)
        outputDeviceCheck = null
        outputDeviceCheckForcePending = false
        outputRouteDeferredByHold = false
        outputGateWatchdogRunnable?.let(outputRouteHandler::removeCallbacks)
        outputGateWatchdogRunnable = null
        mediaButtonReclaimRunnable?.let(outputRouteHandler::removeCallbacks)
        mediaButtonReclaimRunnable = null
        cancelMediaYieldCheck()
        audioPlaybackCallback?.let { callback ->
            try {
                audioManager.unregisterAudioPlaybackCallback(callback)
            } catch (_: Exception) {
            }
        }
        audioPlaybackCallback = null
        screenOffReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
        }
        screenOffReceiver = null
        cancelIdleStop()
        autoMic.shutdown()
        releaseMediaRestoreHoldNow("service destroyed", allowAfterDestroy = true)
        releaseMicrophoneCapture()
        a2dpRouteRestoreRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpRouteRestoreRunnable = null
        a2dpReadyRetryRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpReadyRetryRunnable = null
        a2dpBounceVerifyRunnable?.let(outputRouteHandler::removeCallbacks)
        a2dpBounceVerifyRunnable = null
        a2dpBounceAttempts = 0
        val pendingA2dpReconnect = a2dpReconnectPending
        cancelA2dpProfileReconnect("service destroyed")
        a2dpReconnectAttempts = 0
        if (pendingA2dpReconnect) {
            val proxy = a2dpProfileProxy
            val device = a2dpProfileDevice
            if (proxy != null && device != null) {
                val state = try {
                    proxy.getConnectionState(device)
                } catch (_: Exception) { -1 }
                if (state != BluetoothProfile.STATE_CONNECTED) {
                    invokeA2dpProfileMethod(proxy, "connect", device)
                }
            }
        }
        a2dpProfileProxy?.let { proxy ->
            try {
                bluetoothAdapterOrNull()?.closeProfileProxy(BluetoothProfile.A2DP, proxy)
            } catch (_: Exception) {}
        }
        a2dpProfileProxy = null
        a2dpProfileDevice = null
        if (a2dpRouteBouncePending || a2dpRouteSuspendedByBounce) {
            a2dpRouteBouncePending = false
            a2dpRouteSuspendedByBounce = false
            try {
                @Suppress("DEPRECATION")
                audioManager.setBluetoothA2dpOn(true)
            } catch (_: Exception) {}
        }
        super.onDestroy()
        isRunning = false
        cancelFocusRecovery()
        audioFocusGuard.onStopped()
        abandonAudioFocus()
        releasePlaybackLocks()
        releaseMulticastLock()
        releaseMediaSession()
        outputRouteHandler.removeCallbacksAndMessages(null)
        outputGateExecutor.shutdown()
        mediaCommandExecutor.shutdownNow()
        scope.cancel()
    }

    // ---- AutoMicHost: narrow bridge between the coordinator and the service ----

    private val autoMicHost = object : AutoMicHost {
        override fun autoMicHandler(): Handler = outputRouteHandler

        override fun autoMicDestroyed(): Boolean = serviceDestroyed

        override fun autoMicHasPermission(): Boolean = hasMicrophonePermission()

        override fun autoMicLoadSettings(): MicrophoneAutoSettings = MicrophoneAutoStore.load(this@GemaCastService)

        override fun autoMicAudioActive(): Boolean = isRunning || mediaSession != null

        override fun autoMicStreamingActive(): Boolean = isRunning && isPlayingState && !reconnecting

        override fun autoMicCaptureRunning(): Boolean = microphoneCapture?.isRunning == true

        override fun autoMicMicrophoneActive(): Boolean = microphoneActive || microphoneCapture?.isRunning == true

        override fun autoMicAudioMode(): Int = audioMode()

        override fun autoMicLastReleaseAt(): Long = lastMicrophoneReleaseAt

        override fun autoMicUpdateEndpoint(host: String, port: Int) {
            MicrophoneAutoStore.updateEndpoint(applicationContext, host, port)
        }

        override fun autoMicStartCapture(host: String, port: Int, config: MicrophoneConfig) {
            startMicrophoneCapture(host, port, config)
        }

        override fun autoMicReleaseCapture() {
            releaseMicrophoneCapture()
        }

        override fun autoMicBuildAndShowNotification() {
            buildAndShowNotification()
        }

        override fun autoMicShowMicrophoneOnlyNotification() {
            showMicrophoneOnlyNotification()
        }

        override fun autoMicStopForegroundIfIdle() {
            stopMicrophoneForegroundIfIdle()
        }

        override fun autoMicRefreshForegroundNotification() {
            refreshForegroundNotification()
        }

        override fun autoMicPublishState(state: AutoMicState) {
            microphoneAutoState = state
        }
    }
}
