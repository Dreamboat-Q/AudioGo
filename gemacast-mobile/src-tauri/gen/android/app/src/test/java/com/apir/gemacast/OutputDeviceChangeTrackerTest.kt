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
}
