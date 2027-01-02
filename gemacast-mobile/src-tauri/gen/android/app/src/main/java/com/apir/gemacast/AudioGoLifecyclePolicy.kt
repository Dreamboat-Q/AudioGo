package com.apir.gemacast

/**
 * Pure decisions for the Android process/task lifecycle:
 * system-initiated events must never disconnect the stream or kill the process;
 * only an explicit in-app/tile control may end a session.
 */
object AudioGoLifecyclePolicy {
    /**
     * MediaSession.onStop is a system stop request, not necessarily a user
     * action. While the screen is off it is indistinguishable from overnight
     * notification/audio cleanup, so keep playing instead of turning an old
     * "exit app" bug into "silently paused overnight". An explicit screen-on
     * stop still pauses the stream (never disconnects/exits).
     */
    fun shouldPauseOnMediaSessionStop(
        isRunning: Boolean,
        isPlaying: Boolean,
        screenInteractive: Boolean,
    ): Boolean = isRunning && isPlaying && screenInteractive

    /** A swipe/dismiss with the screen off is system notification cleanup, not the user. */
    fun shouldIgnoreDismiss(screenInteractive: Boolean): Boolean = !screenInteractive

    /**
     * Android 15 (API 35) started blocking tile-triggered background activity
     * starts without the overlay app-op. Android 14 accepts the creator-side
     * PendingIntent opt-in, so do not require overlay there.
     */
    fun requiresOverlayForTileBehindLaunch(sdkInt: Int): Boolean = sdkInt >= 35

    /** Android 14+ tile cold start uses the behind launch unless overlay is missing on 15+. */
    fun shouldSendTileBehindWithoutCollapsing(overlayAllowed: Boolean): Boolean = overlayAllowed

    /** Keep exactly the task that owns the current MainActivity instance. */
    fun isDuplicateAudioGoTask(
        currentTaskId: Int,
        candidateTaskId: Int,
        candidateBelongsToAudioGo: Boolean,
    ): Boolean = candidateBelongsToAudioGo && candidateTaskId != currentTaskId
}
