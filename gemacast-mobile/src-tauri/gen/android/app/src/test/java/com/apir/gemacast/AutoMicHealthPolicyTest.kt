package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMicHealthPolicyTest {
    @Test
    fun restartsOnlyWhenArmedStreamingAndNoBeaconForFifteenSeconds() {
        val now = 100_000L
        assertTrue(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = now,
                lastAcceptedBeaconAtMs = now - 15_000L,
                lastRestartAtMs = 0L,
                armed = true,
                streamingActive = true,
            ),
        )
        assertFalse(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = now,
                lastAcceptedBeaconAtMs = now - 14_999L,
                lastRestartAtMs = 0L,
                armed = true,
                streamingActive = true,
            ),
        )
    }

    @Test
    fun doesNotRestartWhenDisarmedOrNotStreaming() {
        val now = 100_000L
        assertFalse(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = now,
                lastAcceptedBeaconAtMs = now - 60_000L,
                lastRestartAtMs = 0L,
                armed = false,
                streamingActive = true,
            ),
        )
        assertFalse(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = now,
                lastAcceptedBeaconAtMs = now - 60_000L,
                lastRestartAtMs = 0L,
                armed = true,
                streamingActive = false,
            ),
        )
    }

    @Test
    fun rateLimitsRepeatedRestarts() {
        val now = 200_000L
        assertFalse(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = now,
                lastAcceptedBeaconAtMs = now - 40_000L,
                lastRestartAtMs = now - 10_000L,
                armed = true,
                streamingActive = true,
            ),
        )
        assertTrue(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = now,
                lastAcceptedBeaconAtMs = now - 40_000L,
                lastRestartAtMs = now - 15_000L,
                armed = true,
                streamingActive = true,
            ),
        )
    }

    @Test
    fun unknownBeaconTimestampDoesNotRestartImmediately() {
        assertFalse(
            AutoMicHealthPolicy.shouldRestartListener(
                nowMs = 100_000L,
                lastAcceptedBeaconAtMs = 0L,
                lastRestartAtMs = 0L,
                armed = true,
                streamingActive = true,
            ),
        )
    }
}
