package com.apir.gemacast

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Allocation-free input gain, voice-clarity EQ, speech AGC and peak limiter used
 * before microphone PCM16 transport. Gain is limited to -20..+20 dB. The limiter
 * applies attack immediately and releases by at most 0.08 linear gain per 20 ms frame.
 */
internal class MicrophoneDspState {
    var limiterGain: Double = 1.0
    var agcGain: Double = 1.0
    var speechEnvelope: Double = 0.0
    var agcInitialized: Boolean = false
    var preLimiterPeakDb: Float = -96f
    var rawInputPeakDb: Float = -96f

    // Transposed direct-form II filter memories for the voice-clarity chain.
    var hpZ1: Double = 0.0
    var hpZ2: Double = 0.0
    var peakZ1: Double = 0.0
    var peakZ2: Double = 0.0
    var shelfZ1: Double = 0.0
    var shelfZ2: Double = 0.0
    var clarityScratch: DoubleArray = DoubleArray(0)
}

internal object MicrophoneDsp {
    const val MIN_GAIN_DB = -20f
    const val MAX_GAIN_DB = 20f
    private const val LIMITER_CEILING = 0.89
    private const val SAMPLE_RATE = 48_000.0

    // Software speech AGC: target roughly -18 dBFS RMS so peaks retain headroom
    // for PC speech recognition instead of pinning at 0 dBFS.
    private const val AGC_TARGET_RMS = 0.1259 // -18 dBFS
    private const val AGC_MIN_GAIN = 0.2512 // -12 dB
    private const val AGC_MAX_GAIN = 3.9811 // +12 dB
    private const val AGC_GATE_RMS = 0.01 // -40 dBFS
    private const val AGC_ENV_ATTACK = 0.35
    private const val AGC_ENV_RELEASE = 0.05
    private const val AGC_GAIN_ATTACK = 0.40
    private const val AGC_GAIN_RELEASE = 0.06

    private data class Biquad(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double,
    )

    // Tuned from the user's 154 s glasses-mic recording (F0 ~123 Hz, 88% of energy
    // below 1 kHz, only 3.2% in 2-4 kHz and 0.7% above 4 kHz): remove handling
    // rumble, add a gentle 2.4 kHz presence peak and a 4 kHz air shelf so
    // WeChat/WeType's recognizer gets clearer consonants without harshness.
    private val HIGH_PASS = highPass(90.0, 0.70710678)
    private val PRESENCE_PEAK = peaking(2400.0, 3.5, 0.9)
    private val PRESENCE_SHELF = highShelf(4000.0, 2.0, 0.7)

    private fun normalize(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double): Biquad =
        Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

    private fun highPass(frequency: Double, q: Double): Biquad {
        val w0 = 2.0 * Math.PI * frequency / SAMPLE_RATE
        val alpha = sin(w0) / (2.0 * q)
        val cosine = cos(w0)
        return normalize(
            (1.0 + cosine) / 2.0,
            -(1.0 + cosine),
            (1.0 + cosine) / 2.0,
            1.0 + alpha,
            -2.0 * cosine,
            1.0 - alpha,
        )
    }

    private fun peaking(frequency: Double, gainDb: Double, q: Double): Biquad {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * Math.PI * frequency / SAMPLE_RATE
        val alpha = sin(w0) / (2.0 * q)
        val cosine = cos(w0)
        return normalize(
            1.0 + alpha * a,
            -2.0 * cosine,
            1.0 - alpha * a,
            1.0 + alpha / a,
            -2.0 * cosine,
            1.0 - alpha / a,
        )
    }

    private fun highShelf(frequency: Double, gainDb: Double, slope: Double): Biquad {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * Math.PI * frequency / SAMPLE_RATE
        val cosine = cos(w0)
        val alpha = sin(w0) / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
        val sqrtA2Alpha = 2.0 * sqrt(a) * alpha
        return normalize(
            a * ((a + 1.0) + (a - 1.0) * cosine + sqrtA2Alpha),
            -2.0 * a * ((a - 1.0) + (a + 1.0) * cosine),
            a * ((a + 1.0) + (a - 1.0) * cosine - sqrtA2Alpha),
            (a + 1.0) - (a - 1.0) * cosine + sqrtA2Alpha,
            2.0 * ((a - 1.0) - (a + 1.0) * cosine),
            (a + 1.0) - (a - 1.0) * cosine - sqrtA2Alpha,
        )
    }

