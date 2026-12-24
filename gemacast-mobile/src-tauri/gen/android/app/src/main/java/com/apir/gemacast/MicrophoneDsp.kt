package com.apir.gemacast

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal data class Biquad(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
)

/**
 * Allocation-free input tone shaping, single slow per-utterance leveler and
 * peak limiter used before microphone PCM16 transport.
 *
 * The leveler is deliberately simple so WeChat Input's own recognizer receives
 * a clean, predictable signal:
 *  - silence is never boosted (the gain is frozen below -55 dBFS);
 *  - each utterance starts from its measured level; louder speech turns the
 *    gain down immediately, quieter speech ramps up over a few hundred ms;
 *  - there is no separate pre-gain loop, so gain cannot wind up during pauses;
 *  - a -3 dBFS sample ceiling leaves headroom for recognizer-side processing and
 *    never clips the waveform.
 */
internal class MicrophoneDspState {
    var limiterGain: Double = 1.0
    var levelGainDb: Double = 0.0
    var speechEnvelopeDb: Double = 0.0
    var speechActive: Boolean = false
    var preLimiterPeakDb: Float = -96f
    var rawInputPeakDb: Float = -96f
    var presenceDb: Float = Float.NaN
    var shelfDb: Float = Float.NaN
    var presenceBiquad: Biquad? = null
    var shelfBiquad: Biquad? = null

    // Transposed direct-form II filter memories for the tone-shaping chain.
    var hpZ1: Double = 0.0
    var hpZ2: Double = 0.0
    var peakZ1: Double = 0.0
    var peakZ2: Double = 0.0
    var shelfZ1: Double = 0.0
    var shelfZ2: Double = 0.0
    var clarityScratch: DoubleArray = DoubleArray(0)
}

internal object MicrophoneDsp {
    const val TARGET_SPEECH_DB = -22.0
    const val MIN_LEVEL_GAIN_DB = -6.0
    const val MAX_LEVEL_GAIN_DB = 18.0
    const val SPEECH_GATE_DB = -55.0

    private const val LIMITER_CEILING_DB = -3.0
    private const val LIMITER_CEILING = 0.70794578 // -3.0 dBFS
    private val LIMITER_CEILING_SAMPLE = (LIMITER_CEILING * 32767.0).roundToInt()

    // Per-20 ms-frame smoothing factors (48 kHz / 960 samples).
    private const val ENVELOPE_JUMP_DB = 6.0
    private const val ENVELOPE_ATTACK = 0.20
    private const val ENVELOPE_RELEASE = 0.04
    private const val GAIN_DOWN_ALPHA = 0.35
    private const val GAIN_UP_ALPHA = 0.06
    private const val ONSET_GAIN_UP_ALPHA = 0.12
    private const val LIMITER_RELEASE_STEP = 0.04

    private const val SAMPLE_RATE = 48_000.0
    private val HIGH_PASS = highPass(90.0, 0.70710678)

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
        val presence = state.presenceBiquad ?: peaking(2400.0, 3.5, 0.9)
        val shelf = state.shelfBiquad ?: highShelf(4000.0, 2.0, 0.7)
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

            filtered = presence.b0 * sample + state.peakZ1
            state.peakZ1 = presence.b1 * sample - presence.a1 * filtered + state.peakZ2
            state.peakZ2 = presence.b2 * sample - presence.a2 * filtered
            sample = filtered

