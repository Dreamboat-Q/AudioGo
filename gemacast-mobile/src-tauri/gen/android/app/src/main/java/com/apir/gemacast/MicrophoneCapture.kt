package com.apir.gemacast

import android.Manifest
import android.bluetooth.BluetoothHeadset
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

internal data class MicrophoneConfig(
    val gainDb: Float = 0f,
    val limiter: Boolean = true,
    val noiseSuppression: Boolean = true,
    val agc: Boolean = true,
    val aec: Boolean = false,
    val inputSource: String = "MIC",
    val autoYield: Boolean = true,
    val autoResume: Boolean = true,
    val preferBluetoothMic: Boolean = true,
)

internal data class MicrophoneEffectsState(
    val noiseSuppression: Boolean,
    val agc: Boolean,
    val aec: Boolean,
)

/**
 * Captures the phone (or connected Bluetooth glasses / headset) microphone as
 * 48 kHz mono PCM16 and sends fixed 20 ms frames to the paired PC over TCP.
 *
 * Local apps always win the microphone. We do not rely on Android merely
 * silencing us while another app records: we watch the list of active
 * recordings (including keyboard voice input, voice messages, VoIP and
 * recorders), Telephony call/ring modes, and our own isClientSilenced() state.
 * Whenever any other app is capturing, AudioGo stops its recorder and lets the
 * local app take the microphone, then automatically resumes once it is free.
 *
 * Bluetooth glasses / headsets are auto-detected from the connected input
 * devices. When present, capture is routed with VOICE_COMMUNICATION and the
 * communication device API (or legacy SCO on older Android), and falls back
 * to the built-in microphone when they disconnect. Platform effects are
 * optional and device-dependent.
 */
