package com.apir.gemacast

import android.util.Log

/**
 * Tracks the single Bluetooth A2DP recovery transaction that may follow a
 * Bluetooth microphone capture.
 *
 * The hold is scoped to one microphone-capture generation: callers always pass
 * the generation they belong to, so a late callback from an older capture can
 * never release a newer recovery (or keep a newer capture's playback gated).
 * It only coordinates the post-mic A2DP reconnect/output rebuild; it does not
 * touch system STREAM_MUSIC anymore — AudioGo's own output is gated in Rust.
 */
internal object A2dpRecoveryHold {
    private const val TAG = "GemaCastMic"

    private val lock = Any()

    @Volatile
    private var held = false

    @Volatile
    private var heldGeneration = -1L

    fun hold(generation: Long, reason: String) {
        synchronized(lock) {
            if (held && heldGeneration == generation) return
            held = true
            heldGeneration = generation
            Log.i(TAG, "A2DP recovery hold acquired (generation=$generation): $reason")
        }
    }

    /**
     * Release the hold. When [generation] is non-null only that capture
     * generation's hold is cleared; null releases whatever is held (used for
     * explicit teardown paths such as a newer capture or service destroy).
     */
    fun release(reason: String, generation: Long? = null) {
        synchronized(lock) {
            if (!held) return
            if (generation != null && heldGeneration != generation) return
            val was = heldGeneration
            held = false
            heldGeneration = -1L
            Log.i(TAG, "A2DP recovery hold released (generation=$was): $reason")
        }
    }

    fun isHeld(generation: Long): Boolean {
        synchronized(lock) {
            return held && heldGeneration == generation
        }
    }
}
