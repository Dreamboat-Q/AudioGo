package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioGoLifecyclePolicyTest {
    @Test
    fun mediaSessionStopOnlyPausesAnActivePlayingStream() {
        assertTrue(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(true, true))
        assertFalse(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(true, false))
        assertFalse(AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(false, true))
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
    fun duplicateTaskDetectionKeepsCurrentTaskOnly() {
        assertTrue(AudioGoLifecyclePolicy.isDuplicateAudioGoTask(10, 9, true))
        assertFalse(AudioGoLifecyclePolicy.isDuplicateAudioGoTask(10, 10, true))
        assertFalse(AudioGoLifecyclePolicy.isDuplicateAudioGoTask(10, 9, false))
    }
}
