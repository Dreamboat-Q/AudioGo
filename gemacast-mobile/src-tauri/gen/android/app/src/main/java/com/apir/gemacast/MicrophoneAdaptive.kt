package com.apir.gemacast

import android.util.Log

internal data class MicrophoneTuning(
    val presenceDb: Float,
    val shelfDb: Float,
)

/**
 * Fixed recognition-oriented tone profile per input route.
 *
 * The temporary 2.x design remembered a slow speech level and combined an
 * adaptive pre-gain with a fast software AGC. Because the two loops moved at
 * different speeds, quiet passages pushed pre-gain up to +12 dB and the first
 * loud syllables were then over-driven into the limiter. Speech recognizers
 * dislike that far more than a modest fixed EQ. Level control now lives in
 * [MicrophoneDsp] as one per-utterance slow leveler with a safe -3 dBFS ceiling.
 */
internal class AdaptiveMicSession(
    bluetooth: Boolean,
    private val routeLabel: String,
) {
    companion object {
        private const val TAG = "GemaCastMic"
    }

    val tuning: MicrophoneTuning = if (bluetooth) {
        MicrophoneTuning(presenceDb = 3.5f, shelfDb = 2.0f)
    } else {
        MicrophoneTuning(presenceDb = 2.5f, shelfDb = 1.4f)
    }

    init {
        Log.i(
            TAG,
            "Mic tuning route=$routeLabel presence=${tuning.presenceDb} shelf=${tuning.shelfDb} " +
                "leveler=single target=${MicrophoneDsp.TARGET_SPEECH_DB}dBFS " +
                "gate=${MicrophoneDsp.SPEECH_GATE_DB}dBFS maxBoost=${MicrophoneDsp.MAX_LEVEL_GAIN_DB}dB",
        )
    }

    /** Kept for the capture loop's existing call site; tuning is fixed per route. */
    fun observe(@Suppress("UNUSED_PARAMETER") rawRmsDb: Float): MicrophoneTuning = tuning

    fun finish() = Unit
}