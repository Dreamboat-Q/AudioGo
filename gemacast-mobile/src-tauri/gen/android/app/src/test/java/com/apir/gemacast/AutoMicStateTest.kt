package com.apir.gemacast

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoMicStateTest {
    @Test
    fun armOnlyArmsWhenEnabledAndEligible() {
        val initial = AutoMicState()
        assertEquals(
            AutoMicState(enabled = false),
            AutoMicTransitions.arm(initial, enabled = false, canArm = false),
        )
        assertEquals(
            AutoMicState(enabled = true, armed = true),
            AutoMicTransitions.arm(initial, enabled = true, canArm = true),
        )
    }

    @Test
    fun demandStartAndEndKeepFlagsConsistent() {
        val armed = AutoMicState(enabled = true, armed = true)
        val demanded = AutoMicTransitions.onDemand(armed, inUse = true)
        assertEquals(true, demanded.pcDemand)

        val started = AutoMicTransitions.started(demanded, started = true)
        assertEquals(true, started.autoStarted)

        val ended = AutoMicTransitions.onDemand(started, inUse = false)
        assertEquals(false, ended.pcDemand)
        assertEquals(false, ended.autoStarted)
        assertEquals(false, ended.suppressed)
        assertEquals(true, ended.armed)
    }

    @Test
    fun manualStopDuringDemandSuppressesRepeatedBeaconUntilDemandEnds() {
        val active = AutoMicState(enabled = true, armed = true, pcDemand = true, autoStarted = true)
        val stopped = AutoMicTransitions.manualStop(active)
        assertEquals(false, stopped.autoStarted)
        assertEquals(true, stopped.suppressed)
        assertEquals(true, stopped.pcDemand)

        val released = AutoMicTransitions.onDemand(stopped, inUse = false)
        assertEquals(true, released.armed)
        assertEquals(false, released.suppressed)
    }

    @Test
    fun disarmClearsAllTransientFlags() {
        val active = AutoMicState(true, true, true, true, true)
        assertEquals(AutoMicState(), AutoMicTransitions.disarm(active))
    }

    @Test
    fun freshArmDropsStaleSuppressionButKeepsItDuringActiveDemand() {
        val staleSuppressed = AutoMicState(enabled = true, armed = false, pcDemand = false, suppressed = true)
        assertEquals(
            AutoMicState(enabled = true, armed = true, suppressed = false),
            AutoMicTransitions.arm(staleSuppressed, enabled = true, canArm = true),
        )

        val activeSuppressed = AutoMicState(enabled = true, armed = true, pcDemand = true, suppressed = true)
        val rearmed = AutoMicTransitions.arm(activeSuppressed, enabled = true, canArm = true)
        assertEquals(true, rearmed.armed)
        assertEquals(true, rearmed.pcDemand)
        assertEquals(true, rearmed.suppressed)
    }

    @Test
    fun serviceArmResetsTransientStateFromPreviousServiceInstance() {
        val old = AutoMicState(enabled = true, armed = false, pcDemand = false, suppressed = true)
        assertEquals(
            AutoMicState(enabled = true, armed = true),
            AutoMicTransitions.armFromService(old),
        )
    }

    @Test
    fun streamingStopAndShutdownKeepExpectedArmedState() {
        val active = AutoMicState(enabled = true, armed = true, pcDemand = true, autoStarted = true)
        val stopped = AutoMicTransitions.streamingStopped(active)
        assertEquals(false, stopped.autoStarted)
        assertEquals(true, stopped.suppressed)
        assertEquals(true, stopped.armed)

        val destroyed = AutoMicTransitions.shutdown(stopped)
        assertEquals(false, destroyed.armed)
        assertEquals(false, destroyed.pcDemand)
        assertEquals(false, destroyed.autoStarted)
    }
}