internal class MicrophoneCapture(
    context: Context,
    private val host: String,
    private val port: Int,
    private val config: MicrophoneConfig,
    private val authTokenProvider: () -> String,
    private val onError: (String) -> Unit,
    private val onLevel: (Float, Float) -> Unit,
    private val onEffects: (MicrophoneEffectsState) -> Unit,
    private val onConnectionState: (Boolean) -> Unit,
    private val onYield: (Boolean, String?) -> Unit,
    private val onInputDevice: (String, Boolean) -> Unit,
    private val onBluetoothCaptureStarting: () -> Unit = {},
    private val onBluetoothCaptureAborted: () -> Unit = {},
    private val onBluetoothCleanupStarting: () -> Unit = {},
    private val onBluetoothRouteReleased: () -> Unit = {},
) {
    companion object {
        private const val TAG = "GemaCastMic"
        private const val SAMPLE_RATE = 48_000
        private const val FRAME_SAMPLES = 960
        private const val FRAME_BYTES = FRAME_SAMPLES * 2
        private const val YIELD_REASON_LOCAL_APP = "手机上的应用正在使用麦克风"
        private const val YIELD_REASON_CALL = "手机正在通话或响铃"
        private const val LABEL_BUILTIN = "手机内置麦克风"
        private const val LABEL_BLUETOOTH = "蓝牙眼镜/耳机"
        private const val RESUME_POLL_MS = 350L
        private const val YIELD_RETRY_MIN_MS = 800L
        private const val YIELD_RETRY_MAX_MS = 4_000L
        private const val YIELD_STABLE_FREE_MS = 600L
        private const val BLUETOOTH_PROBE_RETRY_MS = 15_000L
        private const val BLUETOOTH_CONNECT_TIMEOUT_MS = 2_200L
        // Only the newest capture may release the shared SCO route or restore
        // media volume. Without this, a quick off/on tap lets the previous
        // capture's end-cue cleanup tear down the new capture's SCO route and
        // swallow its start beep.
        @Volatile private var currentActiveCapture: MicrophoneCapture? = null
    }

    private data class InputRoute(
        val device: AudioDeviceInfo?,
        val name: String,
        val bluetooth: Boolean,
    )

    private data class AudioRouteSnapshot(
        val mode: Int,
        val speakerphoneOn: Boolean,
        val communicationDeviceId: Int?,
        val bluetoothScoOn: Boolean,
    )

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val running = AtomicBoolean(false)
    private val yieldRequested = AtomicBoolean(false)
    private val routeChangeRequested = AtomicBoolean(false)
    private val signalLock = Object()

    @Volatile private var worker: Thread? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var yieldReason: String? = null
    @Volatile private var suppressed = false
    @Volatile private var waitingForResume = false
    @Volatile private var retryNotBefore = 0L
    @Volatile private var suppressedFreeSince = 0L
    @Volatile private var yieldBackoffMs = 0L
    @Volatile private var recordingCallbackRegistered = false
    @Volatile private var deviceCallbackRegistered = false
    @Volatile private var activeRoute: InputRoute? = null
    private var bluetoothRouteActive = false
    private var bluetoothRouteReady = false
    private var scoRequestedByUs = false
    @Volatile private var postCaptureCleanupNotified = false
    private var routeSnapshot: AudioRouteSnapshot? = null
    private var lastBluetoothProbeFailedAt = 0L
    private val ownSessionIds: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** STREAM_MUSIC mute/restore ownership and A2DP hold live in their own class. */
    private val mediaVolume = MicrophoneMediaVolume(
        appContext = appContext,
        audioManager = audioManager,
        tag = TAG,
        isCaptureRunning = { running.get() },
        hasBluetoothOutput = { hasBluetoothOutput() },
    )

    /** Ready/stop cue synthesis and playback live in their own class. */
    private val cuePlayer = MicrophoneCuePlayer(
        tag = TAG,
        builtInSpeakerOutput = { builtInSpeakerOutput() },
        captureReady = { running.get() && !yieldRequested.get() && !suppressed && !waitingForResume },
        superseded = { supersededByNewerCapture() },
        onBluetoothReadyPlayed = { mediaVolume.forceMuteWhileScoAsync() },
    )

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            if (!running.get() || !config.autoYield) return
            val current = recorder
            val reason = conflictReason(current?.audioSessionId, configs)
            if (reason != null) triggerYield(reason)
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            handleAudioDevicesChanged(addedDevices, added = true)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            handleAudioDevicesChanged(removedDevices, added = false)
        }
    }

    val isRunning: Boolean get() = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            running.set(false)
            onError("尚未授予麦克风权限")
            return
        }

        currentActiveCapture = this
        worker = Thread(::captureLoop, "GemaCast-Microphone").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running.set(false)
        waitingForResume = false
        // Closing the socket also cancels a connect() that is still in progress.
        try { socket?.close() } catch (_: Exception) {}
        // AudioRecord.stop() unblocks a pending READ_BLOCKING call on supported devices.
        try { recorder?.stop() } catch (_: Exception) {}
        synchronized(signalLock) { signalLock.notifyAll() }
        worker?.interrupt()
        worker = null
    }

    /** User asked to retry now while yielded to a local app. */
    fun resumeFromYield() {
        if (!running.get()) return
        waitingForResume = false
        suppressed = false
        yieldReason = null
        yieldRequested.set(false)
        retryNotBefore = 0L
        suppressedFreeSince = 0L
        yieldBackoffMs = 0L
        synchronized(signalLock) { signalLock.notifyAll() }
    }

    private fun triggerYield(reason: String) {
        if (!running.get() || !config.autoYield) return
        if (yieldRequested.compareAndSet(false, true)) {
            yieldReason = reason
            // Unblock a connect() / write() in progress; the capture loop sees
            // yieldRequested and releases the AudioRecord within one 20 ms frame.
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    private fun captureLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        registerCallbacks()
        postCaptureCleanupNotified = false
        var bluetoothGateRequested = false
        var activeCueStarted = false
        var stopCuePlayed = false
        var attemptStartedAt = 0L
        try {
            while (running.get()) {
                if (waitingForResume) {
                    synchronized(signalLock) {
                        while (running.get() && waitingForResume) signalLock.wait(500)
                    }
                    continue
                }

                // Check before creating AudioRecord: during a phone call or while
                // another local app records, do not even open a muted recorder.
                if (config.autoYield) {
                    val now = SystemClock.elapsedRealtime()
                    val reason = conflictReason(recorder?.audioSessionId)
                    if (reason != null) {
                        suppressedFreeSince = 0L
                        if (!suppressed) {
                            if (yieldBackoffMs <= 0L) yieldBackoffMs = YIELD_RETRY_MIN_MS
                            retryNotBefore = now + yieldBackoffMs
                            suppressed = true
                            yieldReason = reason
                            onLevel(-96f, -96f)
                            onYield(true, reason)
                            Log.i(TAG, "Mic busy before start ($reason); retry in ${yieldBackoffMs} ms")
                        }
                        if (!config.autoResume) {
                            waitingForResume = true
                            continue
                        }
                        sleepInterruptibly(RESUME_POLL_MS)
                        continue
                    }
                    if (suppressed) {
                        // HyperOS/Android 17 can briefly return an empty recording
                        // list after we release our recorder while keyboard voice
                        // input still holds the mic. Require both backoff and a
                        // stable free window before reopening AudioRecord/SCO;
                        // otherwise AudioGo and the keyboard app fight in a
                        // reconnect + ready-cue loop.
                        if (now < retryNotBefore) {
                            sleepInterruptibly(minOf(100L, retryNotBefore - now))
                            continue
                        }
                        if (suppressedFreeSince == 0L) suppressedFreeSince = now
                        if (now - suppressedFreeSince < YIELD_STABLE_FREE_MS) {
                            sleepInterruptibly(100L)
                            continue
                        }
                    }
                }

                if (suppressed) {
                    suppressed = false
                    yieldReason = null
                    retryNotBefore = 0L
                    suppressedFreeSince = 0L
                    onYield(false, null)
                }
                attemptStartedAt = SystemClock.elapsedRealtime()

                var localRecorder: AudioRecord? = null
                var prebuiltRecorder: AudioRecord? = null
                var prebuildThread: Thread? = null
                var noiseSuppressor: NoiseSuppressor? = null
                var echoCanceler: AcousticEchoCanceler? = null
                var failure: Exception? = null
                var dspState = MicrophoneDspState()
                var preemptedRoute: InputRoute? = null
                var skipBluetoothRoute = false
                var cueStarted = false
                var readyCueAtStart = false
                activeCueStarted = false
                stopCuePlayed = false
                postCaptureCleanupNotified = false
                var adaptiveSession: AdaptiveMicSession? = null
                val bluetoothDevice = if (config.preferBluetoothMic && !bluetoothRouteActive) {
                    discoverBluetoothInput()
                } else {
                    null
                }
                                    try {
                    // Bluetooth glasses microphones need a ~1.1-1.4 s SCO/communication-device
                    // handshake. Android freezes an active built-in AudioRecord during that
                    // handshake (verified in 1.4.8m: read() blocked ~1.3 s), so streaming a
                    // built-in "pre-roll" while SCO came up only produced a false ready cue
                    // followed by ~1 s of swallowed speech. Instead:
                    //   1) press -> immediate short rising "bloop" on A2DP (press acknowledged)
                    //   2) gate AudioGo's playback samples and start the SCO handshake immediately
                    //   3) when SCO is ready, start the glasses recorder and play the short
                    //      1568 Hz ping ("ding") on SCO in parallel. The ping has trailing
                    //      silence so stop()/release cannot cut it before it leaves the
                    //      Bluetooth output buffer.
                    // The ping is the ready signal: capture is already running when it plays,
                    // so speech right after the ping is recorded by the glasses microphone.
                    if (config.preferBluetoothMic && !bluetoothRouteActive && bluetoothDevice != null) {
                        // Do not query audioManager.communicationDevice here: on MIUI
                        // that getter can block 200-450 ms behind AudioService's
                        // volume/route work, and it used to delay every handshake.
                        val handshakeStartedAt = SystemClock.elapsedRealtime()
                        activeCueStarted = true
                        cueStarted = true
                        val bluetoothRoute = InputRoute(
                            bluetoothDevice,
                            bluetoothLabel(bluetoothDevice),
                            true,
                        )
                        // Gate AudioGo playback BEFORE entering communication mode:
                        // setPhoneState reroutes the already-playing AudioTrack from
                        // A2DP to EARPIECE and then BLUETOOTH_SCO_HEADSET instead of
                        // suspending it. Without this the user hears narrowband,
                        // noise-suppressed fragments through the call path for the
                        // entire mic session (2026-12-28 field logs).
                        bluetoothGateRequested = true
                        onBluetoothCaptureStarting()
                        val prebuildAbandoned = AtomicBoolean(false)
                        // Build (but do NOT start) the VOICE_COMMUNICATION
                        // AudioRecord while SCO is still negotiating. Building it
                        // after SCO settles used to block ~250-300 ms on MIUI's
                        // audio route update; startRecording() still happens only
                        // after the route is selected, so there is no early read.
                        bluetoothRouteActive = true
                        val activated = try {
                            activateBluetoothRoute(
                                bluetoothDevice,
                                onNegotiating = {
                                    val t = Thread({
                                        var rec: AudioRecord? = null
                                        try {
                                            rec = createRecorder(bluetoothRoute)
                                            if (!prebuildAbandoned.get() && running.get() && !yieldRequested.get()) {
                                                prebuiltRecorder = rec
                                                rec = null
                                            }
                                        } catch (error: Exception) {
                                            Log.w(TAG, "Bluetooth recorder prebuild failed", error)
                                        } finally {
                                            if (rec != null) try { rec.release() } catch (_: Exception) {}
                                        }
                                    }, "GemaCast-BtRecBuild")
                                    t.isDaemon = true
                                    prebuildThread = t
                                    t.start()
                                },
                            )
                        } catch (error: Exception) {
                            Log.w(TAG, "Bluetooth route activation failed", error)
                            false
                        }
                        prebuildThread?.let { t ->
                            try { t.join(600) } catch (_: InterruptedException) {}
                            if (t.isAlive) {
                                prebuildAbandoned.set(true)
                                prebuiltRecorder = null
                            }
                        }
                        if (running.get() && !yieldRequested.get() && activated) {
                            preemptedRoute = bluetoothRoute
                            activeRoute = bluetoothRoute
                            onInputDevice(bluetoothRoute.name, true)
                            bluetoothRouteReady = true
                            readyCueAtStart = true
                            Log.i(
                                TAG,
                                "Bluetooth route ready after ${SystemClock.elapsedRealtime() - handshakeStartedAt} ms; " +
                                    "ready ping plays with capture; recorderPrebuilt=${prebuiltRecorder != null}",
                            )
                        } else {
                            skipBluetoothRoute = true
                            cueStarted = false
                            activeCueStarted = false
                            bluetoothRouteReady = false
                            prebuildAbandoned.set(true)
                            prebuiltRecorder?.let { try { it.release() } catch (_: Exception) {} }
                            prebuiltRecorder = null
                            if (bluetoothRouteActive) {
                                bluetoothRouteActive = false
                                restoreAudioRoute()
                            }
                            // Ack was already played; restore media so the built-in
                            // fallback's full start cue is audible.
                            mediaVolume.unmuteForCue()
                        }
                    }

                    if (!running.get() || yieldRequested.get()) {
                        cueStarted = false
                        activeCueStarted = false
                        prebuiltRecorder?.let { try { it.release() } catch (_: Exception) {} }
                        prebuiltRecorder = null
                        if (bluetoothRouteActive) {
                            bluetoothRouteActive = false
                            bluetoothRouteReady = false
                            restoreAudioRoute()
                        }
                        mediaVolume.unmuteForCue()
                        throw InterruptedException()
                    }
                    if (preemptedRoute == null && !skipBluetoothRoute && bluetoothDevice != null && !mediaVolume.isMutedByCapture) {
                        mediaVolume.muteForCapture()
                    }
                    val route = preemptedRoute ?: if (skipBluetoothRoute) {
                        val builtInRoute = InputRoute(null, builtInMicName(), false)
                        activeRoute = builtInRoute
                        onInputDevice(builtInRoute.name, false)
                        builtInRoute
                    } else {
                        prepareInputRoute()
                    }
                    if (!cueStarted) {
                        // Both routes start capture first and sound the cue
                        // off-thread; built-in mic used to block 500 ms on its
                        // notification cue before AudioRecord even started.
                        cueStarted = true
                        activeCueStarted = true
                        readyCueAtStart = true
                        if (route.bluetooth) {
                            bluetoothRouteReady = true
                        }
                    }
                    if (route.bluetooth) {
                        // Never rewrite STREAM_MUSIC for the glasses route: while
                        // SCO is active MIUI's getStreamVolume reads the SCO bucket
                        // (often 0) and a later setStreamVolume can leave the real
                        // A2DP bucket stuck at 0. Leaving the volume untouched
                        // keeps the user's level intact; the native output gate
                        // was closed before the SCO handshake so the system's
                        // A2DP -> EARPIECE/SCO reroute of the existing AudioTrack
                        // only ever carries zeros until A2DP is rebuilt.
                    } else {
                        mediaVolume.muteForCapture()
                    }
                    dspState = MicrophoneDspState()
                    adaptiveSession = AdaptiveMicSession(
                        route.bluetooth,
                        (if (route.bluetooth) "bt:" else "builtin:") +
                            (route.device?.productName?.toString() ?: route.name),
                    )
                    val audioRecord = if (route.bluetooth) {
                        prebuiltRecorder?.also {
                            prebuiltRecorder = null
                            Log.i(TAG, "Using prebuilt Bluetooth recorder")
                        } ?: createRecorder(route)
                    } else {
                        createRecorder(route)
                    }
                    localRecorder = audioRecord
                    recorder = audioRecord
                    ownSessionIds += audioRecord.audioSessionId
                    if (running.get() && !yieldRequested.get() && config.autoYield) {
                        conflictReason(null)?.let { triggerYield(it) }
                    }
                    if (running.get() && !yieldRequested.get()) {
                        // Bluetooth voice-communication capture already goes
                        // through the platform call/headset noise processing;
                        // stacking another NoiseSuppressor on top can gate
                        // quiet consonants and hurt speech recognition.
                        if (config.noiseSuppression && !route.bluetooth && NoiseSuppressor.isAvailable()) {
                            noiseSuppressor = runCatching {
                                NoiseSuppressor.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                            }.onFailure { Log.w(TAG, "Noise suppression unavailable", it) }.getOrNull()
                        }
                        if (config.aec && AcousticEchoCanceler.isAvailable()) {
                            echoCanceler = runCatching {
                                AcousticEchoCanceler.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                            }.onFailure { Log.w(TAG, "Acoustic echo cancellation unavailable", it) }.getOrNull()
                        }
                        val effects = MicrophoneEffectsState(
                            noiseSuppression = noiseSuppressor?.enabled == true,
                            agc = config.agc,
                            aec = echoCanceler?.enabled == true,
                        )
                        Log.i(
                            TAG,
                            "Mic effects route=${if (route.bluetooth) "bluetooth" else "builtin"} " +
                                "ns=${effects.noiseSuppression} aec=${effects.aec} softwareAgc=${effects.agc}",
                        )
                        onEffects(effects)

                        if (running.get() && !yieldRequested.get() && config.autoYield) {
                            conflictReason(null)?.let { triggerYield(it) }
                        }
                        if (running.get() && !yieldRequested.get()) {
                            // 4.1: authenticate the phone -> PC transport before
                            // opening the recorder. Otherwise the handshake sits
                            // between startRecording() and the first PCM read, which
                            // prefills AudioRecord and bursts/drops the opening frame
                            // in the PC virtual-mic ring. Best-effort 400 ms preflight
                            // keeps the ready cue responsive on a slow/unreachable PC;
                            // captureFrames() still retries with the full 3 s timeout.
                            val linked = socket
                            if (linked == null || linked.isClosed || output == null) {
                                try {
                                    openAuthenticatedSocket(400, 400)
                                    onConnectionState(true)
                                    Log.i(TAG, "Microphone link authenticated before recorder start")
                                } catch (error: java.io.IOException) {
                                    Log.i(TAG, "Microphone preflight failed (${error.message}); retrying after recorder start")
                                    closeLink()
                                }
                            }
                            // Play the Bluetooth start cue while AudioRecord is
                            // starting instead of after startRecording() returns.
                            // MIUI takes ~300-400 ms to open the SCO recorder; the
                            // short delay lets the tone land right as the mic
                            // becomes ready, so the user does not hear the cue and
                            // then wait another second before speaking.
                            if (readyCueAtStart && route.bluetooth) {
                                cuePlayer.launchReady(bluetooth = true, delayMs = 140L)
                                readyCueAtStart = false
                            }
                            audioRecord.startRecording()
                            applyActualInputRoute(audioRecord, route)
                            routeChangeRequested.set(false)
                            if (readyCueAtStart) {
                                // Dedicated SCO track on the voice-call stream for
                                // Bluetooth (system ToneGenerator was inaudible on
                                // the glasses); built-in uses the notification tone.
                                // Launch off-thread so captureFrames() begins
                                // immediately instead of waiting for the cue.
                                cuePlayer.launchReady(bluetooth = route.bluetooth, delayMs = 0L)
                                Log.i(
                                    TAG,
                                    if (route.bluetooth) "Bluetooth ready cue queued; recorder is already running"
                                    else "Built-in ready cue queued; recorder is already running",
                                )
                            }
                            onLevel(-96f, -96f)
                            if (config.autoYield) {
                                conflictReason(audioRecord.audioSessionId)?.let { triggerYield(it) }
                            }
                            if (running.get() && !yieldRequested.get()) {
                                captureFrames(audioRecord, dspState, adaptiveSession!!)
                            }
                        }
                    }
                } catch (_: InterruptedException) {
                    // stop() requested shutdown during the route handshake.
                } catch (error: SecurityException) {
                    if (running.get()) failure = error
                } catch (error: Exception) {
                    if (running.get() && !yieldRequested.get()) {
                        if (config.autoYield && isRecorderBusyError(error)) {
                            triggerYield(YIELD_REASON_LOCAL_APP)
                        } else {
                            failure = error
                        }
                    }
                } finally {
                    adaptiveSession?.finish()
                    prebuiltRecorder?.let { try { it.release() } catch (_: Exception) {} }
                    prebuiltRecorder = null
                    // Play the lower stop cue while AudioRecord and the SCO route
                    // are still alive. Previously this ran after the recorder had
                    // already been released, so MIUI often tore the SCO output
                    // down mid-tone and the user heard only half (or nothing).
                    if (!running.get() && !stopCuePlayed && activeCueStarted &&
                        !yieldRequested.get() && !supersededByNewerCapture() &&
                        bluetoothRouteActive && bluetoothRouteReady
                    ) {
                        postCaptureCleanupNotified = true
                        // Overlap the slow A2DP profile handshake with the 220 ms
                        // stop cue playing on SCO. Verified that A2DP disconnect/
                        // connect does not disturb the HFP cue path.
                        onBluetoothCleanupStarting()
                        stopCuePlayed = cuePlayer.play(
                            start = false,
                            viaBluetoothCall = true,
                            masterScale = 0.5f,
                            abortIfSuperseded = true,
                        )
                    }
                    try { localRecorder?.stop() } catch (_: Exception) {}
                    try { localRecorder?.release() } catch (_: Exception) {}
                    if (recorder === localRecorder) recorder = null
                    try { noiseSuppressor?.release() } catch (_: Exception) {}
                    try { echoCanceler?.release() } catch (_: Exception) {}
                    onEffects(MicrophoneEffectsState(noiseSuppression = false, agc = false, aec = false))
                }

                if (!running.get()) break
                if (failure != null) {
                    closeLink()
                    Log.e(TAG, "Microphone capture stopped", failure)
                    onError(failure.message ?: "麦克风采集失败")
                    running.set(false)
                    break
                }
                if (yieldRequested.getAndSet(false)) {
                    val now = SystemClock.elapsedRealtime()
                    // A capture that ran for a while was healthy; only rapid
                    // back-to-back yields should escalate the retry backoff.
                    if (attemptStartedAt > 0L && now - attemptStartedAt >= 2_000L) {
                        yieldBackoffMs = 0L
                    }
                    val nextBackoff = if (yieldBackoffMs <= 0L) {
                        YIELD_RETRY_MIN_MS
                    } else {
                        (yieldBackoffMs * 2).coerceAtMost(YIELD_RETRY_MAX_MS)
                    }
                    yieldBackoffMs = nextBackoff
                    retryNotBefore = now + nextBackoff
                    suppressedFreeSince = 0L
                    closeLink()
                    suppressed = true
                    activeCueStarted = false
                    val reason = yieldReason ?: YIELD_REASON_LOCAL_APP
                    onLevel(-96f, -96f)
                    onYield(true, reason)
                    Log.i(TAG, "Mic yielded to local app ($reason); next auto retry in $nextBackoff ms")
                    if (!config.autoResume) waitingForResume = true
                    continue
                }
                if (routeChangeRequested.getAndSet(false)) {
                    // Input device changed (e.g. glasses connected/disconnected):
                    // reopen AudioRecord while keeping the TCP link to the PC up.
                    continue
                }
                break
            }
        } catch (_: InterruptedException) {
            // stop() requests shutdown.
        } finally {
            unregisterCallbacks()
            val superseded = supersededByNewerCapture()
            val hadBluetoothRoute = !superseded && (bluetoothRouteActive || routeSnapshot != null || scoRequestedByUs)
            val shouldPlayStopCue = !stopCuePlayed && !superseded && activeCueStarted && !yieldRequested.get()
            var stopCueAfterRelease = shouldPlayStopCue && !hadBluetoothRoute
            if (hadBluetoothRoute && !postCaptureCleanupNotified) {
                // Fallback when no in-loop stop cue ran (e.g. stopped during the
                // SCO handshake). onBluetoothCleanupStarting() is idempotent.
                postCaptureCleanupNotified = true
                onBluetoothCleanupStarting()
            }
            if (shouldPlayStopCue && hadBluetoothRoute) {
                if (bluetoothRouteReady) {
                    // Short 12 falling cue on SCO, with enough trailing silence for it to drain.
                    if (!cuePlayer.play(start = false, viaBluetoothCall = true, masterScale = 0.5f, abortIfSuperseded = true)) {
                        stopCueAfterRelease = true
                    }
                } else {
                    // Stopped during the SCO handshake: SCO is not usable for audio yet.
                    stopCueAfterRelease = true
                }
            }
            if (supersededByNewerCapture()) {
                // A newer tap already owns the SCO route and media mute. Do not
                // tear them down from this old worker after its end-cue returned.
                Log.i(TAG, "Newer capture started; old cleanup skipped route release/volume restore")
            } else {
                deactivateBluetoothRoute()
                // Kick off A2DP recovery before restoring media volume: the
                // volume restore can wait up to 900 ms for an in-flight SCO
                // mute thread, and the Bluetooth reconnect should overlap it.
                if (hadBluetoothRoute) onBluetoothRouteReleased()
                mediaVolume.restoreAfterCapture()
            }
            activeRoute = null
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            output = null
            if (running.getAndSet(false)) {
                onYield(false, null)
                onEffects(MicrophoneEffectsState(noiseSuppression = false, agc = false, aec = false))
            }
            if (stopCueAfterRelease && !supersededByNewerCapture()) {
                if (hadBluetoothRoute) {
                    // Let MIUI switch back to A2DP and apply the restored media volume.
                    uninterruptibleSleep(750)
                }
                if (!supersededByNewerCapture()) {
                    cuePlayer.play(start = false, viaBluetoothCall = false, abortIfSuperseded = true)
                }
            }
            // A failed Bluetooth handshake / stop during handshake restores the
            // route and clears hadBluetoothRoute without running Bluetooth
            // cleanup. Release the gate closed above so playback cannot stay
            // silent forever. Cleanup paths open the gate after A2DP verify.
            if (bluetoothGateRequested && !hadBluetoothRoute && !supersededByNewerCapture()) {
                onBluetoothCaptureAborted()
            }
            if (currentActiveCapture === this) currentActiveCapture = null
        }
    }

    private fun supersededByNewerCapture(): Boolean {
        val active = currentActiveCapture
        return active != null && active !== this
    }

    private fun openAuthenticatedSocket(connectTimeoutMs: Int, ackTimeoutMs: Int): Socket {
        val next = Socket()
        socket = next
        try {
            next.tcpNoDelay = true
            next.keepAlive = true
            // Publish before connect so stop()/yield can close the socket during timeout.
            next.connect(InetSocketAddress(host, port), connectTimeoutMs)
            if (!running.get() || yieldRequested.get()) {
                throw java.io.IOException("microphone capture stopped")
            }
            // 4.0+: prove possession of the live control-session token before
            // any PCM reaches the PC virtual microphone.
            val handshake = MicrophoneHandshake.build(authTokenProvider())
                ?: throw java.io.IOException("microphone session token unavailable")
            val stream = next.getOutputStream()
            next.soTimeout = ackTimeoutMs
            stream.write(handshake)
            stream.flush()
            val ack = ByteArray(MicrophoneHandshake.ACK.size)
            DataInputStream(next.getInputStream()).readFully(ack)
            if (!ack.contentEquals(MicrophoneHandshake.ACK)) {
                throw java.io.IOException("microphone authentication rejected")
            }
            next.soTimeout = 0
            output = stream
            return next
        } catch (error: Exception) {
            if (socket === next) {
                closeLink()
            } else {
                try { next.close() } catch (_: Exception) {}
            }
            if (error is java.io.IOException) throw error
            throw java.io.IOException(error.message ?: "microphone connection failed", error)
        }
    }

    private fun captureFrames(
        audioRecord: AudioRecord,
        dspState: MicrophoneDspState,
        adaptive: AdaptiveMicSession,
        stopWhen: (() -> Boolean)? = null,
        honorRouteChange: Boolean = true,
        gateUntilRealtime: Long = 0L,
    ) {
        val frame = ShortArray(FRAME_SAMPLES)
        val bytes = ByteArray(FRAME_BYTES)
        var frameCounter = 0
        var connectionFailureReported = false
        while (running.get() && !yieldRequested.get() && stopWhen?.invoke() != true) {
            val current = socket
            if (current == null || current.isClosed || output == null) {
                try {
                    openAuthenticatedSocket(3_000, 3_000)
                    connectionFailureReported = false
                    onConnectionState(true)
                } catch (error: java.io.IOException) {
                    if (running.get() && !yieldRequested.get()) {
                        if (!connectionFailureReported) {
                            connectionFailureReported = true
                            onConnectionState(false)
                            Log.w(TAG, "Microphone transport disconnected; retrying", error)
                        }
                        sleepInterruptibly(800)
                    }
                    closeLink()
                    continue
                }
            }

            val read = audioRecord.read(
                frame,
                0,
                FRAME_SAMPLES,
                AudioRecord.READ_BLOCKING,
            )
            if (read < 0) {
                if (running.get() && !yieldRequested.get()) {
                    throw IllegalStateException("AudioRecord.read failed: $read")
                }
                break
            }
            if (read == 0) continue
            if (stopWhen?.invoke() == true) break
            // Swallow the built-in pre-roll frames while the early ready cue
            // is sounding so the cue is not uploaded as user speech. Keep the
            // transport alive with silent frames so PC-side mic detection
            // sees the stream as connected immediately.
            if (SystemClock.elapsedRealtime() < gateUntilRealtime) {
                bytes.fill(0)
                try {
                    val stream = output ?: continue
                    stream.write(bytes)
                    stream.flush()
                } catch (_: java.io.IOException) {}
                continue
            }

            frameCounter += 1
            if (frameCounter % 5 == 0 && config.autoYield) {
                val reason = conflictReason(audioRecord.audioSessionId)
                if (reason != null) {
                    triggerYield(reason)
                    break
                }
            }
            if (honorRouteChange && frameCounter % 10 == 0 && routeChangeRequested.get()) break
            if (yieldRequested.get()) break

            var rawSumSquares = 0.0
            for (sample in frame) {
                val normalized = sample.toDouble() / 32768.0
                rawSumSquares += normalized * normalized
            }
            val rawRmsDb = if (rawSumSquares > 0.0) {
                (10.0 * log10(rawSumSquares / FRAME_SAMPLES)).toFloat()
            } else {
                -96f
            }
            val tuning = adaptive.observe(rawRmsDb)
            MicrophoneDsp.processFrame(
                frame,
                tuning,
                config.agc,
                config.limiter,
                dspState,
            )

            var sumSquares = 0.0
            for (index in frame.indices) {
                val processed = frame[index].toInt()
                val magnitude = abs(processed.toDouble()) / 32768.0
                sumSquares += magnitude * magnitude
                bytes[index * 2] = (processed and 0xff).toByte()
                bytes[index * 2 + 1] = ((processed ushr 8) and 0xff).toByte()
            }

            val rms = sqrt(sumSquares / FRAME_SAMPLES)
            val rmsDb = if (rms > 0.0) (20.0 * log10(rms)).toFloat() else -96f
            onLevel(dspState.preLimiterPeakDb, rmsDb)
            if (frameCounter % 125 == 0) {
                Log.i(
                    TAG,
                    "Mic level route=${activeRoute?.name ?: "?"} inPeakDb=${dspState.rawInputPeakDb} " +
                        "inRmsDb=${(Math.round(rawRmsDb * 10f) / 10f)} prePeakDb=${dspState.preLimiterPeakDb} " +
                        "rmsDb=$rmsDb limiter=${dspState.limiterGain} " +
                        "levelDb=${(Math.round(dspState.levelGainDb * 10.0) / 10.0)} " +
                        "presence=${tuning.presenceDb} shelf=${tuning.shelfDb}",
                )
            }

            try {
                val stream = output ?: continue
                stream.write(bytes)
                stream.flush()
            } catch (error: java.io.IOException) {
                if (running.get() && !yieldRequested.get()) {
                    onConnectionState(false)
                    Log.w(TAG, "Microphone transport write failed; reconnecting", error)
                }
                closeLink()
                if (running.get() && !yieldRequested.get()) sleepInterruptibly(500)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Input routing: Bluetooth glasses / headset -> built-in fallback
    // ---------------------------------------------------------------------

    private fun prepareInputRoute(): InputRoute {
        if (config.preferBluetoothMic) {
            val bluetoothDevice = discoverBluetoothInput()
            if (bluetoothDevice != null) {
                if (activateBluetoothRoute(bluetoothDevice)) {
                    bluetoothRouteReady = true
                    val route = InputRoute(bluetoothDevice, bluetoothLabel(bluetoothDevice), true)
                    activeRoute = route
                    onInputDevice(route.name, true)
                    return route
                }
                lastBluetoothProbeFailedAt = SystemClock.elapsedRealtime()
            }
        }
        if (bluetoothRouteActive) {
            val hadRoute = bluetoothRouteActive || routeSnapshot != null || scoRequestedByUs
            deactivateBluetoothRoute()
            // Glasses were removed mid-capture: the AAudio track is still bound
            // to the dead SCO endpoint, so ask Rust to rebuild it on the speaker/
            // A2DP route while the built-in fallback keeps streaming.
            if (hadRoute) onBluetoothRouteReleased()
        }
        val builtInName = builtInMicName()
        val route = InputRoute(null, builtInName, false)
        activeRoute = route
        onInputDevice(route.name, false)
        return route
    }

    private fun builtInMicName(): String = LABEL_BUILTIN

    private fun bluetoothLabel(device: AudioDeviceInfo): String {
        val product = device.productName?.toString()?.trim().orEmpty()
        return if (product.isNotEmpty()) "$LABEL_BLUETOOTH（$product）" else LABEL_BLUETOOTH
    }

    private fun discoverBluetoothInput(): AudioDeviceInfo? {
        findBluetoothInput()?.let { return it }
        // Android 12+ selects communication devices through
        // setCommunicationDevice(); legacy SCO probing is only for Android 11-.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return null
        val now = SystemClock.elapsedRealtime()
        if (lastBluetoothProbeFailedAt != 0L && now - lastBluetoothProbeFailedAt < BLUETOOTH_PROBE_RETRY_MS) {
            return null
        }
        // Some phones only list the Bluetooth SCO input after SCO is requested.
        // Probe only when a Bluetooth output is actually connected, then cancel
        // the request if no input device shows up.
        if (!hasBluetoothOutput()) return null
        if (!requestBluetoothSco()) {
            lastBluetoothProbeFailedAt = now
            return null
        }
        val deadline = now + BLUETOOTH_CONNECT_TIMEOUT_MS
        while (running.get() && !yieldRequested.get() && SystemClock.elapsedRealtime() < deadline) {
            findBluetoothInput()?.let { return it }
            sleepInterruptibly(50)
            if (waitingForResume) break
        }
        cancelBluetoothSco()
        lastBluetoothProbeFailedAt = SystemClock.elapsedRealtime()
        return null
    }

    private fun findBluetoothInput(): AudioDeviceInfo? {
        val candidates = mutableListOf<AudioDeviceInfo>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                candidates += audioManager.availableCommunicationDevices
            } catch (error: Exception) {
                Log.w(TAG, "Could not enumerate communication devices", error)
            }
        }
        try {
            candidates += audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        } catch (_: Exception) {}
        return candidates
            .filter { isBluetoothInput(it) }
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<AudioDeviceInfo> { looksLikeGlasses(it) }
                    .thenByDescending { isBleHeadset(it) }
            )
            .firstOrNull()
    }

    private fun activateBluetoothRoute(
        device: AudioDeviceInfo,
        onSelected: (() -> Unit)? = null,
        onRouteInitiated: (() -> Unit)? = null,
        onNegotiating: (() -> Unit)? = null,
    ): Boolean {
        captureRouteSnapshot()
        // Mark the route as ours before changing the global mode so our own
        // MODE_IN_COMMUNICATION never looks like a VoIP call to isCallBusy().
        bluetoothRouteActive = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val scoConnected = AtomicBoolean(false)
            val scoReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    when (intent?.action) {
                        AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED -> {
                            val state = intent.getIntExtra(
                                AudioManager.EXTRA_SCO_AUDIO_STATE,
                                AudioManager.SCO_AUDIO_STATE_ERROR,
                            )
                            if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                                scoConnected.set(true)
                            }
                        }
                        BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED -> {
                            val state = intent.getIntExtra(
                                BluetoothHeadset.EXTRA_STATE,
                                BluetoothHeadset.STATE_AUDIO_DISCONNECTED,
                            )
                            if (state == BluetoothHeadset.STATE_AUDIO_CONNECTED) {
                                scoConnected.set(true)
                            }
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED)
            }
            var receiverRegistered = false
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.registerReceiver(scoReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    appContext.registerReceiver(scoReceiver, filter)
                }
                receiverRegistered = true
            } catch (error: Exception) {
                Log.w(TAG, "Could not listen for SCO completion; falling back to polling", error)
            }
            try {
                try {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                } catch (error: Exception) {
                    Log.w(TAG, "Could not enter communication mode for Bluetooth mic", error)
                }
                val accepted = try {
                    audioManager.setCommunicationDevice(device)
                } catch (error: Exception) {
                    Log.w(TAG, "setCommunicationDevice failed for ${bluetoothLabel(device)}", error)
                    false
                }
                if (accepted) {
                    try {
                        onRouteInitiated?.invoke()
                    } catch (error: Exception) {
                        Log.w(TAG, "Bluetooth route-initiated callback failed", error)
                    }
                    try {
                        onNegotiating?.invoke()
                    } catch (error: Exception) {
                        Log.w(TAG, "Bluetooth route-negotiating callback failed", error)
                    }
                    // Communication device selection is asynchronous; wait for
                    // the system's SCO-connected broadcast (non-blocking) and
                    // then a 100 ms route-settle window. Calling
                    // audioManager.isBluetoothScoOn every 25 ms used to block
                    // ~470 ms inside MIUI's AudioService right as SCO came up.
                    val waitStartedAt = SystemClock.elapsedRealtime()
                    val deadline = waitStartedAt + BLUETOOTH_CONNECT_TIMEOUT_MS
                    var acceptDeadline = deadline
                    var nextGetterAt = waitStartedAt + 1200L
                    var scoOnSince = 0L
                    var selected: AudioDeviceInfo? = null
                    while (running.get() && !yieldRequested.get() && SystemClock.elapsedRealtime() < acceptDeadline) {
                        val now = SystemClock.elapsedRealtime()
                        if (scoOnSince == 0L && scoConnected.get()) {
                            scoOnSince = now
                            // MIUI can report SCO active right as the timeout
                            // expires; grant the settle window even then.
                            if (acceptDeadline < now + 400L) {
                                acceptDeadline = now + 400L
                                Log.i(
                                    TAG,
                                    "Bluetooth SCO active near timeout; extending wait by " +
                                        "${acceptDeadline - deadline} ms",
                                )
                            }
                            Log.i(TAG, "Bluetooth SCO active (broadcast); waiting 40 ms for route settle")
                        }
                        if (scoOnSince != 0L) {
                            if (now - scoOnSince >= 40L) {
                                selected = device
                                Log.i(TAG, "Bluetooth SCO settled; accepting requested route for ${bluetoothLabel(device)}")
                                break
                            }
                        } else if (now >= nextGetterAt) {
                            selected = try { audioManager.communicationDevice } catch (_: Exception) { null }
                            if (selected?.id == device.id) break
                            nextGetterAt = now + 300L
                        }
                        sleepInterruptibly(25)
                    }
                    if (selected?.id == device.id) {
                        lastBluetoothProbeFailedAt = 0L
                        try { onSelected?.invoke() } catch (error: Exception) {
                            Log.w(TAG, "Bluetooth route-ready callback failed", error)
                        }
                        Log.i(TAG, "Bluetooth communication device selected: ${bluetoothLabel(device)}")
                        // Do not touch STREAM_MUSIC here: on MIUI the SCO volume
                        // bucket rewrite makes get/setStreamVolume block 300-600 ms
                        // and stalls AudioRecord/cue creation. The ready cue starts
                        // capture first, then its onPlayed callback triggers the SCO
                        // mute on a background thread.
                        return true
                    }
                    Log.w(TAG, "Timed out waiting for Bluetooth communication device: ${bluetoothLabel(device)}")
                }
                bluetoothRouteActive = false
                restoreAudioRoute()
                return false
            } finally {
                if (receiverRegistered) {
                    try { appContext.unregisterReceiver(scoReceiver) } catch (_: Exception) {}
                }
            }
        }

        // Android 11 and below: request classic Bluetooth SCO and wait briefly
        // for the route to come up before opening AudioRecord.
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Exception) {}
        if (!requestBluetoothSco()) {
            bluetoothRouteActive = false
            restoreAudioRoute()
            return false
        }
        val deadline = SystemClock.elapsedRealtime() + 600L
        while (running.get() && !yieldRequested.get() && SystemClock.elapsedRealtime() < deadline) {
            sleepInterruptibly(50)
            if (waitingForResume) break
        }
        if (!running.get() || yieldRequested.get()) {
            bluetoothRouteActive = false
            restoreAudioRoute()
            return false
        }
        lastBluetoothProbeFailedAt = 0L
        Log.i(TAG, "Bluetooth SCO requested: ${bluetoothLabel(device)}")
        mediaVolume.forceMuteWhileScoAsync()
        return true
    }


    private fun uninterruptibleSleep(millis: Long) {
        val deadline = SystemClock.uptimeMillis() + millis
        while (true) {
            val remaining = deadline - SystemClock.uptimeMillis()
            if (remaining <= 0L) break
            try {
                Thread.sleep(remaining)
            } catch (_: InterruptedException) {
                Thread.interrupted()
            }
        }
    }

    private fun captureRouteSnapshot() {
        if (routeSnapshot != null) return
        val mode = try { audioManager.mode } catch (_: Exception) { AudioManager.MODE_NORMAL }
        // communicationDevice and isBluetoothScoOn are slow on MIUI (hundreds of
        // ms while AudioService is busy). In the normal idle state the mode is
        // NORMAL and there is no communication device to preserve, so skip both
        // getters on the capture hot path. Only inspect the device when another
        // communication session (VoIP) already owns the mode.
        val communicationId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            mode != AudioManager.MODE_NORMAL
        ) {
            try { audioManager.communicationDevice?.id } catch (_: Exception) { null }
        } else {
            null
        }
        val scoOn = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            try {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        val speakerOn = try { audioManager.isSpeakerphoneOn } catch (_: Exception) { false }
        routeSnapshot = AudioRouteSnapshot(
            mode = mode,
            speakerphoneOn = speakerOn,
            communicationDeviceId = communicationId,
            bluetoothScoOn = scoOn,
        )
    }

    private fun applyActualInputRoute(audioRecord: AudioRecord, requested: InputRoute) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val actual = try {
            audioRecord.routedDevice
        } catch (_: Exception) {
            null
        } ?: try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                audioRecord.activeRecordingConfiguration?.audioDevice
            } else {
                audioManager.activeRecordingConfigurations
                    .firstOrNull { it.clientAudioSessionId == audioRecord.audioSessionId }
                    ?.audioDevice
            }
        } catch (_: Exception) {
            null
        } ?: return
        val actualBluetooth = isBluetoothInput(actual)
        val actualRoute = when {
            actualBluetooth -> InputRoute(actual, bluetoothLabel(actual), true)
            actual.type == AudioDeviceInfo.TYPE_BUILTIN_MIC -> InputRoute(null, builtInMicName(), false)
            else -> {
                val product = actual.productName?.toString()?.trim().orEmpty()
                InputRoute(null, if (product.isNotEmpty()) "外接麦克风（$product）" else "外接麦克风", false)
            }
        }
        if (requested.bluetooth && !actualBluetooth) {
            Log.w(TAG, "Bluetooth microphone was requested but Android kept another input")
        } else if (!requested.bluetooth && actualBluetooth) {
            Log.w(TAG, "Input unexpectedly routed to Bluetooth: ${bluetoothLabel(actual)}")
        }
        activeRoute = actualRoute
        onInputDevice(actualRoute.name, actualRoute.bluetooth)
    }

    private fun sameBluetoothDevice(a: AudioDeviceInfo?, b: AudioDeviceInfo?): Boolean {
        if (a == null || b == null) return false
        if (a.id == b.id) return true
        if (!isBluetoothInput(a) || !isBluetoothInput(b)) return false
        val addressA = try { a.address?.trim().orEmpty() } catch (_: SecurityException) { "" }
        val addressB = try { b.address?.trim().orEmpty() } catch (_: SecurityException) { "" }
        if (addressA.isNotEmpty() && addressB.isNotEmpty()) {
            return addressA.equals(addressB, ignoreCase = true)
        }
        val nameA = try { a.productName?.toString()?.trim().orEmpty() } catch (_: Exception) { "" }
        val nameB = try { b.productName?.toString()?.trim().orEmpty() } catch (_: Exception) { "" }
        return nameA.isNotEmpty() && nameA.equals(nameB, ignoreCase = true)
    }

    private fun handleAudioDevicesChanged(devices: Array<out AudioDeviceInfo>?, added: Boolean) {
        if (!running.get() || devices == null) return
        if (devices.none { isBluetoothInput(it) || isBluetoothOutput(it) }) return
        lastBluetoothProbeFailedAt = 0L
        val current = activeRoute ?: return
        val desired = if (config.preferBluetoothMic) findBluetoothInput() else null
        val desiredDevice = desired
        val currentDevice = current.device
        // Communication-device IDs and routed-input port IDs for the same
        // Bluetooth headset are not guaranteed to match on MIUI/HyperOS. Treat
        // the same glasses/headset as unchanged, otherwise our own SCO setup
        // triggers a device callback -> route-change -> full capture restart in
        // a tight loop, replaying the ready cue and never reading speech.
        val sameRoute = when {
            desiredDevice == null && currentDevice == null -> true
            desiredDevice == null || currentDevice == null -> false
            current.bluetooth -> sameBluetoothDevice(desiredDevice, currentDevice)
            else -> desiredDevice.id == currentDevice.id
        }
        if (!sameRoute) {
            routeChangeRequested.set(true)
            return
        }
        if (current.bluetooth) return
        if (added && config.preferBluetoothMic && !current.bluetooth && desired == null &&
            devices.any { isBluetoothOutput(it) }
        ) {
            // A Bluetooth output may be an HFP headset whose SCO input is only
            // exposed after a SCO request; let the capture loop re-probe it.
            routeChangeRequested.set(true)
        }
    }

    private fun deactivateBluetoothRoute() {
        val wasActive = bluetoothRouteActive || routeSnapshot != null || scoRequestedByUs
        bluetoothRouteActive = false
        bluetoothRouteReady = false
        if (!wasActive) return
        restoreAudioRoute()
    }

    /**
     * Undo only what AudioGo changed: restore the pre-capture mode, speaker
     * state, communication device and SCO state. If a real call or local VoIP
     * app has taken over the communication route meanwhile, leave it alone.
     */
    private fun restoreAudioRoute() {
        val snapshot = routeSnapshot
        routeSnapshot = null
        if (snapshot == null) {
            cancelBluetoothScoIfOurs()
            return
        }
        val currentMode = try { audioManager.mode } catch (_: Exception) { AudioManager.MODE_NORMAL }
        if (currentMode == AudioManager.MODE_IN_CALL || currentMode == AudioManager.MODE_RINGTONE) {
            scoRequestedByUs = false
            return
        }
        if (currentMode == AudioManager.MODE_IN_COMMUNICATION && hasOtherActiveRecorder(null)) {
            scoRequestedByUs = false
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val previousId = snapshot.communicationDeviceId
                if (previousId != null) {
                    val previous = try {
                        audioManager.availableCommunicationDevices.firstOrNull { it.id == previousId }
                    } catch (_: Exception) {
                        null
                    }
                    if (previous != null) {
                        audioManager.setCommunicationDevice(previous)
                    } else {
                        audioManager.clearCommunicationDevice()
                    }
                } else {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                cancelBluetoothScoIfOurs()
            }
            audioManager.mode = snapshot.mode
            // On MIUI clearCommunicationDevice() alone can leave SCO/SCO-bucket
            // routing alive for many seconds (music stays on bt_sco_hs volume 0).
            // Asking AudioService to stop SCO explicitly speeds up the A2DP return.
            try {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
            } catch (_: Exception) {}
            audioManager.isSpeakerphoneOn = snapshot.speakerphoneOn
        } catch (error: Exception) {
            Log.w(TAG, "Could not restore audio route", error)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            try {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = snapshot.bluetoothScoOn
            } catch (_: Exception) {}
        }
        scoRequestedByUs = false
    }

    private fun requestBluetoothSco(): Boolean {
        return try {
            @Suppress("DEPRECATION")
            audioManager.startBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = true
            scoRequestedByUs = true
            true
        } catch (error: Exception) {
            Log.w(TAG, "Bluetooth SCO request unavailable", error)
            false
        }
    }

    private fun cancelBluetoothScoIfOurs() {
        if (!scoRequestedByUs) return
        cancelBluetoothSco()
    }

    private fun cancelBluetoothSco() {
        scoRequestedByUs = false
        try {
            @Suppress("DEPRECATION")
            audioManager.stopBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = false
        } catch (_: Exception) {}
    }

    private fun hasBluetoothOutput(): Boolean {
        return try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isBluetoothOutput(it) }
        } catch (_: Exception) {
            false
        }
    }

    private fun isBluetoothInput(device: AudioDeviceInfo): Boolean {
        if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    private fun isBluetoothOutput(device: AudioDeviceInfo): Boolean {
        if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        ) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    }

    private fun isBleHeadset(device: AudioDeviceInfo): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    private fun builtInSpeakerOutput(): AudioDeviceInfo? {
        return try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        } catch (_: Exception) {
            null
        }
    }

    private fun looksLikeGlasses(device: AudioDeviceInfo): Boolean {
        val name = device.productName?.toString()?.lowercase().orEmpty()
        return name.contains("glass") || name.contains("眼镜")
    }

    // ---------------------------------------------------------------------
    // Recorder, callbacks and conflict detection
    // ---------------------------------------------------------------------

    private fun createPreRollRecorder(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return null
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        // 1.4.7: mirror the normal built-in route exactly — AudioSource.MIC and
        // the system's default voice microphone, without pinning the first
        // TYPE_BUILTIN_MIC. Previous pre-roll versions used VOICE_RECOGNITION
        // plus setPreferredDevice(first built-in mic), which on this phone was
        // ~30 dB quieter than the normal route and unusable for the first words.
        val builder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer * 2, FRAME_BYTES * 4))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setPrivacySensitive(false)
        }
        val recorder = builder.build()
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            try { recorder.release() } catch (_: Exception) {}
            return null
        }
        Log.i(TAG, "Pre-roll built-in mic ready: source=MIC default device")
        return recorder
    }

    private fun createRecorder(route: InputRoute): AudioRecord {
        val source = if (route.bluetooth) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            audioSource(config.inputSource)
        }
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBuffer > 0) { "AudioRecord rejected the 48 kHz mono PCM16 format: $minBuffer" }
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val builder = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer * 2, FRAME_BYTES * 4))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Never be privacy-sensitive: allow concurrent local apps to start,
            // then yield voluntarily so the phone app always wins.
            builder.setPrivacySensitive(false)
        }
        val audioRecord = builder.build()
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            try { audioRecord.release() } catch (_: Exception) {}
            throw IllegalStateException("Android could not initialize the microphone recorder")
        }
        if (route.bluetooth) {
            // VOICE_COMMUNICATION follows the selected SCO communication device
            // automatically. setPreferredDevice() always returned accepted=false
            // on MIUI and forced an extra input-route update that stalled
            // startRecording() by 300-600 ms when the recorder was prebuilt.
            Log.i(TAG, "Bluetooth recorder uses VOICE_COMMUNICATION route: ${route.name}")
        }
        return audioRecord
    }

    private fun registerCallbacks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && config.autoYield) {
            try {
                audioManager.registerAudioRecordingCallback(
                    recordingCallback,
                    Handler(Looper.getMainLooper()),
                )
                recordingCallbackRegistered = true
            } catch (error: Exception) {
                Log.w(TAG, "AudioRecordingCallback unavailable; falling back to polling", error)
            }
        }
        try {
            audioManager.registerAudioDeviceCallback(
                deviceCallback,
                Handler(Looper.getMainLooper()),
            )
            deviceCallbackRegistered = true
        } catch (error: Exception) {
            Log.w(TAG, "AudioDeviceCallback unavailable; Bluetooth input will not hot-switch", error)
        }
    }

    private fun unregisterCallbacks() {
        if (recordingCallbackRegistered) {
            recordingCallbackRegistered = false
            try { audioManager.unregisterAudioRecordingCallback(recordingCallback) } catch (_: Exception) {}
        }
        if (deviceCallbackRegistered) {
            deviceCallbackRegistered = false
            try { audioManager.unregisterAudioDeviceCallback(deviceCallback) } catch (_: Exception) {}
        }
    }

    private fun hasOtherActiveRecorder(
        ownSessionId: Int?,
        configs: List<AudioRecordingConfiguration>? = null,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val active = configs ?: try {
            audioManager.activeRecordingConfigurations
        } catch (_: Exception) {
            null
        } ?: return false
        // Anonymized configurations keep the session id even though package/uid
        // are hidden, so any different non-zero session is another app recording.
        // Sessions created by this capture (pre-roll, Bluetooth switch, retries)
        // are ignored while AudioFlinger still reports them briefly.
        return active.any {
            val session = it.clientAudioSessionId
            session != 0 && session != ownSessionId && session !in ownSessionIds
        }
    }

    private fun conflictReason(
        ownSessionId: Int?,
        configs: List<AudioRecordingConfiguration>? = null,
    ): String? {
        if (!config.autoYield) return null
        if (isCallBusy()) return YIELD_REASON_CALL
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val active = configs ?: try {
            audioManager.activeRecordingConfigurations
        } catch (_: Exception) {
            null
        } ?: return null
        if (ownSessionId != null && active.any {
                it.clientAudioSessionId == ownSessionId && it.isClientSilenced
            }
        ) {
            return YIELD_REASON_LOCAL_APP
        }
        if (hasOtherActiveRecorder(ownSessionId, active)) {
            return YIELD_REASON_LOCAL_APP
        }
        return null
    }

    private fun isCallBusy(): Boolean {
        val mode = try {
            audioManager.mode
        } catch (_: Exception) {
            return false
        }
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE) return true
        if (mode == AudioManager.MODE_IN_COMMUNICATION) {
            // When we route through Bluetooth, SCO itself can put an OEM into
            // IN_COMMUNICATION; in that case rely on competing recorders and
            // isClientSilenced so we do not yield to our own Bluetooth route.
            return !bluetoothRouteActive
        }
        return false
    }

    private fun isRecorderBusyError(error: Exception): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("busy") ||
            message.contains("unavailable") ||
            message.contains("initialize") ||
            message.contains("in use")
    }

    private fun closeLink() {
        val current = socket
        socket = null
        output = null
        try { current?.close() } catch (_: Exception) {}
    }

    private fun sleepInterruptibly(millis: Long) {
        val deadline = System.nanoTime() + millis * 1_000_000L
        while (running.get() && System.nanoTime() < deadline) {
            try {
                Thread.sleep(minOf(50L, millis))
                if (waitingForResume) return
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun audioSource(name: String): Int = when (name) {
        "VOICE_COMMUNICATION" -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
        "VOICE_RECOGNITION" -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        "CAMCORDER" -> MediaRecorder.AudioSource.CAMCORDER
        "UNPROCESSED" -> MediaRecorder.AudioSource.UNPROCESSED
        else -> MediaRecorder.AudioSource.MIC
    }
}
