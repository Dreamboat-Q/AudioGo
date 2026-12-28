package com.apir.gemacast

/**
 * Distinguishes Android's post-voice volume reset from the user pressing a
 * volume key while the post-capture restore watcher is still running.
 *
 * HyperOS emits `Voice activity change (inactive) causes setting volume to
 * idx:30 stream:STREAM_MUSIC` after a Bluetooth SCO/communication cue ends.
 * That packet can land after AudioGo has already restored the user's volume,
 * and the old watcher misread the drop to 30 as a user change and stopped.
 */
internal object MediaVolumeRestorePolicy {
    const val VOICE_EXIT_DEFAULT_INDEX = 30
    const val VOICE_EXIT_RESET_GRACE_MS = 4_000L

    fun looksLikeVoiceExitReset(
        before: Int,
        original: Int,
        maxVolume: Int,
        elapsedSinceRestoreStartMs: Long,
    ): Boolean {
        if (elapsedSinceRestoreStartMs !in 0..VOICE_EXIT_RESET_GRACE_MS) return false
        if (before <= 0 || before >= original) return false
        val proportional = if (maxVolume > 0) maxVolume / 5 else 0
        return before == VOICE_EXIT_DEFAULT_INDEX ||
            (proportional > 0 && before == proportional)
    }
}