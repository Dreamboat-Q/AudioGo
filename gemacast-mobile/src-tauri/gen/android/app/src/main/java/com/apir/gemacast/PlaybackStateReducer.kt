package com.apir.gemacast

/**
 * Pure model for the service's authoritative playback state.
 *
 * USER actions are commands plus an immediate deterministic local state
 * transition (the WebView/Rust ack may never arrive after the Activity is
 * reclaimed in the background). SYNC actions are authoritative updates from
 * Rust when its WebView is alive and overwrite the optimistic state.
 */
enum class PlaybackState {
    STOPPED,
    PLAYING,
    PAUSED,
}

data class PlaybackTransition(
    val state: PlaybackState,
    val command: String? = null,
    val cleanup: Boolean = false,
)

object PlaybackStateReducer {
    fun reduce(state: PlaybackState, action: String?): PlaybackTransition = when (action) {
        "USER_PAUSE" -> PlaybackTransition(state, command = "STOP_STREAM")
        "USER_RESUME" -> PlaybackTransition(state, command = "RESUME")
        "USER_DISCONNECT" -> PlaybackTransition(state, command = "DISCONNECT")
        "USER_DISMISS" -> PlaybackTransition(PlaybackState.STOPPED, command = "DISCONNECT", cleanup = true)
        "SYNC_PLAYING" -> PlaybackTransition(PlaybackState.PLAYING)
        "SYNC_RECONNECTING" -> PlaybackTransition(PlaybackState.PLAYING)
        "SYNC_PAUSED" -> PlaybackTransition(PlaybackState.PAUSED)
        "SYNC_STOPPED" -> PlaybackTransition(PlaybackState.STOPPED, cleanup = true)
        else -> PlaybackTransition(PlaybackState.STOPPED, cleanup = true)
    }
}