            filtered = shelf.b0 * sample + state.shelfZ1
            state.shelfZ1 = shelf.b1 * sample - shelf.a1 * filtered + state.shelfZ2
            state.shelfZ2 = shelf.b2 * sample - shelf.a2 * filtered
            out[index] = filtered
        }
    }

    private fun updateClarityEq(state: MicrophoneDspState, tuning: MicrophoneTuning) {
        if (state.presenceBiquad == null || abs(state.presenceDb - tuning.presenceDb) >= 0.15f) {
            state.presenceBiquad = peaking(2400.0, tuning.presenceDb.toDouble(), 0.9)
            state.presenceDb = tuning.presenceDb
        }
        if (state.shelfBiquad == null || abs(state.shelfDb - tuning.shelfDb) >= 0.15f) {
            state.shelfBiquad = highShelf(4000.0, tuning.shelfDb.toDouble(), 0.7)
            state.shelfDb = tuning.shelfDb
        }
    }

    fun processFrame(
        frame: ShortArray,
        tuning: MicrophoneTuning,
        agcEnabled: Boolean,
        limiterEnabled: Boolean,
        state: MicrophoneDspState,
    ) {
        var rawInputPeak = 0
        var rawSumSquares = 0.0
        for (sample in frame) {
            val value = sample.toInt()
            val magnitude = abs(value)
            if (magnitude > rawInputPeak) rawInputPeak = magnitude
            val normalized = value / 32768.0
            rawSumSquares += normalized * normalized
        }
        state.rawInputPeakDb = if (rawInputPeak > 0) {
            (20.0 * log10(rawInputPeak / 32768.0)).toFloat().coerceAtLeast(-96f)
        } else {
            -96f
        }
        val rawRmsDb = if (rawSumSquares > 0.0) {
            (10.0 * log10(rawSumSquares / frame.size)).toFloat().coerceAtLeast(-96f)
        } else {
            -96f
        }

        updateClarityEq(state, tuning)
        applyVoiceClarity(frame, state)
        val filtered = state.clarityScratch

        if (agcEnabled) {
            val rawDb = rawRmsDb.toDouble()
            if (rawDb > SPEECH_GATE_DB) {
                val desired = (TARGET_SPEECH_DB - rawDb)
                    .coerceIn(MIN_LEVEL_GAIN_DB, MAX_LEVEL_GAIN_DB)
                if (!state.speechActive) {
                    // New utterance: start from its actual level instead of the
                    // gain left over from the previous one. Turn down at once if
                    // this is louder; ramp up quickly if it is quiet.
                    state.speechEnvelopeDb = rawDb
                    state.speechActive = true
                    if (desired < state.levelGainDb) {
                        state.levelGainDb = desired
                    } else {
                        state.levelGainDb += ONSET_GAIN_UP_ALPHA * (desired - state.levelGainDb)
                    }
                } else if (rawDb > state.speechEnvelopeDb + ENVELOPE_JUMP_DB) {
                    // Sudden loud syllable inside an utterance: drop gain before
                    // it reaches the limiter, then let the envelope settle.
                    state.speechEnvelopeDb = rawDb
                    if (desired < state.levelGainDb) {
                        state.levelGainDb = desired
                    }
                } else {
                    val envAlpha = if (rawDb > state.speechEnvelopeDb) ENVELOPE_ATTACK else ENVELOPE_RELEASE
                    state.speechEnvelopeDb += envAlpha * (rawDb - state.speechEnvelopeDb)
                    val nextDesired = (TARGET_SPEECH_DB - state.speechEnvelopeDb)
                        .coerceIn(MIN_LEVEL_GAIN_DB, MAX_LEVEL_GAIN_DB)
                    val gainAlpha = if (nextDesired < state.levelGainDb) GAIN_DOWN_ALPHA else GAIN_UP_ALPHA
                    state.levelGainDb += gainAlpha * (nextDesired - state.levelGainDb)
                }
            } else {
                // Freeze the gain through pauses; never amplify the noise floor.
                state.speechActive = false
            }
        } else {
            state.levelGainDb = 0.0
            state.speechEnvelopeDb = 0.0
            state.speechActive = false
        }

        val inputGain = 10.0.pow(state.levelGainDb / 20.0)
        var rawPeak = 0.0
        for (normalized in filtered) {
            rawPeak = maxOf(rawPeak, abs(normalized))
        }
        val scaledPeak = rawPeak * inputGain
        state.preLimiterPeakDb = if (scaledPeak > 0.0) {
            (20.0 * log10(scaledPeak)).toFloat().coerceAtLeast(-96f)
        } else {
            -96f
        }

        val targetLimiterGain = if (limiterEnabled && scaledPeak > LIMITER_CEILING) {
            LIMITER_CEILING / scaledPeak
        } else {
            1.0
        }
        val limiterGain = if (targetLimiterGain < state.limiterGain) {
            targetLimiterGain
        } else {
            min(1.0, state.limiterGain + LIMITER_RELEASE_STEP)
        }

        val sampleLimit = if (limiterEnabled) LIMITER_CEILING_SAMPLE else Short.MAX_VALUE.toInt()
        for (index in frame.indices) {
            frame[index] = (filtered[index] * 32767.0 * inputGain * limiterGain)
                .roundToInt()
                .coerceIn(-sampleLimit, sampleLimit)
                .toShort()
        }
        state.limiterGain = limiterGain
    }
}