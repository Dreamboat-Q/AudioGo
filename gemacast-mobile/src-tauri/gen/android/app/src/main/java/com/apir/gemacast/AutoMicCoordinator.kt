package com.apir.gemacast

import android.os.Handler
import android.os.SystemClock
import android.util.Log

internal interface AutoMicHost {
    fun autoMicHandler(): Handler
    fun autoMicDestroyed(): Boolean
    fun autoMicHasPermission(): Boolean
    fun autoMicLoadSettings(): MicrophoneAutoSettings
    fun autoMicAudioActive(): Boolean
    fun autoMicStreamingActive(): Boolean
    fun autoMicCaptureRunning(): Boolean
    fun autoMicMicrophoneActive(): Boolean
    fun autoMicAudioMode(): Int
    fun autoMicLastReleaseAt(): Long
    fun autoMicUpdateEndpoint(host: String, port: Int)
    fun autoMicStartCapture(host: String, port: Int, config: MicrophoneConfig)
    fun autoMicReleaseCapture()
    fun autoMicBuildAndShowNotification()
    fun autoMicShowMicrophoneOnlyNotification()
    fun autoMicStopForegroundIfIdle()
    fun autoMicRefreshForegroundNotification()
    fun autoMicPublishState(state: AutoMicState)
}

/**
 * The single owner of automatic microphone state and its timers/listener.
 *
 * Previously GemaCastService, MainActivity, the UDP listener thread and two
 * delayed Runnables each read/wrote five bare @Volatile booleans. Now only this
 * class mutates state via [AutoMicTransitions]; every transition is published
 * as an immutable [AutoMicState] snapshot for UI reads. Timers live on the
 * service main handler and demand packets are posted onto it, so all logical
 * transitions run on the same thread (service lifecycle hooks may synchronize
 * through the same lock).
 */
internal class AutoMicCoordinator(private val host: AutoMicHost) {
    companion object {
        const val DEMAND_PORT = 17879
        // PC sends a 50 ms heartbeat while CABLE Output is active and repeats the
        // explicit stop transition. 450 ms is nine missed heartbeats: enough to
        // survive a Wi-Fi hiccup, short enough to release HFP/SCO well under a
        // second even if every stop packet were lost.
        private const val DEMAND_TIMEOUT_MS = 450L
        // A new demand arriving while the previous Bluetooth capture is still
        // releasing SCO/MODE_IN_COMMUNICATION is deferred briefly. Starting it
        // immediately made MicrophoneCapture report "Mic busy", yet the start
        // path had already cancelled the previous A2DP recovery and reopened the
        // output gate — leaving the glasses attached to a dead A2DP stream.
        private const val CLEANUP_GRACE_MS = 900L
        private const val START_RETRY_MS = 120L
        private const val TAG = "GemaCastMic"
    }

    private val lock = Any()
    @Volatile private var state = AutoMicState()
    private var lastDemandAt = 0L

    private var startRetryScheduled = false
    private var startRetryHost: String? = null
    private var startRetryPort = 0
    private var healthCheckScheduled = false
    private var lastListenerRestartAt = 0L

    private val handler: Handler get() = host.autoMicHandler()

    private val healthCheck = object : Runnable {
        override fun run() {
            healthCheckScheduled = false
            if (!state.armed) return
            val now = SystemClock.elapsedRealtime()
            if (!listener.isRunning) {
                lastListenerRestartAt = now
                Log.w(TAG, "Auto microphone listener is not running while armed; rebinding UDP")
                listener.ensureRunning()
            } else if (AutoMicHealthPolicy.shouldRestartListener(
                    nowMs = now,
                    lastAcceptedBeaconAtMs = listener.lastAcceptedBeaconAtMs,
                    lastRestartAtMs = lastListenerRestartAt,
                    armed = state.armed,
                    streamingActive = host.autoMicStreamingActive(),
                )
            ) {
                lastListenerRestartAt = now
                Log.w(
                    TAG,
                    "Auto microphone beacon watchdog: no accepted beacon for " +
                        "${now - listener.lastAcceptedBeaconAtMs} ms while audio is playing; rebinding UDP",
                )
                listener.restart("beacon watchdog")
            }
            scheduleHealthCheck()
        }
    }

    private fun scheduleHealthCheck() {
        if (!state.armed || healthCheckScheduled) return
        healthCheckScheduled = true
        handler.postDelayed(healthCheck, AutoMicHealthPolicy.HEALTH_CHECK_INTERVAL_MS)
    }

    private fun cancelHealthCheck() {
        healthCheckScheduled = false
        handler.removeCallbacks(healthCheck)
    }

    private val demandTimeout = object : Runnable {
        override fun run() {
            val snapshot = state
            if (!snapshot.pcDemand) return
            val remaining = DEMAND_TIMEOUT_MS - (SystemClock.elapsedRealtime() - lastDemandAt)
            if (remaining <= 0L) {
                handleDemand(false, null)
            } else {
                handler.postDelayed(this, remaining)
            }
        }
    }

