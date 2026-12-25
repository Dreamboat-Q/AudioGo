package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputDeviceChangeTrackerTest {
    @Test
    fun initialSnapshotIsNotReportedAsAChange() {
        val tracker = OutputDeviceChangeTracker()

        assertFalse(tracker.update(listOf(OutputDeviceDescriptor(1, 2, "speaker"))))
        assertFalse(tracker.update(listOf(OutputDeviceDescriptor(1, 2, "speaker"))))
    }

    @Test
    fun deviceOrderingDoesNotTriggerAChange() {
        val tracker = OutputDeviceChangeTracker()
        val speaker = OutputDeviceDescriptor(1, 2, "speaker")
        val bluetooth = OutputDeviceDescriptor(3, 8, "bt")

        tracker.update(listOf(speaker, bluetooth))

        assertFalse(tracker.update(listOf(bluetooth, speaker)))
    }

    @Test
    fun addedOrRemovedOutputDeviceTriggersAChange() {
        val tracker = OutputDeviceChangeTracker()
        val speaker = OutputDeviceDescriptor(1, 2, "speaker")
        val bluetooth = OutputDeviceDescriptor(3, 8, "bt")

        tracker.update(listOf(speaker))

        assertTrue(tracker.update(listOf(speaker, bluetooth)))
        assertTrue(tracker.update(listOf(speaker)))
    }

    @Test
    fun changedDeviceIdentityTriggersAChange() {
        val tracker = OutputDeviceChangeTracker()

        tracker.update(listOf(OutputDeviceDescriptor(3, 8, "old-address")))

        assertTrue(tracker.update(listOf(OutputDeviceDescriptor(3, 8, "new-address"))))
    }

    @Test
    fun flappingScoSinkIsIgnoredWhileA2dpStaysActive() {
        val tracker = OutputDeviceChangeTracker()
        val speaker = OutputDeviceDescriptor(1, 2, "speaker")
        val a2dp = OutputDeviceDescriptor(3, 8, "glasses")
        val sco = OutputDeviceDescriptor(4, 7, "glasses-sco")

        fun snapshot(devices: List<OutputDeviceDescriptor>) = filterTrackedOutputDevices(
            devices,
            modeNormal = true,
            hasA2dp = devices.any { isA2dpOutputType(it.type) },
        )

        tracker.update(snapshot(listOf(speaker, a2dp)))

        // HFP profile comes and goes; the media route (A2DP) never changed.
        assertFalse(tracker.update(snapshot(listOf(speaker, a2dp, sco))))
        assertFalse(tracker.update(snapshot(listOf(speaker, a2dp))))
        assertFalse(tracker.update(snapshot(listOf(speaker, a2dp, sco))))
    }

    @Test
    fun a2dpRemovalStillTriggersAChangeWhenScoAppears() {
        val tracker = OutputDeviceChangeTracker()
        val speaker = OutputDeviceDescriptor(1, 2, "speaker")
        val a2dp = OutputDeviceDescriptor(3, 8, "glasses")
        val sco = OutputDeviceDescriptor(4, 7, "glasses-sco")

        fun snapshot(devices: List<OutputDeviceDescriptor>) = filterTrackedOutputDevices(
            devices,
            modeNormal = true,
            hasA2dp = devices.any { isA2dpOutputType(it.type) },
        )

        tracker.update(snapshot(listOf(speaker, a2dp)))

        assertTrue(tracker.update(snapshot(listOf(speaker, sco))))
        // In a call (non-normal mode) SCO is a real media route and must still be tracked.
        val callTracker = OutputDeviceChangeTracker()
        callTracker.update(
            filterTrackedOutputDevices(
                listOf(speaker, a2dp, sco),
                modeNormal = false,
                hasA2dp = true,
            )
        )
        assertTrue(
            callTracker.update(
                filterTrackedOutputDevices(
                    listOf(speaker, a2dp),
                    modeNormal = false,
                    hasA2dp = true,
                )
            )
        )
    }
}
