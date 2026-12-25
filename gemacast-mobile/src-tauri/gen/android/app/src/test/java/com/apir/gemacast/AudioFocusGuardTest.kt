package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFocusGuardTest {
    @Test
    fun transientLossPausesOnlyWhilePlaying() {
        val guard = AudioFocusGuard()
        assertFalse(guard.onTransientLoss(isRunning = false, isPlaying = true))
        assertFalse(guard.onTransientLoss(isRunning = true, isPlaying = false))
        assertFalse(guard.pausedForTransientLoss)

        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        assertTrue(guard.pausedForTransientLoss)
    }

    @Test
    fun matchingGainResumesOnceThenIgnoresStrayGain() {
        val guard = AudioFocusGuard()
        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))

        assertTrue(guard.onGain(isRunning = true, isPlaying = false))
        assertFalse(guard.pausedForTransientLoss)
        // A second GAIN must not issue another RESUME.
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))
    }

    @Test
    fun manualPauseNeverResumesOnStrayFocusGain() {
        val guard = AudioFocusGuard()
        // Even if an earlier transient callback armed the guard, a manual pause
        // clears it, so the following GAIN is ignored.
        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        guard.onManualPause()
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))
    }

    @Test
    fun stopAndPermanentLossClearPendingResume() {
        val guard = AudioFocusGuard()
        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        guard.onPermanentLoss()
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))

        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        guard.onStopped()
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))
    }
}