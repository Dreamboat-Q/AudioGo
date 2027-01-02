package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioGoLifecyclePolicyTest {
    @Test
    fun mediaSessionStopPausesOnlyOnScreenOnActivePlayback() {
        assertTrue(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(true, true, true))
        assertFalse(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(true, false, true))
        assertFalse(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(false, true, true))
        // Screen-off stop is overnight/system cleanup: keep streaming.
        assertFalse(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(true, true, false))
    }

    @Test
    fun dismissWithScreenOffIsIgnoredAsSystemCleanup() {
        assertTrue(AudioGoLifecyclePolicy.shouldIgnoreDismiss(false))
        assertFalse(AudioGoLifecyclePolicy.shouldIgnoreDismiss(true))
    }

    @Test
    fun tileBehindLaunchRequiresOverlayPermission() {
        assertTrue(AudioGoLifecyclePolicy.shouldSendTileBehindWithoutCollapsing(true))
        assertFalse(AudioGoLifecyclePolicy.shouldSendTileBehindWithoutCollapsing(false))
    }

    @Test
    fun tileOverlayGateStartsAtAndroid15Only() {
        assertFalse(AudioGoLifecyclePolicy.requiresOverlayForTileBehindLaunch(34))
        assertTrue(AudioGoLifecyclePolicy.requiresOverlayForTileBehindLaunch(35))
        assertTrue(AudioGoLifecyclePolicy.requiresOverlayForTileBehindLaunch(36))
    }

    @Test
    fun duplicateTaskDetectionKeepsCurrentTaskOnly() {
        assertTrue(AudioGoLifecyclePolicy.isDuplicateAudioGoTask(10, 9, true))
        assertFalse(AudioGoLifecyclePolicy.isDuplicateAudioGoTask(10, 10, true))
        assertFalse(AudioGoLifecyclePolicy.isDuplicateAudioGoTask(10, 9, false))
    }
}
