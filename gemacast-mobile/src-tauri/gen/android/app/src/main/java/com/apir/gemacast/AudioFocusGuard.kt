package com.apir.gemacast

/**
 * Tracks whether the current pause was caused by AUDIOFOCUS_LOSS_TRANSIENT.
 *
 * Only a pause caused by transient loss may be auto-resumed when focus comes
 * back. A manual pause must stay paused even if Android delivers a GAIN
 * callback later (for example when another app's short interruption ends).
 */
class AudioFocusGuard {
    var pausedForTransientLoss: Boolean = false
        private set

    /** Returns true when the service should pause locally for transient loss. */
    fun onTransientLoss(isRunning: Boolean, isPlaying: Boolean): Boolean {
        if (!isRunning || !isPlaying) return false
        pausedForTransientLoss = true
        return true
    }

    /** Permanent loss ends any pending transient-loss expectation. */
    fun onPermanentLoss() {
        pausedForTransientLoss = false
    }

    /** Returns true only when a focused pause should resume the stream. */
    fun onGain(isRunning: Boolean, isPlaying: Boolean): Boolean {
        val shouldResume = pausedForTransientLoss && isRunning && !isPlaying
        pausedForTransientLoss = false
        return shouldResume
    }

    fun onManualPause() {
        pausedForTransientLoss = false
    }

    fun onPlayingConfirmed() {
        pausedForTransientLoss = false
    }

    fun onStopped() {
        pausedForTransientLoss = false
    }
}