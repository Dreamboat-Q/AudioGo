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

    @Test
    fun mediaStyleIsDroppedOnlyWhenPausedAndYielded() {
        assertTrue(NotificationUpdatePolicy.shouldAttachMediaStyle(true, false))
        assertTrue(NotificationUpdatePolicy.shouldAttachMediaStyle(true, true))
        assertTrue(NotificationUpdatePolicy.shouldAttachMediaStyle(false, false))
        assertFalse(NotificationUpdatePolicy.shouldAttachMediaStyle(false, true))
    }

    @Test
    fun pausedCardYieldsOnlyOnceToRealOtherMediaPlayback() {
        assertTrue(NotificationUpdatePolicy.shouldYieldPausedCard(false, false, true))
        assertFalse(NotificationUpdatePolicy.shouldYieldPausedCard(false, true, true))
        assertFalse(NotificationUpdatePolicy.shouldYieldPausedCard(false, false, false))
        assertFalse(NotificationUpdatePolicy.shouldYieldPausedCard(true, false, true))
    }

    @Test
    fun pausedCardMediaStyleReturnsAfterOtherMediaStops() {
        assertTrue(NotificationUpdatePolicy.shouldRestorePausedMediaStyle(false, true, false))
        assertFalse(NotificationUpdatePolicy.shouldRestorePausedMediaStyle(false, true, true))
        assertFalse(NotificationUpdatePolicy.shouldRestorePausedMediaStyle(false, false, false))
        assertFalse(NotificationUpdatePolicy.shouldRestorePausedMediaStyle(true, true, false))
    }
}
