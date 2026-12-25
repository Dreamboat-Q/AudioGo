package com.apir.gemacast

/**
 * Tracks whether the current pause was caused by an audio-focus interruption.
 *
 * - A transient loss (call, navigation prompt) keeps our AudioFocusRequest and
 *   waits for the matching GAIN callback.
 * - A "permanent" LOSS can be delivered for a short system sound too: MIUI's
 *   theme/ringtone preview asks for AUDIOFOCUS_GAIN, so Android sends us LOSS.
 *   That must not disconnect the stream; the service pauses, re-acquires focus
 *   once the other sound ends, and resumes only if WE paused for focus loss.
 *
 * A manual pause, a stop, or a confirmed playing state must always clear this
 * state so a stray GAIN/timeout can never wake a user-paused session.
 */
class AudioFocusGuard {
    private enum class PauseKind { NONE, TRANSIENT, PERMANENT }

    private var pauseKind: PauseKind = PauseKind.NONE

    val pausedForTransientLoss: Boolean
        get() = pauseKind == PauseKind.TRANSIENT

    /** True while a focus-loss pause is still eligible for automatic resume. */
    val pausedForFocusLoss: Boolean
        get() = pauseKind != PauseKind.NONE

    /** True only while recovering from an AUDIOFOCUS_LOSS pause. */
    val recoveringFromPermanentLoss: Boolean
        get() = pauseKind == PauseKind.PERMANENT

    /** Returns true when the service should pause locally for transient loss. */
    fun onTransientLoss(isRunning: Boolean, isPlaying: Boolean): Boolean {
        if (!isRunning || !isPlaying) return false
        pauseKind = PauseKind.TRANSIENT
        return true
    }

    /**
     * Returns true when the service should pause and schedule focus recovery.
     * A permanent loss that arrives while already transiently paused upgrades
     * the pause so recovery still runs after the interrupting app lets go.
     */
    fun onPermanentLoss(isRunning: Boolean, isPlaying: Boolean): Boolean {
        if (!isRunning) return false
        if (!isPlaying && pauseKind != PauseKind.TRANSIENT) return false
        pauseKind = PauseKind.PERMANENT
        return true
    }

    /** Returns true only when a focused pause should resume the stream. */
    fun onGain(isRunning: Boolean, isPlaying: Boolean): Boolean {
        val shouldResume = pauseKind != PauseKind.NONE && isRunning && !isPlaying
        pauseKind = PauseKind.NONE
        return shouldResume
    }

    /** Recovery window elapsed without focus returning; stop waiting. */
    fun onPermanentRecoveryTimeout() {
        if (pauseKind == PauseKind.PERMANENT) pauseKind = PauseKind.NONE
    }

    fun onManualPause() {
        pauseKind = PauseKind.NONE
    }

    fun onPlayingConfirmed() {
        pauseKind = PauseKind.NONE
    }

    fun onStopped() {
        pauseKind = PauseKind.NONE
    }
}