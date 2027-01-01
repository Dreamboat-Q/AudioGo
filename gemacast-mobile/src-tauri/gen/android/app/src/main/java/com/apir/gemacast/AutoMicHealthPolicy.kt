package com.apir.gemacast

/**
 * Pure timing policy for the auto-microphone UDP listener health check.
 *
 * The PC sends an idle `in_use=false` beacon every 5 s while it is running, so
 * an armed listener that is receiving nothing for 15 s while AudioGo is
 * actively playing from the PC is stuck (stale socket / blocked receive loop).
 * Re-binding the UDP socket recovers it without waiting for the app to be
 * force-stopped or the phone to be rebooted.
 */
internal object AutoMicHealthPolicy {
    const val HEALTH_CHECK_INTERVAL_MS = 5_000L
    const val BEACON_STALE_MS = 15_000L

    fun shouldRestartListener(
        nowMs: Long,
        lastAcceptedBeaconAtMs: Long,
        lastRestartAtMs: Long,
        armed: Boolean,
        streamingActive: Boolean,
    ): Boolean {
        if (!armed || !streamingActive) return false
        if (lastAcceptedBeaconAtMs <= 0L) return false
        if (nowMs - lastAcceptedBeaconAtMs < BEACON_STALE_MS) return false
        return lastRestartAtMs <= 0L || nowMs - lastRestartAtMs >= BEACON_STALE_MS
    }
}
