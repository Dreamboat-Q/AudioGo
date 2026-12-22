package com.apir.gemacast

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Allocation-free input gain and peak limiter used before microphone PCM16 transport.
 * Gain is limited to the AudioRelay-style range -12..+20 dB. The limiter applies
 * attack immediately and releases by at most 0.08 linear gain per 20 ms frame.
 */
internal object MicrophoneDsp {
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 20f
    private const val LIMITER_CEILING = 0.98

    fun processFrame(
        frame: ShortArray,
        gainDb: Float,
        limiterEnabled: Boolean,
        previousLimiterGain: Double,
    ): Double {
        val inputGain = 10.0.pow(gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB).toDouble() / 20.0)
        var inputPeak = 0.0
        for (sample in frame) {
            inputPeak = maxOf(inputPeak, abs(sample.toDouble()) / 32768.0)
        }

        val targetLimiterGain = if (
            limiterEnabled && inputPeak * inputGain > LIMITER_CEILING
        ) {
            LIMITER_CEILING / (inputPeak * inputGain)
        } else {
            1.0
        }
        val limiterGain = if (targetLimiterGain < previousLimiterGain) {
            targetLimiterGain
        } else {
            minOf(1.0, previousLimiterGain + 0.08)
        }

        for (index in frame.indices) {
            frame[index] = (frame[index].toDouble() * inputGain * limiterGain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return limiterGain
    }
}