    private val startRetry = Runnable {
        startRetryScheduled = false
        val targetHost = startRetryHost
        val targetPort = startRetryPort
        if (targetHost.isNullOrBlank() || targetPort <= 0) return@Runnable
        startWhenReady(targetHost, targetPort)
    }

    private val listener = AutoMicDemandListener(
        port = DEMAND_PORT,
        isArmed = { state.armed },
        target = {
            val settings = host.autoMicLoadSettings()
            if (settings.enabled && settings.host.isNotBlank()) {
                AutoMicDemandTarget(settings.pcId, settings.host.trim())
            } else {
                null
            }
        },
        onDemand = { inUse, remoteHost ->
            handler.post { handleDemand(inUse, remoteHost) }
        },
    )

    init {
        host.autoMicPublishState(state)
    }

    val snapshot: AutoMicState get() = state

    private fun update(transform: (AutoMicState) -> AutoMicState): AutoMicState {
        val next = synchronized(lock) {
            val candidate = transform(state)
            if (candidate != state) {
                state = candidate
                host.autoMicPublishState(candidate)
            }
            candidate
        }
        return next
    }

    /** Arm from persisted settings (ARM_AUTO_MIC or sticky restart). */
    fun arm() {
        val settings = host.autoMicLoadSettings()
        val canArm = settings.enabled && settings.host.isNotBlank() && host.autoMicHasPermission()
        update { AutoMicTransitions.arm(it, settings.enabled, canArm) }
        if (!canArm) {
            cancelDemandTimeout()
            cancelStartRetry()
            cancelHealthCheck()
            listener.stop()
            if (host.autoMicAudioActive()) {
                host.autoMicBuildAndShowNotification()
            } else if (host.autoMicMicrophoneActive()) {
                host.autoMicShowMicrophoneOnlyNotification()
            } else {
                host.autoMicStopForegroundIfIdle()
            }
            return
        }
        listener.ensureRunning()
        scheduleHealthCheck()
        if (host.autoMicAudioActive()) {
            host.autoMicBuildAndShowNotification()
        } else {
            host.autoMicShowMicrophoneOnlyNotification()
        }
        Log.i(TAG, "Auto microphone armed for ${settings.host}:${settings.port} pcId=${settings.pcId}")
    }

    fun disarm() {
        val wasAutoStarted = state.autoStarted
        update { AutoMicTransitions.disarm(it) }
        cancelDemandTimeout()
        cancelStartRetry()
        cancelHealthCheck()
        listener.stop()
        if (wasAutoStarted) host.autoMicReleaseCapture()
        if (host.autoMicAudioActive()) {
            host.autoMicBuildAndShowNotification()
        } else {
            host.autoMicStopForegroundIfIdle()
        }
        Log.i(TAG, "Auto microphone disarmed")
    }

    /**
     * Service-start self-arming from persisted settings; returns true when this
     * call armed the microphone. No notification work here: applyPlayingState
     * immediately publishes the playback/notification state afterwards.
     */
    fun armFromServiceIfNeeded(): Boolean {
        val wasArmed = state.armed
        if (!wasArmed) {
            val settings = host.autoMicLoadSettings()
            if (!settings.enabled || settings.host.isBlank() || !host.autoMicHasPermission()) return false
            update { AutoMicTransitions.armFromService(it) }
            Log.i(TAG, "Auto microphone armed by service for ${settings.host}:${settings.port}")
        }
        // Self-heal both an armed coordinator whose UDP thread died and a
        // listener that stayed alive across a PC hot reconnect without a
        // working socket. ensureRunning() is a cheap no-op when healthy.
        if (!listener.isRunning) {
            Log.w(TAG, "Auto microphone listener was not running; rebinding UDP")
        }
        listener.ensureRunning()
        scheduleHealthCheck()
        return !wasArmed
    }

    /** User pressed stop: suppress new heartbeats until the PC releases demand. */
    fun onManualStop(): Boolean {
        val wasAutoStarted = state.autoStarted
        update { AutoMicTransitions.manualStop(it) }
        cancelStartRetry()
        return wasAutoStarted
    }

    /** Explicit disconnect/final teardown: leave armed state but stop auto capture. */
    fun onStreamingStopped() {
        update { AutoMicTransitions.streamingStopped(it) }
        cancelStartRetry()
    }

    fun onCaptureError() {
        update { AutoMicTransitions.started(it, false) }
    }

    fun clearAutoStarted() {
        update { AutoMicTransitions.started(it, false) }
    }

    fun cancelPendingTimers() {
        cancelDemandTimeout()
        cancelStartRetry()
    }

