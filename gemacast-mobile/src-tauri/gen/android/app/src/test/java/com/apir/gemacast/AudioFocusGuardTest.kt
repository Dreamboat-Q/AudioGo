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
        assertFalse(guard.pausedForFocusLoss)

        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        assertTrue(guard.pausedForTransientLoss)
        assertTrue(guard.pausedForFocusLoss)
        assertFalse(guard.recoveringFromPermanentLoss)
    }

    @Test
    fun matchingGainResumesOnceThenIgnoresStrayGain() {
        val guard = AudioFocusGuard()
        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))

        assertTrue(guard.onGain(isRunning = true, isPlaying = false))
        assertFalse(guard.pausedForFocusLoss)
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
        guard.onStopped()
        assertFalse(guard.onPermanentLoss(isRunning = true, isPlaying = false))
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))

        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = false))
        assertTrue(guard.recoveringFromPermanentLoss)
        // Upgraded transient -> permanent pause still auto-resumes on GAIN.
        assertTrue(guard.onGain(isRunning = true, isPlaying = false))
        assertFalse(guard.pausedForFocusLoss)

        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = true))
        guard.onManualPause()
        assertFalse(guard.pausedForFocusLoss)
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))
    }

    @Test
    fun permanentLossPausesOnlyWhenRunningAndPlayingOrAlreadyTransient() {
        val guard = AudioFocusGuard()
        assertFalse(guard.onPermanentLoss(isRunning = false, isPlaying = true))
        assertFalse(guard.onPermanentLoss(isRunning = true, isPlaying = false))
        assertFalse(guard.pausedForFocusLoss)

        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = true))
        assertTrue(guard.recoveringFromPermanentLoss)
        // A second LOSS while already paused must not restart recovery.
        assertFalse(guard.onPermanentLoss(isRunning = true, isPlaying = false))
    }

    @Test
    fun permanentLossWhileTransientlyPausedUpgradesToRecovery() {
        val guard = AudioFocusGuard()
        assertTrue(guard.onTransientLoss(isRunning = true, isPlaying = true))
        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = false))
        assertTrue(guard.recoveringFromPermanentLoss)
        assertFalse(guard.pausedForTransientLoss)
    }

    @Test
    fun recoveryTimeoutAndManualPauseStopWaiting() {
        val guard = AudioFocusGuard()
        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = true))
        guard.onPermanentRecoveryTimeout()
        assertFalse(guard.pausedForFocusLoss)
        assertFalse(guard.recoveringFromPermanentLoss)
        // A stray delayed GAIN after giving up must not wake the stream.
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))

        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = true))
        guard.onManualPause()
        assertFalse(guard.recoveringFromPermanentLoss)
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))
    }

    @Test
    fun focusedRecoveryCanResumeOnGainAndClearsState() {
        val guard = AudioFocusGuard()
        assertTrue(guard.onPermanentLoss(isRunning = true, isPlaying = true))
        assertTrue(guard.onGain(isRunning = true, isPlaying = false))
        assertFalse(guard.pausedForFocusLoss)
        assertFalse(guard.recoveringFromPermanentLoss)
        assertFalse(guard.onGain(isRunning = true, isPlaying = false))
    }
}