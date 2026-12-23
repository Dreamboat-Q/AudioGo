package com.apir.gemacast

import android.content.Context
import android.util.Log
import kotlin.math.abs

/**
 * Per-route automatic microphone calibration. The phone UI intentionally has no
 * knobs: the first seconds of each capture learn the speaker's level, the
 * background floor and the resulting clarity/gate settings, then keep refining
 * them slowly across sessions. The learned numbers are tiny (three floats) and
 * are stored per Bluetooth product name / built-in microphone.
 */
internal data class AdaptiveMicTuning(
    val preGainDb: Float,
    val presenceDb: Float,
    val shelfDb: Float,
    val noiseGateDb: Float,
)

internal class AdaptiveMicSession(
    context: Context,
    routeIdentity: String,
    private val bluetooth: Boolean,
    private val routeLabel: String,
) {
    companion object {
        private const val TAG = "GemaCastMic"
        private const val PREFS = "audiogo_mic_adaptive_v1"
        private const val MIN_SPEECH_DB = -48f
        private const val MAX_SPEECH_DB = -12f
        private const val MIN_NOISE_DB = -70f
        private const val MAX_NOISE_DB = -30f
        private const val RETUNE_EVERY_FRAMES = 25
        private const val FLOOR_WINDOW_FRAMES = 125
        private const val FLOOR_BIN_COUNT = 48

        private fun round1(value: Float): Float = (Math.round(value * 10f) / 10f).toFloat()
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val storageKey = "profile_" + Integer.toHexString(routeIdentity.hashCode())
    private val floorBins = IntArray(FLOOR_BIN_COUNT)
    private var floorFrames = 0

    private var speechDb: Float
    private var noiseDb: Float
    private var learnedSpeechFrames: Int
    private var savedSpeechDb: Float
    private var savedNoiseDb: Float
    private var sessionFrames = 0
    private var sessionSpeechFrames = 0
    private var windowSpeechFrames = 0
    private var windowSpeechSum = 0.0
    private var lastLoggedTuning: AdaptiveMicTuning? = null

    var tuning: AdaptiveMicTuning = defaultTuning()
        private set

    init {
        val defaultSpeech = if (bluetooth) -24f else -22f
        val defaultNoise = if (bluetooth) -55f else -52f
        speechDb = prefs.getFloat("${storageKey}_speech", defaultSpeech)
            .coerceIn(MIN_SPEECH_DB, MAX_SPEECH_DB)
        noiseDb = prefs.getFloat("${storageKey}_noise", defaultNoise)
            .coerceIn(MIN_NOISE_DB, MAX_NOISE_DB)
        learnedSpeechFrames = prefs.getInt("${storageKey}_frames", 0).coerceAtLeast(0)
        savedSpeechDb = speechDb
        savedNoiseDb = noiseDb
        recomputeTuning(forceLog = true)
    }

    private fun defaultTuning(): AdaptiveMicTuning =
        if (bluetooth) {
            AdaptiveMicTuning(preGainDb = 0f, presenceDb = 3.5f, shelfDb = 2.0f, noiseGateDb = -46f)
        } else {
            AdaptiveMicTuning(preGainDb = 0f, presenceDb = 2.5f, shelfDb = 1.4f, noiseGateDb = -46f)
        }

    /** Called once per 20 ms frame with the raw (unprocessed) input RMS. */
    fun observe(rawRmsDb: Float): AdaptiveMicTuning {
        sessionFrames += 1
        observeFloor(rawRmsDb)

        val speechThreshold = maxOf(-50f, noiseDb + 8f)
        if (rawRmsDb > speechThreshold && rawRmsDb < -1.5f) {
            sessionSpeechFrames += 1
            windowSpeechFrames += 1
            windowSpeechSum += rawRmsDb.toDouble()
        }

        if (sessionFrames % RETUNE_EVERY_FRAMES == 0) {
            if (windowSpeechFrames >= 6) {
                val observed = (windowSpeechSum / windowSpeechFrames).toFloat()
                val weight = if (learnedSpeechFrames < 150) 0.30f else 0.08f
                speechDb = (speechDb + weight * (observed - speechDb))
                    .coerceIn(MIN_SPEECH_DB, MAX_SPEECH_DB)
                learnedSpeechFrames += windowSpeechFrames
                windowSpeechFrames = 0
                windowSpeechSum = 0.0
            }
            recomputeTuning(forceLog = false)
        }
        return tuning
    }

    /** Must be called when the capture ends; stores only meaningful changes. */
    fun finish() {
        if (sessionSpeechFrames < 25 && abs(noiseDb - savedNoiseDb) < 1.5f) return
        if (abs(speechDb - savedSpeechDb) < 0.3f && abs(noiseDb - savedNoiseDb) < 0.8f) return
        prefs.edit()
            .putFloat("${storageKey}_speech", round1(speechDb))
            .putFloat("${storageKey}_noise", round1(noiseDb))
            .putInt("${storageKey}_frames", learnedSpeechFrames)
            .apply()
        Log.i(
            TAG,
            "Adaptive mic saved route=$routeLabel speechDb=${round1(speechDb)} " +
                "noiseDb=${round1(noiseDb)} frames=$learnedSpeechFrames " +
                "preGain=${tuning.preGainDb} presence=${tuning.presenceDb} gate=${tuning.noiseGateDb}",
        )
    }

    /**
     * Low-percentile floor estimate over ~2.5 s. This lets the noise gate and
     * presence boost follow a noisy room without treating every short pause as
     * silence or letting continuous loud speech collapse the gate.
     */
    private fun observeFloor(rawRmsDb: Float) {
        // Digital silence from a voice-gated HFP mic is the lowest floor sample,
        // not missing data — keeping it in the histogram keeps the gate at its
        // sensitive end instead of mistaking soft speech for room noise.
        val index = (((rawRmsDb + 96f) / 2f).toInt()).coerceIn(0, FLOOR_BIN_COUNT - 1)
        floorBins[index] += 1
        floorFrames += 1
        if (floorFrames < FLOOR_WINDOW_FRAMES) return
        val target = maxOf(1, floorFrames * 18 / 100)
        var accumulated = 0
        var chosen = -96f
        for (bin in floorBins.indices) {
            accumulated += floorBins[bin]
            if (accumulated >= target) {
                chosen = -96f + bin * 2f + 1f
                break
            }
        }
        floorBins.fill(0)
        floorFrames = 0
        if (chosen > -90f) {
            // A whole window of continuous speech must not become the noise floor.
            val candidate = minOf(chosen, speechDb - 6f)
            noiseDb = (noiseDb + 0.35f * (candidate - noiseDb))
                .coerceIn(MIN_NOISE_DB, MAX_NOISE_DB)
        }
    }

    private fun recomputeTuning(forceLog: Boolean) {
        val preGain = (-24f - speechDb).coerceIn(0f, 15f)
        val snr = (speechDb - noiseDb).coerceIn(0f, 30f)
        val clean = ((snr - 5f) / 20f).coerceIn(0f, 1f)
        // 2.4: slightly stronger 2.4 kHz presence for the narrowband glasses
        // mic (speech energy above 2 kHz is still much lower than 1 kHz).
        val presence = if (bluetooth) 3.0f + 1.5f * clean else 1.8f + 1.2f * clean
        val shelf = presence * 0.55f
        val gate = (noiseDb + 6f).coerceIn(-46f, -36f)
        val next = AdaptiveMicTuning(
            preGainDb = round1(preGain),
            presenceDb = round1(presence),
            shelfDb = round1(shelf),
            noiseGateDb = round1(gate),
        )
        tuning = next
        val previous = lastLoggedTuning
        val changed = previous == null ||
            abs(previous.preGainDb - next.preGainDb) >= 0.5f ||
            abs(previous.presenceDb - next.presenceDb) >= 0.3f ||
            abs(previous.noiseGateDb - next.noiseGateDb) >= 1f
        if (forceLog || changed) {
            lastLoggedTuning = next
            Log.i(
                TAG,
                "Adaptive mic tuning route=$routeLabel speechDb=${round1(speechDb)} " +
                    "noiseDb=${round1(noiseDb)} snrDb=${round1(snr)} " +
                    "preGain=${next.preGainDb} presence=${next.presenceDb} " +
                    "shelf=${next.shelfDb} gate=${next.noiseGateDb}",
            )
        }
    }
}