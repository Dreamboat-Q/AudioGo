package com.apir.gemacast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class A2dpRoutePolicyTest {
    @Test
    fun rebuildRequiresA2dpPresentAfterAbsenceAndNoSco() {
        assertTrue(A2dpRoutePolicy.shouldRebuild(true, true, true, false, false))
        assertFalse("old A2DP listing before disconnect must not trigger rebuild", A2dpRoutePolicy.shouldRebuild(true, false, true, false, false))
        assertFalse("stale SCO route must block rebuild", A2dpRoutePolicy.shouldRebuild(true, true, true, true, false))
        assertFalse("newer mic capture must block rebuild", A2dpRoutePolicy.shouldRebuild(true, true, true, false, true))
        assertFalse(A2dpRoutePolicy.shouldRebuild(true, true, false, false, false))
    }

    @Test
    fun earlyGateNeverOpensOnScoOrBusyMic() {
        assertTrue(A2dpRoutePolicy.shouldOpenGate(true, true, true, false, false))
        assertFalse(A2dpRoutePolicy.shouldOpenGate(true, true, true, true, false))
        assertFalse(A2dpRoutePolicy.shouldOpenGate(true, true, true, false, true))
        assertFalse(A2dpRoutePolicy.shouldOpenGate(false, true, true, false, false))
        assertFalse(A2dpRoutePolicy.shouldOpenGate(true, false, true, false, false))
        assertFalse(A2dpRoutePolicy.shouldOpenGate(true, true, false, false, false))
    }

    @Test
    fun profileAndLegacyVerifyRejectStaleSco() {
        assertTrue(A2dpRoutePolicy.verifyOk(true, true, true, false))
        assertFalse(A2dpRoutePolicy.verifyOk(true, true, true, true))
        assertFalse(A2dpRoutePolicy.verifyOk(true, true, false, false))
        assertFalse(A2dpRoutePolicy.verifyOk(false, true, true, false))

        assertTrue(A2dpRoutePolicy.legacyVerifyOk(true, true, false))
        assertFalse(A2dpRoutePolicy.legacyVerifyOk(true, true, true))
        assertFalse(A2dpRoutePolicy.legacyVerifyOk(true, false, false))
    }

    @Test
    fun staleScoIsOnlyClearedWhenNormalModeAndMicIdle() {
        assertTrue(A2dpRoutePolicy.isStaleSco(true, true, false))
        assertFalse(A2dpRoutePolicy.isStaleSco(true, true, true))
        assertFalse(A2dpRoutePolicy.isStaleSco(false, true, false))
        assertFalse(A2dpRoutePolicy.isStaleSco(true, false, false))
    }

    @Test
    fun playbackRebuildBlockedWhileScoActiveEvenIfA2dpListed() {
        assertTrue(A2dpRoutePolicy.canRebuildPlayback(true, true, false))
        assertFalse(A2dpRoutePolicy.canRebuildPlayback(true, true, true))
        assertFalse(A2dpRoutePolicy.canRebuildPlayback(true, false, false))
        assertFalse(A2dpRoutePolicy.canRebuildPlayback(false, true, false))
    }
}
