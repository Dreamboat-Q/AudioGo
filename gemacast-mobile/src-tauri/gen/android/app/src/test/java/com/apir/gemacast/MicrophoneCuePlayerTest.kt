package com.apir.gemacast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MicrophoneCuePlayerTest {
    @Test
    fun builtInReadyAndStopCuesKeepExpectedLengthAndPeak() {
        val ready = MicrophoneCuePlayer.buildPcm(start = true)
        val stop = MicrophoneCuePlayer.buildPcm(start = false)

        assertEquals(330 * 48, ready.size)
        assertEquals(170 * 48, stop.size)
        // Normalized to the documented start/stop master levels.
        assertTrue(abs(ready.maxOf { abs(it.toInt()) } - 0.0255 * 32767.0) <= 2.0)
        assertTrue(abs(stop.maxOf { abs(it.toInt()) } - 0.0180 * 32767.0) <= 2.0)
    }

    @Test
    fun bluetoothCueKeepsTrailingSilenceForScoDrain() {
        val start = MicrophoneCuePlayer.buildPcm(
            start = true,
            shortTailOnly = true,
            masterScale = 0.5f,
            trailingSilenceMs = 420,
        )
        val stop = MicrophoneCuePlayer.buildPcm(
            start = false,
            shortTailOnly = true,
            masterScale = 0.5f,
            trailingSilenceMs = 70,
        )

        assertEquals((400 + 420) * 48, start.size)
        assertEquals((150 + 70) * 48, stop.size)
        // Start cue leaves an exact silent tail so the 400 ms tone drains cleanly.
        assertTrue(start.takeLast(400).all { it == 0.toShort() })
        assertTrue(start.any { it != 0.toShort() })
        assertTrue(stop.any { it != 0.toShort() })
    }

    @Test
    fun ackCueIsShortRisingBloop() {
        val ack = MicrophoneCuePlayer.buildPcm(
            start = true,
            leadingSilenceMs = 0,
            trailingSilenceMs = 120,
            ackOnly = true,
        )

        assertEquals((100 + 120) * 48, ack.size)
        assertTrue(ack.take(4_600).any { it != 0.toShort() })
        assertTrue(ack.takeLast(400).all { it == 0.toShort() })
    }
}