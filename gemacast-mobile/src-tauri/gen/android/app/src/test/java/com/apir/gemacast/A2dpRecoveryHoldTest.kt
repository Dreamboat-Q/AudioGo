package com.apir.gemacast

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class A2dpRecoveryHoldTest {
    @After
    fun tearDown() {
        A2dpRecoveryHold.release("test cleanup")
    }

    @Test
    fun holdIsScopedToItsCaptureGeneration() {
        A2dpRecoveryHold.hold(7L, "cleanup")

        assertTrue(A2dpRecoveryHold.isHeld(7L))
        assertFalse(A2dpRecoveryHold.isHeld(8L))
    }

    @Test
    fun staleGenerationCannotReleaseNewerRecovery() {
        A2dpRecoveryHold.hold(8L, "new cleanup")
        A2dpRecoveryHold.release("old cleanup finished", generation = 7L)

        assertTrue(A2dpRecoveryHold.isHeld(8L))
    }

    @Test
    fun matchingOrUnconditionalReleaseClearsHold() {
        A2dpRecoveryHold.hold(8L, "cleanup")
        A2dpRecoveryHold.release("verify ok", generation = 8L)
        assertFalse(A2dpRecoveryHold.isHeld(8L))

        A2dpRecoveryHold.hold(9L, "cleanup")
        A2dpRecoveryHold.release("newer capture started")
        assertFalse(A2dpRecoveryHold.isHeld(9L))
    }
}