    private fun applyVoiceClarity(frame: ShortArray, state: MicrophoneDspState) {
        if (state.clarityScratch.size != frame.size) {
            state.clarityScratch = DoubleArray(frame.size)
        }
        val out = state.clarityScratch
        for (index in frame.indices) {
            var sample = frame[index].toDouble() / 32768.0

            var filtered = HIGH_PASS.b0 * sample + state.hpZ1
            state.hpZ1 = HIGH_PASS.b1 * sample - HIGH_PASS.a1 * filtered + state.hpZ2
            state.hpZ2 = HIGH_PASS.b2 * sample - HIGH_PASS.a2 * filtered
            sample = filtered

            filtered = PRESENCE_PEAK.b0 * sample + state.peakZ1
            state.peakZ1 = PRESENCE_PEAK.b1 * sample - PRESENCE_PEAK.a1 * filtered + state.peakZ2
            state.peakZ2 = PRESENCE_PEAK.b2 * sample - PRESENCE_PEAK.a2 * filtered
            sample = filtered

            filtered = PRESENCE_SHELF.b0 * sample + state.shelfZ1
            state.shelfZ1 = PRESENCE_SHELF.b1 * sample - PRESENCE_SHELF.a1 * filtered + state.shelfZ2
            state.shelfZ2 = PRESENCE_SHELF.b2 * sample - PRESENCE_SHELF.a2 * filtered
            out[index] = filtered
        }
    }

    fun processFrame(
        frame: ShortArray,
        gainDb: Float,
        agcEnabled: Boolean,
        limiterEnabled: Boolean,
        state: MicrophoneDspState,
    ) {
        var rawInputPeak = 0
        for (sample in frame) {
            val magnitude = abs(sample.toInt())
            if (magnitude > rawInputPeak) rawInputPeak = magnitude
        }
        state.rawInputPeakDb = if (rawInputPeak > 0) {
            (20.0 * log10(rawInputPeak / 32768.0)).toFloat()
        } else {
            -96f
        }
        applyVoiceClarity(frame, state)
        val filtered = state.clarityScratch
        val inputGain = 10.0.pow(gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB).toDouble() / 20.0)
        var sumSquares = 0.0
        var rawPeak = 0.0
        for (normalized in filtered) {
            sumSquares += normalized * normalized
            rawPeak = maxOf(rawPeak, abs(normalized))
        }
        val rawRms = sqrt(sumSquares / frame.size)

        if (agcEnabled) {
            if (rawRms >= AGC_GATE_RMS) {
                if (!state.agcInitialized || state.speechEnvelope < AGC_GATE_RMS) {
                    // Start a new utterance at the right level immediately.
                    state.speechEnvelope = rawRms
                    state.agcGain = (AGC_TARGET_RMS / rawRms).coerceIn(AGC_MIN_GAIN, AGC_MAX_GAIN)
                    state.agcInitialized = true
                } else {
                    val envAlpha = if (rawRms > state.speechEnvelope) AGC_ENV_ATTACK else AGC_ENV_RELEASE
                    state.speechEnvelope += envAlpha * (rawRms - state.speechEnvelope)
                    val desired = (AGC_TARGET_RMS / state.speechEnvelope.coerceAtLeast(AGC_GATE_RMS))
                        .coerceIn(AGC_MIN_GAIN, AGC_MAX_GAIN)
                    val gainAlpha = if (desired < state.agcGain) AGC_GAIN_ATTACK else AGC_GAIN_RELEASE
                    state.agcGain += gainAlpha * (desired - state.agcGain)
                }
            } else {
                // Hold the current gain through short pauses and let the speech
                // envelope decay; never boost the noise floor during silence.
                state.speechEnvelope *= 0.98
                if (state.speechEnvelope < AGC_GATE_RMS) state.speechEnvelope = 0.0
            }
        } else {
            state.agcGain = 1.0
            state.speechEnvelope = 0.0
            state.agcInitialized = false
        }

        val totalGain = inputGain * state.agcGain
        val scaledPeak = rawPeak * totalGain
        state.preLimiterPeakDb = if (scaledPeak > 0.0) {
            (20.0 * log10(scaledPeak)).toFloat()
        } else {
            -96f
        }

        val targetLimiterGain = if (
            limiterEnabled && scaledPeak > LIMITER_CEILING
        ) {
            LIMITER_CEILING / scaledPeak
        } else {
            1.0
        }
        val limiterGain = if (targetLimiterGain < state.limiterGain) {
            targetLimiterGain
        } else {
            min(1.0, state.limiterGain + 0.08)
        }

        for (index in frame.indices) {
            frame[index] = (filtered[index] * 32767.0 * totalGain * limiterGain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        state.limiterGain = limiterGain
    }
}