    fun ensureListener() {
        listener.ensureRunning()
    }

    fun stopListener() {
        listener.stop()
    }

    fun shutdown() {
        cancelDemandTimeout()
        cancelStartRetry()
        cancelHealthCheck()
        update { AutoMicTransitions.shutdown(it) }
        listener.stop()
    }

    private fun handleDemand(inUse: Boolean, remoteHost: String?) {
        val current = state
        if (host.autoMicDestroyed() || !current.armed) {
            if (inUse) {
                Log.i(
                    TAG,
                    "PC microphone demand ignored: armed=${current.armed} destroyed=${host.autoMicDestroyed()}",
                )
            }
            return
        }
        if (inUse) {
            val wasDemand = current.pcDemand
            update { AutoMicTransitions.onDemand(it, true) }
            if (!wasDemand) {
                Log.i(
                    TAG,
                    "PC microphone demand received from ${remoteHost ?: "?"} " +
                        "suppressed=${state.suppressed} captureRunning=${host.autoMicCaptureRunning()}",
                )
            }
            lastDemandAt = SystemClock.elapsedRealtime()
            scheduleDemandTimeout()
            if (!remoteHost.isNullOrBlank()) {
                host.autoMicUpdateEndpoint(remoteHost, 17878)
            }
            if (state.suppressed) {
                if (!wasDemand) Log.i(TAG, "Auto microphone demand suppressed until PC releases it")
                return
            }
            maybeStartCapture(remoteHost)
        } else {
            update { AutoMicTransitions.onDemand(it, false) }
            cancelDemandTimeout()
            cancelStartRetry()
            if (current.autoStarted) {
                host.autoMicReleaseCapture()
                host.autoMicRefreshForegroundNotification()
                Log.i(TAG, "PC microphone demand ended -> auto capture stopped")
            }
        }
    }

    private fun maybeStartCapture(remoteHost: String?) {
        val snapshot = state
        if (host.autoMicDestroyed() || !snapshot.armed || !snapshot.pcDemand) return
        if (snapshot.suppressed) return
        if (host.autoMicCaptureRunning()) return
        if (!host.autoMicHasPermission()) return
        val settings = host.autoMicLoadSettings()
        val targetHost = remoteHost?.takeIf { it.isNotBlank() } ?: settings.host
        if (targetHost.isBlank()) return
        val port = if (remoteHost.isNullOrBlank()) settings.port else 17878
        startWhenReady(targetHost, port)
    }

    private fun startWhenReady(targetHost: String, targetPort: Int) {
        val snapshot = state
        if (host.autoMicDestroyed() || !snapshot.armed || !snapshot.pcDemand) return
        if (snapshot.suppressed) return
        if (host.autoMicCaptureRunning()) return
        if (!host.autoMicHasPermission()) return
        // Never cancel an in-flight A2DP/SCO cleanup for a capture that would
        // immediately yield as "Mic busy". Wait for our own audio mode to return
        // to NORMAL (or the short grace to expire) before taking ownership.
        val lastRelease = host.autoMicLastReleaseAt()
        val sinceRelease = SystemClock.elapsedRealtime() - lastRelease
        if (lastRelease > 0L && sinceRelease < CLEANUP_GRACE_MS && host.autoMicAudioMode() != android.media.AudioManager.MODE_NORMAL) {
            if (!startRetryScheduled) {
                Log.i(
                    TAG,
                    "Auto mic start deferred ${START_RETRY_MS} ms: previous Bluetooth cleanup still releasing " +
                        "(sinceRelease=${sinceRelease}ms mode=${host.autoMicAudioMode()})",
                )
            }
            scheduleStartRetry(targetHost, targetPort)
            return
        }
        cancelStartRetry()
        val settings = host.autoMicLoadSettings()
        update { AutoMicTransitions.started(it, true) }
        host.autoMicStartCapture(targetHost, targetPort, settings.config)
        Log.i(TAG, "PC microphone demand -> auto capture started ($targetHost:$targetPort)")
    }

    private fun scheduleDemandTimeout() {
        handler.removeCallbacks(demandTimeout)
        handler.postDelayed(demandTimeout, DEMAND_TIMEOUT_MS)
    }

    private fun cancelDemandTimeout() {
        handler.removeCallbacks(demandTimeout)
    }

    private fun scheduleStartRetry(targetHost: String, targetPort: Int) {
        if (host.autoMicDestroyed() || targetHost.isBlank() || targetPort <= 0) return
        startRetryHost = targetHost
        startRetryPort = targetPort
        if (startRetryScheduled) return
        startRetryScheduled = true
        handler.postDelayed(startRetry, START_RETRY_MS)
    }

    private fun cancelStartRetry() {
        handler.removeCallbacks(startRetry)
        startRetryScheduled = false
        startRetryHost = null
        startRetryPort = 0
    }
}