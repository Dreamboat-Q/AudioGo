package com.apir.gemacast

import android.Manifest
import android.content.Context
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
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
    private val onError: (String) -> Unit,
    private val onLevel: (Float, Float) -> Unit,
    private val onEffects: (MicrophoneEffectsState) -> Unit,
    private val onConnectionState: (Boolean) -> Unit,
    private val onYield: (Boolean, String?) -> Unit,
    private val onInputDevice: (String, Boolean) -> Unit,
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
        private const val BLUETOOTH_PROBE_RETRY_MS = 15_000L
        private const val BLUETOOTH_CONNECT_TIMEOUT_MS = 1_500L
        // Measured 2026-12-22: the glasses HFP/SCO input was fed through
        // the app's manual -5 dB setting on top of the old +12 dB fixed boost
        // (net +7 dB), which already pinned peaks at 0 dBFS. With manual gain
        // reset to 0 dB and software speech AGC enabled, no extra fixed boost
        // is needed; AGC lifts quiet speech to about -18 dBFS RMS and leaves
        // roughly 6 dB of peak headroom for PC speech recognition.
        private const val BLUETOOTH_GAIN_COMPENSATION_DB = 0f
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
    @Volatile private var recordingCallbackRegistered = false
    @Volatile private var deviceCallbackRegistered = false
    @Volatile private var activeRoute: InputRoute? = null
    private var bluetoothRouteActive = false
    private var scoRequestedByUs = false
    private var routeSnapshot: AudioRouteSnapshot? = null
    private var lastBluetoothProbeFailedAt = 0L
    // Saved before any route switch while the phone is still on A2DP/speaker.
    // Restored only AFTER the communication route is cleared, so the active
    // output device receives the user's normal media volume again.
    private var savedMediaVolume: Int? = null
    private val mediaVolumeGeneration = AtomicLong(0)
    private val ownSessionIds: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()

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
                    val reason = conflictReason(recorder?.audioSessionId)
                    if (reason != null) {
                        if (!suppressed) {
                            suppressed = true
                            yieldReason = reason
                            onLevel(-96f, -96f)
                            onYield(true, reason)
                        }
                        if (!config.autoResume) {
                            waitingForResume = true
                            continue
                        }
                        sleepInterruptibly(RESUME_POLL_MS)
                        continue
                    }
                }

                if (suppressed) {
                    suppressed = false
                    yieldReason = null
                    onYield(false, null)
                }

                var localRecorder: AudioRecord? = null
                var noiseSuppressor: NoiseSuppressor? = null
                var echoCanceler: AcousticEchoCanceler? = null
                var failure: Exception? = null
                val dspState = MicrophoneDspState()
                var preemptedRoute: InputRoute? = null
                var skipBluetoothRoute = false
                // Mute phone playback for the whole capture session. A Bluetooth
                // HFP microphone shares the radio with A2DP, and even on the
                // built-in fallback the media would leak into the PC microphone.
                muteMediaForCapture()
                try {
                    // Android's Bluetooth SCO/communication-device handshake takes
                    // about 1.1 s on this phone. Start streaming from the built-in
                    // microphone immediately (over the same TCP link) while the
                    // glasses route comes up, then switch to the glasses mic with
                    // no gap, so the first words of WeChat/IME voice input are not
                    // swallowed by the setup delay.
                    if (config.preferBluetoothMic && !bluetoothRouteActive) {
                        val bluetoothDevice = discoverBluetoothInput()
                        val currentCommunicationId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            try { audioManager.communicationDevice?.id } catch (_: Exception) { null }
                        } else {
                            null
                        }
                        if (bluetoothDevice != null && currentCommunicationId != bluetoothDevice.id) {
                            val preRoll = try {
                                createPreRollRecorder()
                            } catch (error: Exception) {
                                Log.w(TAG, "Pre-roll recorder unavailable; using normal route setup", error)
                                null
                            }
                            if (preRoll != null) {
                                var activation: FutureTask<Boolean>? = null
                                recorder = preRoll
                                ownSessionIds += preRoll.audioSessionId
                                try {
                                    // Start the built-in recorder BEFORE switching the
                                    // audio mode/communication device; otherwise
                                    // startRecording() blocks on the SCO handshake.
                                    preRoll.startRecording()
                                    val preRollRoute = InputRoute(null, "手机内置麦克风（蓝牙眼镜连接中）", false)
                                    activeRoute = preRollRoute
                                    onInputDevice(preRollRoute.name, false)
                                    Log.i(TAG, "Pre-roll on built-in mic while Bluetooth route connects")
                                    captureRouteSnapshot()
                                    bluetoothRouteActive = true
                                    val task = FutureTask { activateBluetoothRoute(bluetoothDevice) }
                                    activation = task
                                    Thread(task, "GemaCast-BtRoute").apply {
                                        isDaemon = true
                                        start()
                                    }
                                    captureFrames(
                                        preRoll,
                                        dspState,
                                        stopWhen = { task.isDone },
                                        honorRouteChange = false,
                                    )
                                } finally {
                                    try { preRoll.stop() } catch (_: Exception) {}
                                    try { preRoll.release() } catch (_: Exception) {}
                                    if (recorder === preRoll) recorder = null
                                    localRecorder = null
                                }
                                routeChangeRequested.set(false)
                                val task = activation
                                val activated = if (task != null && task.isDone) {
                                    try { task.get() } catch (_: Exception) { false }
                                } else {
                                    task?.cancel(true)
                                    false
                                }
                                if (running.get() && !yieldRequested.get() && activated) {
                                    val bluetoothRoute = InputRoute(
                                        bluetoothDevice,
                                        bluetoothLabel(bluetoothDevice),
                                        true,
                                    )
                                    preemptedRoute = bluetoothRoute
                                    activeRoute = bluetoothRoute
                                    onInputDevice(bluetoothRoute.name, true)
                                    Log.i(TAG, "Pre-roll finished; switched input to Bluetooth microphone")
                                } else {
                                    skipBluetoothRoute = true
                                    if (bluetoothRouteActive) deactivateBluetoothRoute()
                                }
                            }
                        }
                    }

                    val route = preemptedRoute ?: if (skipBluetoothRoute) {
                        val builtInRoute = InputRoute(null, builtInMicName(), false)
                        activeRoute = builtInRoute
                        onInputDevice(builtInRoute.name, false)
                        builtInRoute
                    } else {
                        prepareInputRoute()
                    }
                    val audioRecord = createRecorder(route)
                    localRecorder = audioRecord
                    recorder = audioRecord
                    ownSessionIds += audioRecord.audioSessionId
                    if (running.get() && !yieldRequested.get() && config.autoYield) {
                        conflictReason(null)?.let { triggerYield(it) }
                    }
                    if (running.get() && !yieldRequested.get()) {
                        if (config.noiseSuppression && NoiseSuppressor.isAvailable()) {
                            noiseSuppressor = runCatching {
                                NoiseSuppressor.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                            }.onFailure { Log.w(TAG, "Noise suppression unavailable", it) }.getOrNull()
                        }
                        if (config.aec && AcousticEchoCanceler.isAvailable()) {
                            echoCanceler = runCatching {
                                AcousticEchoCanceler.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                            }.onFailure { Log.w(TAG, "Acoustic echo cancellation unavailable", it) }.getOrNull()
                        }
                        onEffects(
                            MicrophoneEffectsState(
                                noiseSuppression = noiseSuppressor?.enabled == true,
                                agc = config.agc,
                                aec = echoCanceler?.enabled == true,
                            )
                        )

                        if (running.get() && !yieldRequested.get() && config.autoYield) {
                            conflictReason(null)?.let { triggerYield(it) }
                        }
                        if (running.get() && !yieldRequested.get()) {
                            audioRecord.startRecording()
                            applyActualInputRoute(audioRecord, route)
                            routeChangeRequested.set(false)
                            onLevel(-96f, -96f)
                            if (config.autoYield) {
                                conflictReason(audioRecord.audioSessionId)?.let { triggerYield(it) }
                            }
                            if (running.get() && !yieldRequested.get()) {
                                captureFrames(audioRecord, dspState)
                            }
                        }
                    }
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
                    closeLink()
                    suppressed = true
                    val reason = yieldReason ?: YIELD_REASON_LOCAL_APP
                    onLevel(-96f, -96f)
                    onYield(true, reason)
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
            val hadBluetoothRoute = bluetoothRouteActive || routeSnapshot != null || scoRequestedByUs
            deactivateBluetoothRoute()
            // Clear the communication route first, then put the user's normal
            // volume back on whatever output (A2DP glasses or speaker) is active.
            restoreMediaVolumeAfterCapture()
            if (hadBluetoothRoute) onBluetoothRouteReleased()
            activeRoute = null
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            output = null
            if (running.getAndSet(false)) {
                onYield(false, null)
                onEffects(MicrophoneEffectsState(noiseSuppression = false, agc = false, aec = false))
            }
        }
    }

    private fun captureFrames(
        audioRecord: AudioRecord,
        dspState: MicrophoneDspState,
        stopWhen: (() -> Boolean)? = null,
        honorRouteChange: Boolean = true,
    ) {
        val frame = ShortArray(FRAME_SAMPLES)
        val bytes = ByteArray(FRAME_BYTES)
        var frameCounter = 0
        var connectionFailureReported = false

        while (running.get() && !yieldRequested.get() && stopWhen?.invoke() != true) {
            var connected = socket
            if (connected == null || connected.isClosed || output == null) {
                try {
                    val next = Socket()
                    socket = next
                    next.tcpNoDelay = true
                    next.keepAlive = true
                    // Publish before connect so stop()/yield can close the socket during timeout.
                    next.connect(InetSocketAddress(host, port), 3_000)
                    if (!running.get() || yieldRequested.get()) {
                        try { next.close() } catch (_: Exception) {}
                        if (socket === next) socket = null
                        break
                    }
                    output = next.getOutputStream()
                    connected = next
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

            val bluetoothBoost =
                if (activeRoute?.bluetooth == true) BLUETOOTH_GAIN_COMPENSATION_DB else 0f
            val effectiveGainDb = (config.gainDb + bluetoothBoost)
                .coerceIn(MicrophoneDsp.MIN_GAIN_DB, MicrophoneDsp.MAX_GAIN_DB)

            MicrophoneDsp.processFrame(
                frame,
                effectiveGainDb,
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
                    "Mic level route=${activeRoute?.name ?: "?"} inPeakDb=${dspState.rawInputPeakDb} prePeakDb=${dspState.preLimiterPeakDb} rmsDb=$rmsDb limiter=${dspState.limiterGain} agc=${dspState.agcGain}",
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

    private fun activateBluetoothRoute(device: AudioDeviceInfo): Boolean {
        captureRouteSnapshot()
        // Mark the route as ours before changing the global mode so our own
        // MODE_IN_COMMUNICATION never looks like a VoIP call to isCallBusy().
        bluetoothRouteActive = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
                // Communication device selection is asynchronous; wait until the
                // system confirms the requested Bluetooth device before opening
                // AudioRecord, otherwise we could record from the built-in mic.
                val deadline = SystemClock.elapsedRealtime() + BLUETOOTH_CONNECT_TIMEOUT_MS
                var selected: AudioDeviceInfo? = null
                while (running.get() && !yieldRequested.get() && SystemClock.elapsedRealtime() < deadline) {
                    selected = try { audioManager.communicationDevice } catch (_: Exception) { null }
                    if (selected?.id == device.id) break
                    sleepInterruptibly(50)
                }
                if (selected?.id == device.id) {
                    lastBluetoothProbeFailedAt = 0L
                    Log.i(TAG, "Bluetooth communication device selected: ${bluetoothLabel(device)}")
                    forceMuteMediaWhileSco()
                    return true
                }
                Log.w(TAG, "Timed out waiting for Bluetooth communication device: ${bluetoothLabel(device)}")
            }
            bluetoothRouteActive = false
            restoreAudioRoute()
            return false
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
        forceMuteMediaWhileSco()
        return true
    }

    /**
     * Bluetooth HFP/SCO microphones and A2DP high-quality playback cannot run
     * together. Save the normal output volume before any route change, then
     * mute STREAM_MUSIC for the entire capture (including the built-in fallback
     * when the glasses are off).
     */
    private fun muteMediaForCapture() {
        if (savedMediaVolume != null) return
        mediaVolumeGeneration.incrementAndGet()
        try {
            val original = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            savedMediaVolume = original
            if (original != 0) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                Log.i(TAG, "Media muted $original -> 0 for microphone capture")
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not mute media for microphone capture", error)
        }
    }

    /**
     * MIUI may keep a separate bt_sco_hs volume bucket (older versions left it
     * at 30). Once the communication device is actually SCO, force STREAM_MUSIC
     * to 0 again so the 8/16 kHz call route never becomes audible.
     */
    private fun forceMuteMediaWhileSco() {
        try {
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (current != 0) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                Log.i(TAG, "SCO media bucket forced $current -> 0")
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not force-mute media on SCO route", error)
        }
    }

    /**
     * Must run AFTER clearCommunicationDevice()/mode restore so the volume is
     * written to the real active output bucket (bt_a2dp / speaker), not to the
     * dying SCO bucket. This is what makes sound return without toggling the
     * microphone on and off again.
     */
    private fun restoreMediaVolumeAfterCapture() {
        val original = savedMediaVolume ?: return
        savedMediaVolume = null
        val generation = mediaVolumeGeneration.get()
        val handler = Handler(Looper.getMainLooper())
        fun applyStage(stage: String) {
            // A new capture may have started during the 150/400 ms retry window.
            if (running.get() || mediaVolumeGeneration.get() != generation) return
            try {
                val before = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0)
                val after = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                Log.i(TAG, "Media volume restore[$stage]: $before -> $after (target $original)")
            } catch (error: Exception) {
                Log.w(TAG, "Could not restore media volume after mic stop", error)
            }
        }
        applyStage("now")
        // Android/MIUI can finish switching the active output from SCO back to
        // A2DP slightly asynchronously; repeat after the switch so the real
        // media bucket definitely gets the saved value.
        handler.postDelayed({ applyStage("+150ms") }, 150)
        handler.postDelayed({ applyStage("+400ms") }, 400)
    }

    private fun captureRouteSnapshot() {
        if (routeSnapshot != null) return
        val communicationId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try { audioManager.communicationDevice?.id } catch (_: Exception) { null }
        } else {
            null
        }
        val scoOn = try {
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn
        } catch (_: Exception) {
            false
        }
        val speakerOn = try { audioManager.isSpeakerphoneOn } catch (_: Exception) { false }
        routeSnapshot = AudioRouteSnapshot(
            mode = try { audioManager.mode } catch (_: Exception) { AudioManager.MODE_NORMAL },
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

    private fun handleAudioDevicesChanged(devices: Array<out AudioDeviceInfo>?, added: Boolean) {
        if (!running.get() || devices == null) return
        if (devices.none { isBluetoothInput(it) || isBluetoothOutput(it) }) return
        lastBluetoothProbeFailedAt = 0L
        val current = activeRoute ?: return
        val desired = if (config.preferBluetoothMic) findBluetoothInput() else null
        val desiredId = desired?.id
        val currentId = current.device?.id
        if (desiredId != currentId) {
            routeChangeRequested.set(true)
            return
        }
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
        if (route.bluetooth && route.device != null) {
            val preferred = try {
                audioRecord.setPreferredDevice(route.device)
            } catch (error: Exception) {
                Log.w(TAG, "setPreferredDevice failed for ${route.name}", error)
                false
            }
            Log.i(TAG, "Preferred Bluetooth microphone ${route.name}: accepted=$preferred")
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