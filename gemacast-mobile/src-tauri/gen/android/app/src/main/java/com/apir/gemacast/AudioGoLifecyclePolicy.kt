package com.apir.gemacast

/**
 * Pure decisions for the Android process/task lifecycle:
 * system-initiated events must never disconnect the stream or kill the process;
 * only an explicit in-app/tile control may end a session.
 */
object AudioGoLifecyclePolicy {
    /** MediaSession.onStop is system teardown; while playing it only pauses. */
    fun shouldPauseOnMediaSessionStop(isRunning: Boolean, isPlaying: Boolean): Boolean =
        isRunning && isPlaying

    /** A swipe/dismiss with the screen off is system notification cleanup, not the user. */
    fun shouldIgnoreDismiss(screenInteractive: Boolean): Boolean = !screenInteractive

    /** Android 14+ tile cold start can stay behind the shade only with overlay app-op. */
    fun shouldSendTileBehindWithoutCollapsing(overlayAllowed: Boolean): Boolean = overlayAllowed

    /** Keep exactly the task that owns the current MainActivity instance. */
    fun isDuplicateAudioGoTask(
        currentTaskId: Int,
        candidateTaskId: Int,
        candidateBelongsToAudioGo: Boolean,
    ): Boolean = candidateBelongsToAudioGo && candidateTaskId != currentTaskId
}
