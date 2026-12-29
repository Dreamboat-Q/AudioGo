package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationUpdatePolicyTest {
    @Test
    fun firstForegroundStartUsesStartForeground() {
        assertTrue(NotificationUpdatePolicy.shouldCallStartForeground(false, 0, 2))
    }

    @Test
    fun sameForegroundTypesUpdateWithNotifyInsteadOfStartForeground() {
        assertFalse(NotificationUpdatePolicy.shouldCallStartForeground(true, 2, 2))
        assertFalse(NotificationUpdatePolicy.shouldCallStartForeground(true, 2 or 128, 2 or 128))
    }

    @Test
    fun addingMicrophoneTypeStillUsesStartForeground() {
        assertTrue(NotificationUpdatePolicy.shouldCallStartForeground(true, 2, 2 or 128))
    }

    @Test
    fun pausedOrDormantOrIdleNeverReclaimsMediaPanel() {
        assertFalse(NotificationUpdatePolicy.shouldReclaimMediaPanel(false, false, false))
        assertFalse(NotificationUpdatePolicy.shouldReclaimMediaPanel(true, false, false))
        assertFalse(NotificationUpdatePolicy.shouldReclaimMediaPanel(true, true, true))
        assertFalse(NotificationUpdatePolicy.shouldReclaimMediaPanel(false, true, false))
    }

    @Test
    fun activelyPlayingStreamMayReclaimMediaPanel() {
        assertTrue(NotificationUpdatePolicy.shouldReclaimMediaPanel(true, true, false))
    }
}
