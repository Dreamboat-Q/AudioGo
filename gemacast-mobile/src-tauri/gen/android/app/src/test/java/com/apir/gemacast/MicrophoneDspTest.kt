package com.apir.gemacast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MicrophoneDspTest {
    @Test
    fun appliesPositiveInputGain() {
        val frame = ShortArray(960) { 4_000 }
        MicrophoneDsp.processFrame(frame, 6f, false, 1.0)
        assertTrue(frame.all { it.toInt() in 7_900..8_100 })
    }

    @Test
    fun limiterBoundsPositiveAndNegativePeaks() {
        val frame = ShortArray(960) { index -> if (index % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        MicrophoneDsp.processFrame(frame, 12f, true, 1.0)
        val peak = frame.maxOf { abs(it.toInt()) }
        assertTrue("peak=$peak", peak <= (0.98 * 32768.0).toInt() + 1)
    }

    @Test
    fun limiterReleaseIsSmoothedAcrossFrames() {
        val quietFrame = ShortArray(960) { 1_000 }
        val nextGain = MicrophoneDsp.processFrame(quietFrame, 0f, true, 0.5)
        assertEquals(0.58, nextGain, 0.000001)
    }

    @Test
    fun gainIsClampedToSupportedRange() {
        val frame = ShortArray(960) { 1_000 }
        MicrophoneDsp.processFrame(frame, 30f, false, 1.0)
        assertTrue(frame.all { it.toInt() in 3_900..4_100 })
    }
}
