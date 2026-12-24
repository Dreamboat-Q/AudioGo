package com.apir.gemacast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class MicrophoneDspTest {
    private val tuning = MicrophoneTuning(presenceDb = 3.5f, shelfDb = 2.0f)
    private val ceilingSample = (0.70794578 * 32767.0).roundToInt()

    private fun processTone(
        state: MicrophoneDspState,
        amplitude: Double,
        frames: Int,
        startFrame: Int = 0,
        frequencyHz: Double = 1000.0,
        onFrame: (ShortArray) -> Unit = {},
    ): ShortArray {
        var last = ShortArray(0)
        for (frameIndex in 0 until frames) {
            val frame = ShortArray(960)
            val firstSample = (startFrame + frameIndex) * frame.size
            for (index in frame.indices) {
                val phase = 2.0 * PI * frequencyHz * (firstSample + index) / 48000.0
                frame[index] = (amplitude * sin(phase) * 32767.0).roundToInt().toShort()
            }
            MicrophoneDsp.processFrame(frame, tuning, agcEnabled = true, limiterEnabled = true, state = state)
            onFrame(frame)
            last = frame
        }
        return last
    }

    private fun rmsDb(frame: ShortArray): Double {
        var sum = 0.0
        for (sample in frame) {
            val value = sample / 32768.0
            sum += value * value
        }
        return 10.0 * kotlin.math.log10(sum / frame.size)
    }

    @Test
    fun silenceIsNeverBoostedAndKeepsLimiterOpen() {
        val state = MicrophoneDspState()
        repeat(200) {
            val frame = ShortArray(960)
            MicrophoneDsp.processFrame(frame, tuning, agcEnabled = true, limiterEnabled = true, state = state)
            assertTrue(frame.all { it.toInt() == 0 })
        }
        assertEquals(0.0, state.levelGainDb, 0.01)
        assertEquals(0.0, state.speechEnvelopeDb, 0.01)
        assertEquals(1.0, state.limiterGain, 0.0001)
    }

    @Test
    fun normalSpeechStartsAtMeasuredLevelWithoutLimiting() {
        val state = MicrophoneDspState()
        var peakSample = 0
        var last = ShortArray(0)
        processTone(state, amplitude = 0.15, frames = 100) { frame ->
            last = frame
            for (sample in frame) peakSample = maxOf(peakSample, abs(sample.toInt()))
        }
        // 0.15 sine has RMS about -19.5 dBFS; target -22 dBFS wants about -2.5 dB.
        assertTrue("gain=${state.levelGainDb}", state.levelGainDb in -4.0..-1.5)
        assertEquals(1.0, state.limiterGain, 0.0001)
        assertTrue("prePeak=${state.preLimiterPeakDb}", state.preLimiterPeakDb <= -3.0f)
        assertTrue("peakSample=$peakSample", peakSample <= ceilingSample)
        assertTrue("rms=${rmsDb(last)}", rmsDb(last) in -24.5..-20.0)
    }

    @Test
    fun quietSpeechIsLiftedSlowlyWithoutClipping() {
        val state = MicrophoneDspState()
        var peakSample = 0
        var last = ShortArray(0)
        processTone(state, amplitude = 0.0035, frames = 100) { frame ->
            last = frame
            for (sample in frame) peakSample = maxOf(peakSample, abs(sample.toInt()))
        }
        // 0.0035 sine is about -52 dBFS; after a couple of seconds it should be
        // lifted well above the raw level, while staying far below the ceiling.
        assertTrue("gain=${state.levelGainDb}", state.levelGainDb > 12.0)
        assertEquals(1.0, state.limiterGain, 0.0001)
        assertTrue("peakSample=$peakSample", peakSample <= ceilingSample)
        assertTrue("outRms=${rmsDb(last)}", rmsDb(last) > -38.0)
    }

    @Test
    fun loudSpeechAfterQuietSpeechIsTurnedDownBeforeOutput() {
        val state = MicrophoneDspState()
        processTone(state, amplitude = 0.003, frames = 80)
        assertTrue("pre-boost gain=${state.levelGainDb}", state.levelGainDb > 10.0)

        repeat(30) {
            val silence = ShortArray(960)
            MicrophoneDsp.processFrame(silence, tuning, agcEnabled = true, limiterEnabled = true, state = state)
        }

        var peakSample = 0
        val firstLoudFrame = ShortArray(960)
        var first = true
        processTone(state, amplitude = 0.5, frames = 40, startFrame = 500) { frame ->
            if (first) {
                frame.copyInto(firstLoudFrame)
                first = false
            }
            for (sample in frame) peakSample = maxOf(peakSample, abs(sample.toInt()))
        }
        // The first loud frame must already be turned down to the -6 dB floor;
        // it should not be left to the limiter to clean up after a quiet phrase.
        assertEquals(-6.0, state.levelGainDb, 0.05)
        assertEquals(1.0, state.limiterGain, 0.0001)
        assertTrue("peakSample=$peakSample", peakSample <= ceilingSample)
        assertTrue("firstLoudRms=${rmsDb(firstLoudFrame)}", rmsDb(firstLoudFrame) < -8.0)
    }

    @Test
    fun limiterClampsAnExtremePeakToMinusThreeDbfs() {
        val state = MicrophoneDspState()
        val impulse = ShortArray(960)
        impulse[0] = Short.MAX_VALUE
        MicrophoneDsp.processFrame(impulse, tuning, agcEnabled = true, limiterEnabled = true, state = state)
        var peakSample = 0
        for (sample in impulse) peakSample = maxOf(peakSample, abs(sample.toInt()))
        assertTrue("limiter=${state.limiterGain}", state.limiterGain < 1.0)
        assertTrue("peakSample=$peakSample ceiling=$ceilingSample", peakSample <= ceilingSample)
    }
}