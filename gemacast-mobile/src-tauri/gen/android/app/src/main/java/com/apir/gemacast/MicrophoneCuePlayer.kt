package com.apir.gemacast

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin

/**
 * Plays the short microphone ready/stopped cues.
 *
 * Kept separate from [MicrophoneCapture] so capture/route code does not also own
 * PCM synthesis, AudioTrack lifecycle and cue-session gating. The capture
 * supplies only three facts: whether it is still ready, whether a newer capture
 * superseded it, and which built-in speaker output to prefer.
 */
internal class MicrophoneCuePlayer(
    private val tag: String,
    private val builtInSpeakerOutput: () -> AudioDeviceInfo?,
    private val captureReady: () -> Boolean,
    private val superseded: () -> Boolean,
    private val onBluetoothReadyPlayed: () -> Unit,
) {
    private val readyCueConsumed = AtomicBoolean(false)

    fun launchReady(bluetooth: Boolean, delayMs: Long) {
        if (!readyCueConsumed.compareAndSet(false, true)) {
            Log.i(tag, "Mic cue ready skipped: already cued in this capture session")
            return
        }
        Thread({
            if (delayMs > 0L) {
                try {
                    Thread.sleep(delayMs)
                } catch (_: InterruptedException) {
                    Thread.interrupted()
                }
            }
            if (!captureReady() || superseded()) {
                Log.i(tag, "Mic cue ready skipped: capture no longer ready")
                return@Thread
            }
            if (bluetooth) {
                play(
                    start = true,
                    viaBluetoothCall = true,
                    masterScale = 0.5f,
                    abortIfSuperseded = true,
                    onPlayed = onBluetoothReadyPlayed,
                )
            } else {
                play(
                    start = true,
                    viaBluetoothCall = false,
                    abortIfSuperseded = true,
                )
            }
        }, "GemaCast-ReadyCue").apply {
            isDaemon = true
            start()
        }
    }

    fun play(
        start: Boolean,
        viaBluetoothCall: Boolean,
        masterScale: Float = 1f,
        ackOnly: Boolean = false,
        abortIfSuperseded: Boolean = false,
        onPlayed: (() -> Unit)? = null,
    ): Boolean {
        val usage = if (viaBluetoothCall) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_NOTIFICATION_EVENT
        }
        val attributes = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        // SCO tones must not rely on a leading silence to "wait out" the output
        // path: MIUI can stop the track before the tone reaches the glasses.
        // Put the ping at the very start and keep silent trailing audio in the
        // same track, so the tone drains fully before stop()/release.
        val shortTailOnly = viaBluetoothCall && !ackOnly
        val trailingSilenceMs = when {
            ackOnly -> 120
            // Stop cue keeps its short hint but stays out of the way of the
            // A2DP reconnect: 150 ms tone + 70 ms tail (220 ms total on SCO).
            viaBluetoothCall -> if (start) 420 else 70
            else -> 60
        }
        val pcm = buildPcm(start, 0, shortTailOnly, masterScale, trailingSilenceMs, ackOnly)
        val durationMs = pcm.size * 1000L / SAMPLE_RATE
        val cuePeak = pcm.maxOfOrNull { abs(it.toInt()) } ?: 0
        val cuePeakDb = if (cuePeak > 0) {
            (20.0 * log10(cuePeak / 32768.0))
        } else {
            -96.0
        }
        var track: AudioTrack? = null
        return try {
            val minBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val bufferBytes = maxOf(minBuffer, pcm.size * 2)
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            val written = track.write(pcm, 0, pcm.size)
            val ok = written > 0
            if (!viaBluetoothCall) {
                val speaker = builtInSpeakerOutput()
                if (speaker != null) {
                    val accepted = try {
                        track.setPreferredDevice(speaker)
                    } catch (_: Exception) {
                        false
                    }
                    Log.i(tag, "Mic cue phone speaker preferred: accepted=$accepted")
                }
            }
            if (ok) track.play()
            if (ok) {
                try { onPlayed?.invoke() } catch (_: Exception) {}
            }
            Log.i(
                tag,
                "Mic cue ${if (start) "ready" else "stopped"}${if (ackOnly) "-ack" else ""} " +
                    "usage=${if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) "voice" else "notification"} " +
                    "cue=${if (start) "13" else "12"} " +
                    "bluetoothCall=$viaBluetoothCall ok=$ok ms=$durationMs " +
                    "peakDb=${Math.round(cuePeakDb * 10.0) / 10.0}",
            )
            if (ok) {
                // stop() interrupts the worker thread while cleanup is still
                // playing the release cue. Keep the track alive for its whole
                // duration (including trailing silence) instead of cutting it.
                Thread.interrupted()
                val deadline = SystemClock.uptimeMillis() + durationMs + 45L
                while (true) {
                    if (abortIfSuperseded && superseded()) {
                        Log.i(tag, "Mic cue cut short: newer capture took over")
                        break
                    }
                    if (start && abortIfSuperseded && !captureReady()) {
                        Log.i(tag, "Mic cue ready cut short: capture no longer ready")
                        break
                    }
                    val remaining = deadline - SystemClock.uptimeMillis()
                    if (remaining <= 0L) break
                    try {
                        Thread.sleep(minOf(remaining, 20L))
                    } catch (_: InterruptedException) {
                        Thread.interrupted()
                    }
                }
            }
            ok
        } catch (error: Exception) {
            Log.w(tag, "Mic cue unavailable", error)
            false
        } finally {
            try {
                track?.stop()
            } catch (_: Exception) {}
            try {
                track?.release()
            } catch (_: Exception) {}
        }
    }

    companion object {
        private const val SAMPLE_RATE = 48_000

        /** Pure PCM synthesizer for the rising ready cue / falling stopped cue. */
        internal fun buildPcm(
            start: Boolean,
            leadingSilenceMs: Int = 0,
            shortTailOnly: Boolean = false,
            masterScale: Float = 1f,
            trailingSilenceMs: Int = 0,
            ackOnly: Boolean = false,
        ): ShortArray {
            val toneMs = when {
                ackOnly -> 100
                // SCO on the glasses can drop the first 100-200 ms. Keep a
                // longer flat plateau so the audible part stays the same even when
                // bring-up eats more or less of the opening.
                // Stop cue is only a short confirmation hint (~150 ms tone,
                // 220 ms total on Bluetooth) and must not delay media recovery.
                shortTailOnly -> if (start) 400 else 150
                start -> 330
                else -> 170
            }
            val totalMs = toneMs + leadingSilenceMs + trailingSilenceMs
            val total = SAMPLE_RATE * totalMs / 1000
            val mix = DoubleArray(total)

            fun addGlide(startMs: Int, lengthMs: Int, fromHz: Double, toHz: Double, amp: Double, tau: Double) {
                val startIndex = SAMPLE_RATE * startMs / 1000
                val length = SAMPLE_RATE * lengthMs / 1000
                val attackSamples = (SAMPLE_RATE * 0.003).toInt().coerceAtLeast(1)
                val tailSamples = (SAMPLE_RATE * 0.012).toInt().coerceAtLeast(1)
                var phase = 0.0
                val ratio = toHz / fromHz
                for (i in 0 until length) {
                    val index = startIndex + i
                    if (index >= total) break
                    val t = i.toDouble() / SAMPLE_RATE
                    val attack = (i.toDouble() / attackSamples).coerceAtMost(1.0)
                    val tail = ((length - i).toDouble() / tailSamples).coerceAtMost(1.0)
                    val freq = fromHz * Math.pow(ratio, i.toDouble() / length)
                    phase += 2.0 * PI * freq / SAMPLE_RATE
                    mix[index] += amp * sin(phase) * attack * exp(-t / tau) * tail
                }
            }

            fun addGlideTone(
                startMs: Int,
                holdMs: Int,
                glideMs: Int,
                fromHz: Double,
                toHz: Double,
                amp: Double,
                attackMs: Double,
                releaseMs: Double,
                secondHarmonic: Double,
            ) {
                val startIndex = SAMPLE_RATE * startMs / 1000
                val holdSamples = SAMPLE_RATE * holdMs / 1000
                val glideSamples = SAMPLE_RATE * glideMs / 1000
                val length = holdSamples + glideSamples
                val attackSamples = (SAMPLE_RATE * attackMs / 1000.0).toInt().coerceAtLeast(1)
                val releaseSamples = (SAMPLE_RATE * releaseMs / 1000.0).toInt().coerceAtLeast(1)
                val ratio = toHz / fromHz
                var phase = 0.0
                for (i in 0 until length) {
                    val index = startIndex + i
                    if (index >= total) break
                    val attack = (i.toDouble() / attackSamples).coerceAtMost(1.0)
                    val release = ((length - i).toDouble() / releaseSamples).coerceAtMost(1.0)
                    val freq = if (i < holdSamples) {
                        fromHz
                    } else {
                        val p = (i - holdSamples).toDouble() / glideSamples.coerceAtLeast(1)
                        fromHz * Math.pow(ratio, p.coerceAtMost(1.0))
                    }
                    phase += 2.0 * PI * freq / SAMPLE_RATE
                    val tone = sin(phase) + secondHarmonic * sin(2.0 * phase)
                    mix[index] += amp * tone * attack * release
                }
            }

            if (ackOnly) {
                // First half of the start water-drop: the short rising "bloop".
                addGlide(leadingSilenceMs, 90, 430.0, 610.0, 0.90, 0.040)
            } else if (shortTailOnly) {
                // Start uses 13 (rising 330→523.25 Hz), stop uses 12
                // (falling 523.25→330 Hz). Hold the opening pitch first and put
                // the glide at the end, matching the tail that was auditioned;
                // the flat lead-in also survives SCO bring-up eating 100-200 ms.
                if (start) {
                    addGlideTone(leadingSilenceMs, 180, 220, 330.0, 523.25, 0.35, 18.0, 100.0, 0.04)
                } else {
                    // Halve the stop cue tone (460 -> 230 ms); a brief falling
                    // blip is enough to know capture stopped and saves stop latency.
                    addGlideTone(leadingSilenceMs, 110, 120, 523.25, 330.0, 0.35, 18.0, 100.0, 0.04)
                }
            } else if (start) {
                // Built-in route: same 13 rising glide, shorter lead-in.
                addGlideTone(leadingSilenceMs, 110, 220, 330.0, 523.25, 0.35, 18.0, 100.0, 0.04)
            } else {
                // Built-in route: same 12 falling glide, shortened stop hint.
                addGlideTone(leadingSilenceMs, 50, 120, 523.25, 330.0, 0.35, 18.0, 100.0, 0.04)
            }

            var peak = 0.0
            for (value in mix) {
                val magnitude = abs(value)
                if (magnitude > peak) peak = magnitude
            }
            // Call volume on the glasses can be much louder than media volume, so
            // normalize the whole cue down to a subtle hint instead of scaling raw.
            // The same peak is used for start and stop so the lower-pitched stop
            // cue is not an extra ~1.6 dB quieter on top of its lower frequency.
            // Start 0.0255, stop 0.0180; Bluetooth stop is ~3 dB softer.
            val master = (if (start) 0.0255 else 0.0180) * masterScale
            val scale = if (peak > 0.0) master / peak else 0.0
            return ShortArray(total) { index ->
                (mix[index] * scale * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
            }
        }
    }
}