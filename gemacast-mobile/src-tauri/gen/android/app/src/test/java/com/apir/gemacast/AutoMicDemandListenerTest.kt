package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMicDemandListenerTest {
    @Test
    fun pairedTargetRejectsOtherOrMissingDeviceIds() {
        val target = AutoMicDemandTarget(pcId = "pc-123")
        assertTrue(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "pc-123", 1, 1), target))
        assertFalse(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "pc-999", 1, 1), target))
        assertFalse(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "", 1, 1), target))
    }

    @Test
    fun unpairedTargetAcceptsAnyBeacon() {
        val target = AutoMicDemandTarget(pcId = "")
        assertTrue(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "", 1, 1), target))
        assertTrue(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(false, "any", 2, 9), target))
    }
}