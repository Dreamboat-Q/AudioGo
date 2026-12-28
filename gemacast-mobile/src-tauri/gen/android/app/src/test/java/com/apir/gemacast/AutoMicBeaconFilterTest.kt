package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMicBeaconFilterTest {
    @Test
    fun acceptsIncreasingSequenceWithinOneEpoch() {
        val filter = AutoMicBeaconFilter()

        assertTrue(filter.accept(1000L, 10L))
        assertTrue(filter.accept(1000L, 11L))
        assertTrue(filter.accept(1000L, 15L))
    }

    @Test
    fun dropsDuplicateCopiesOfSameBeacon() {
        val filter = AutoMicBeaconFilter()

        assertTrue(filter.accept(1000L, 10L))
        assertFalse(filter.accept(1000L, 10L))
    }

    @Test
    fun dropsStaleStopThenDelayedActiveFromOlderSequence() {
        val filter = AutoMicBeaconFilter()

        // 11, 12, 13 are the three stop beacons; a delayed broadcast of the
        // last active tick (10) must not restart capture during cleanup.
        assertTrue(filter.accept(1000L, 10L))
        assertTrue(filter.accept(1000L, 11L))
        assertTrue(filter.accept(1000L, 12L))
        assertTrue(filter.accept(1000L, 13L))
        assertFalse(filter.accept(1000L, 10L))
        assertFalse(filter.accept(1000L, 12L))
    }

    @Test
    fun acceptsNewPcEpochEvenWhenSequenceRestarts() {
        val filter = AutoMicBeaconFilter()

        assertTrue(filter.accept(1000L, 500L))
        assertTrue(filter.accept(2000L, 1L))
        assertTrue(filter.accept(2000L, 2L))
    }

    @Test
    fun acceptsLegacyBeaconWithoutSequence() {
        val filter = AutoMicBeaconFilter()

        assertTrue(filter.accept(0L, 0L))
        assertTrue(filter.accept(0L, 0L))
    }
}