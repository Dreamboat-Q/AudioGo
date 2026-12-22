package com.apir.gemacast

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Allocation-free input gain, speech AGC and peak limiter used before microphone PCM16 transport.
 * Gain is limited to -20..+20 dB. The limiter applies
 * attack immediately and releases by at most 0.08 linear gain per 20 ms frame.
 */
internal class MicrophoneDspState {
    var limiterGain: Double = 1.0
    var agcGain: Double = 1.0
    var speechEnvelope: Double = 0.0
    var agcInitialized: Boolean = false
    var preLimiterPeakDb: Float = -96f
}

internal object MicrophoneDsp {
    const val MIN_GAIN_DB = -20f
    const val MAX_GAIN_DB = 20f
    private const val LIMITER_CEILING = 0.89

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

    fun processFrame(
        frame: ShortArray,
        gainDb: Float,
        agcEnabled: Boolean,
        limiterEnabled: Boolean,
        state: MicrophoneDspState,
    ) {
        val inputGain = 10.0.pow(gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB).toDouble() / 20.0)
        var sumSquares = 0.0
        var rawPeak = 0.0
        for (sample in frame) {
            val normalized = sample.toDouble() / 32768.0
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
            frame[index] = (frame[index].toDouble() * totalGain * limiterGain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        state.limiterGain = limiterGain
    }
}