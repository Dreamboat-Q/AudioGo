package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaVolumeRestorePolicyTest {
    @Test
    fun detectsHyperOsVoiceExitResetToThirtyWithinGrace() {
        assertTrue(
            MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                before = 30,
                original = 90,
                maxVolume = 150,
                elapsedSinceRestoreStartMs = 1_600L,
            )
        )
    }

    @Test
    fun detectsProportionalResetOnOtherVolumeScales() {
        assertTrue(
            MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                before = 20,
                original = 80,
                maxVolume = 100,
                elapsedSinceRestoreStartMs = 500L,
            )
        )
    }

    @Test
    fun respectsUserChangeToAnotherLevel() {
        assertFalse(
            MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                before = 60,
                original = 90,
                maxVolume = 150,
                elapsedSinceRestoreStartMs = 500L,
            )
        )
    }

    @Test
    fun respectsUserChangeAfterGraceWindow() {
        assertFalse(
            MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                before = 30,
                original = 90,
                maxVolume = 150,
                elapsedSinceRestoreStartMs = 4_500L,
            )
        )
    }

    @Test
    fun doesNotTreatRaiseOrSameLevelAsVoiceExitReset() {
        assertFalse(
            MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                before = 30,
                original = 30,
                maxVolume = 150,
                elapsedSinceRestoreStartMs = 500L,
            )
        )
        assertFalse(
            MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                before = 45,
                original = 30,
                maxVolume = 150,
                elapsedSinceRestoreStartMs = 500L,
            )
        )
    }
}