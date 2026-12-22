package com.apir.gemacast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

internal data class MicrophoneConfig(
    val gainDb: Float = 0f,
    val limiter: Boolean = true,
    val noiseSuppression: Boolean = true,
    val agc: Boolean = false,
    val aec: Boolean = false,
    val inputSource: String = "MIC",
    val autoYield: Boolean = true,
    val autoResume: Boolean = true,
)

internal data class MicrophoneEffectsState(
    val noiseSuppression: Boolean,
    val agc: Boolean,
    val aec: Boolean,
)

/**
 * Captures the phone microphone as 48 kHz mono PCM16 and sends fixed 20 ms
 * frames to the paired PC over TCP.
 *
 * Local apps always win the microphone: on Android 10+ we register an
 * AudioRecordingCallback and watch isClientSilenced(). When the OS silences our
 * capture because a call / voice message / recorder took over, we stop the
 * recorder and close the socket instead of holding a muted microphone open.
 * With autoResume enabled we probe again until the local app is done; with it
 * disabled the user resumes manually. Platform effects are optional and
 * device-dependent.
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
) {
    companion object {
        private const val TAG = "GemaCastMic"
        private const val SAMPLE_RATE = 48_000
        private const val FRAME_SAMPLES = 960
        private const val FRAME_BYTES = FRAME_SAMPLES * 2
        private const val YIELD_REASON_LOCAL_APP = "手机上的应用正在使用麦克风"
        private const val YIELD_REASON_IN_USE = "麦克风正被占用，等待释放"
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val running = AtomicBoolean(false)
    private val yieldRequested = AtomicBoolean(false)
    private val signalLock = Object()

    @Volatile private var worker: Thread? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var yieldReason: String? = null
    @Volatile private var suppressed = false
    @Volatile private var waitingForResume = false
    @Volatile private var callbackRegistered = false

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            if (!running.get() || !config.autoYield) return
            val current = recorder ?: return
            val silenced = configs?.any {
                it.clientAudioSessionId == current.audioSessionId && it.isClientSilenced
            } == true
            if (silenced) triggerYield(YIELD_REASON_LOCAL_APP)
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
        registerRecordingCallback()
        try {
            while (running.get()) {
                if (waitingForResume) {
                    synchronized(signalLock) {
                        while (running.get() && waitingForResume) signalLock.wait(500)
                    }
                    continue
                }
                if (suppressed) {
                    suppressed = false
                    yieldReason = null
                    onYield(false, null)
                }

                var localRecorder: AudioRecord? = null
                var noiseSuppressor: NoiseSuppressor? = null
                var automaticGainControl: AutomaticGainControl? = null
                var echoCanceler: AcousticEchoCanceler? = null
                var failure: Exception? = null
                try {
                    val audioRecord = createRecorder()
                    localRecorder = audioRecord
                    recorder = audioRecord
                    if (!running.get() || yieldRequested.get()) continue

                    if (config.noiseSuppression && NoiseSuppressor.isAvailable()) {
                        noiseSuppressor = runCatching {
                            NoiseSuppressor.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                        }.onFailure { Log.w(TAG, "Noise suppression unavailable", it) }.getOrNull()
                    }
                    if (config.agc && AutomaticGainControl.isAvailable()) {
                        automaticGainControl = runCatching {
                            AutomaticGainControl.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                        }.onFailure { Log.w(TAG, "Automatic gain control unavailable", it) }.getOrNull()
                    }
                    if (config.aec && AcousticEchoCanceler.isAvailable()) {
                        echoCanceler = runCatching {
                            AcousticEchoCanceler.create(audioRecord.audioSessionId)?.also { it.enabled = true }
                        }.onFailure { Log.w(TAG, "Acoustic echo cancellation unavailable", it) }.getOrNull()
                    }
                    onEffects(
                        MicrophoneEffectsState(
                            noiseSuppression = noiseSuppressor?.enabled == true,
                            agc = automaticGainControl?.enabled == true,
                            aec = echoCanceler?.enabled == true,
                        )
                    )

                    if (!running.get() || yieldRequested.get()) continue
                    if (config.autoYield && isCallMode()) {
                        triggerYield(YIELD_REASON_IN_USE)
                        continue
                    }
                    audioRecord.startRecording()
                    onLevel(-96f, -96f)

                    if (config.autoYield && isSilenced(audioRecord)) {
                        triggerYield(YIELD_REASON_LOCAL_APP)
                    }
                    captureFrames(audioRecord)
                } catch (error: SecurityException) {
                    if (running.get()) failure = error
                } catch (error: Exception) {
                    if (running.get() && !yieldRequested.get()) {
                        if (config.autoYield && isRecorderBusyError(error)) {
                            triggerYield(YIELD_REASON_IN_USE)
                        } else {
                            failure = error
                        }
                    }
                } finally {
                    try { localRecorder?.stop() } catch (_: Exception) {}
                    try { localRecorder?.release() } catch (_: Exception) {}
                    if (recorder === localRecorder) recorder = null
                    try { noiseSuppressor?.release() } catch (_: Exception) {}
                    try { automaticGainControl?.release() } catch (_: Exception) {}
                    try { echoCanceler?.release() } catch (_: Exception) {}
                    onEffects(MicrophoneEffectsState(noiseSuppression = false, agc = false, aec = false))
                    closeLink()
                }

                if (!running.get()) break
                if (failure != null) {
                    Log.e(TAG, "Microphone capture stopped", failure)
                    onError(failure.message ?: "麦克风采集失败")
                    running.set(false)
                    break
                }
                if (yieldRequested.getAndSet(false)) {
                    suppressed = true
                    onLevel(-96f, -96f)
                    onYield(true, yieldReason ?: YIELD_REASON_LOCAL_APP)
                    if (!config.autoResume) {
                        waitingForResume = true
                        continue
                    }
                    sleepInterruptibly(1_200)
                    continue
                }
                break
            }
        } catch (_: InterruptedException) {
            // stop() requests shutdown.
        } finally {
            unregisterRecordingCallback()
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            output = null
            if (running.getAndSet(false)) {
                onYield(false, null)
                onEffects(MicrophoneEffectsState(noiseSuppression = false, agc = false, aec = false))
            }
        }
    }

    private fun captureFrames(audioRecord: AudioRecord) {
        val frame = ShortArray(FRAME_SAMPLES)
        val bytes = ByteArray(FRAME_BYTES)
        var limiterGain = 1.0
        var frameCounter = 0
        var connectionFailureReported = false

        while (running.get() && !yieldRequested.get()) {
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

            // While a call is active, do not try to keep our recorder alive. The
            // system tells us the mode; waiting avoids replaying silence to the PC.
            if (config.autoYield && isCallMode()) {
                triggerYield(YIELD_REASON_IN_USE)
                break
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

            frameCounter += 1
            if (config.autoYield && frameCounter % 10 == 0 && isSilenced(audioRecord)) {
                triggerYield(YIELD_REASON_LOCAL_APP)
                break
            }
            if (yieldRequested.get()) break

            var inputPeak = 0.0
            val gainLinear = 10.0.pow(config.gainDb.coerceIn(MicrophoneDsp.MIN_GAIN_DB, MicrophoneDsp.MAX_GAIN_DB).toDouble() / 20.0)
            for (sample in frame) {
                inputPeak = maxOf(inputPeak, abs(sample.toDouble()) / 32768.0 * gainLinear)
            }

            limiterGain = MicrophoneDsp.processFrame(
                frame,
                config.gainDb,
                config.limiter,
                limiterGain,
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
            val peakDb = if (inputPeak > 0.0) (20.0 * log10(inputPeak)).toFloat() else -96f
            val rmsDb = if (rms > 0.0) (20.0 * log10(rms)).toFloat() else -96f
            onLevel(peakDb, rmsDb)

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

    private fun createRecorder(): AudioRecord {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBuffer > 0) { "AudioRecord rejected the 48 kHz mono PCM16 format: $minBuffer" }
        val audioRecord = AudioRecord(
            audioSource(config.inputSource),
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer * 2, FRAME_BYTES * 4),
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            try { audioRecord.release() } catch (_: Exception) {}
            throw IllegalStateException("Android could not initialize the microphone recorder")
        }
        return audioRecord
    }

    private fun registerRecordingCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !config.autoYield) return
        try {
            audioManager.registerAudioRecordingCallback(
                recordingCallback,
                Handler(Looper.getMainLooper()),
            )
            callbackRegistered = true
        } catch (error: Exception) {
            Log.w(TAG, "AudioRecordingCallback unavailable; falling back to polling", error)
        }
    }

    private fun unregisterRecordingCallback() {
        if (!callbackRegistered) return
        callbackRegistered = false
        try {
            audioManager.unregisterAudioRecordingCallback(recordingCallback)
        } catch (_: Exception) {}
    }

    private fun isSilenced(audioRecord: AudioRecord): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val sessionId = audioRecord.audioSessionId
            audioManager.activeRecordingConfigurations.any {
                it.clientAudioSessionId == sessionId && it.isClientSilenced
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isCallMode(): Boolean {
        return try {
            val mode = audioManager.mode
            mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Exception) {
            false
        }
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
                Thread.sleep(minOf(100L, millis))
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