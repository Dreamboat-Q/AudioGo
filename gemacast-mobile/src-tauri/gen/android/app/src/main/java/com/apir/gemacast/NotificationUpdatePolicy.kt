package com.apir.gemacast

/**
 * Small decisions that control the media notification and media panel.
 *
 * Kept pure so JVM tests can lock in the two user-visible rules from 4.3:
 * 1. Updating an already-visible foreground notification must not call
 *    `startForeground()` again when the foreground types are unchanged.
 *    Re-calling `startForeground()` on every play/pause rebuilds the
 *    notification and makes HyperOS collapse the open notification shade.
 * 2. AudioGo only reclaims the system media panel while it is actually
 *    playing. Republishing a paused session moves it above a paused music
 *    app's session, stealing that app's player card.
 */
object NotificationUpdatePolicy {
    fun shouldCallStartForeground(
        foregroundShown: Boolean,
        activeTypes: Int,
        requestedTypes: Int,
    ): Boolean = !foregroundShown || activeTypes != requestedTypes

    fun shouldReclaimMediaPanel(
        isRunning: Boolean,
        isPlaying: Boolean,
        sourceIdle: Boolean,
    ): Boolean = isRunning && isPlaying && !sourceIdle

    /**
     * 4.4: while paused and another app is audibly playing, drop MediaStyle so
     * HyperOS keeps showing that app's player card instead of falling back to
     * AudioGo's paused card. Playing AudioGo always owns its (MediaStyle) card.
     */
    fun shouldAttachMediaStyle(
        isPlaying: Boolean,
        yieldedToOtherMedia: Boolean,
    ): Boolean = isPlaying || !yieldedToOtherMedia

    fun shouldYieldPausedCard(
        isPlaying: Boolean,
        alreadyYielded: Boolean,
        hasActiveMediaPlayback: Boolean,
    ): Boolean = !isPlaying && !alreadyYielded && hasActiveMediaPlayback

    /**
     * 4.9: once the other media app stops actively playing, the yield has to
     * end so the paused AudioGo card gets its MediaStyle back and its play
     * button can resume without opening the app. Rebuilding the notification
     * does not re-publish the paused MediaSession, so it does not bump AudioGo
     * above a paused music app in the system session stack.
     */
    fun shouldRestorePausedMediaStyle(
        isPlaying: Boolean,
        yieldedToOtherMedia: Boolean,
        otherMediaPlaying: Boolean,
    ): Boolean = !isPlaying && yieldedToOtherMedia && !otherMediaPlaying
}
