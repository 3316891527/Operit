package com.ai.assistance.operit.ui.common.displays

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FpsFrameSamplerTest {
    @Test fun publishesOncePerSecondAt60And120Hz() {
        for (rate in listOf(60, 120)) {
            val sampler = FpsFrameSampler()
            for (frame in 0..2 * rate) {
                val sample = sampler.recordFrame(frame * 1_000_000_000L / rate)
                val expected = if (frame > 0 && frame % rate == 0) rate else null
                assertEquals("$rate Hz, 第 $frame 帧", expected, sample)
            }
        }
    }

    @Test fun calculatesRateUsingActualElapsedTimeForSlowFrames() {
        val sampler = FpsFrameSampler()
        assertNull(sampler.recordFrame(10_000_000_000L))
        assertNull(sampler.recordFrame(10_800_000_000L))
        assertEquals(1, sampler.recordFrame(12_000_000_000L))
        assertEquals(1, sampler.recordFrame(13_000_000_000L))
    }

    @Test fun detailedModeUsesActualHalfSecondIntervals() {
        val sampler = FpsFrameSampler(500_000_000L)
        for (frame in 0..120) {
            val expected = if (frame == 60 || frame == 120) 120 else null
            assertEquals(expected, sampler.recordFrame(frame * 1_000_000_000L / 120))
        }
    }

    @Test fun warningBandsTrackRefreshRateAndIgnoreInvalidRates() {
        for (hz in listOf(60, 90, 120)) {
            val green = hz * 9 / 10
            val amber = hz * 7 / 10
            assertEquals(FrameBand.NORMAL, frameBand(green, hz.toFloat()))
            assertEquals(FrameBand.SLOW, frameBand(green - 1, hz.toFloat()))
            assertEquals(FrameBand.SLOW, frameBand(amber, hz.toFloat()))
            assertEquals(FrameBand.CRITICAL, frameBand(amber - 1, hz.toFloat()))
        }
        for (hz in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(FrameBand.UNKNOWN, frameBand(90, hz))
        }
    }

    @Test fun nearestRankAndDeadlineUseOnlyValidSamplesFromThisInterval() {
        val samples = WindowFrameSamples()
        samples.record(-1, 10)
        samples.record(0, 10)
        samples.record(30, 0)
        samples.record(30, -1)
        assertNull(samples.take())
        for (duration in 20L downTo 1L) samples.record(duration, 10)
        assertEquals(WindowFrameStats(19, 10, 20), samples.take())
        assertNull(samples.take())
        samples.record(7, 7)
        samples.record(7, 6)
        assertEquals(WindowFrameStats(7, 1, 2), samples.take())
    }

    @Test fun fullFrameBufferCannotInflateLateCountOrLeakIntoNextInterval() {
        val samples = WindowFrameSamples()
        repeat(256) { samples.record(1, 2) }
        samples.record(20, 2)
        assertEquals(WindowFrameStats(1, 0, 256), samples.take())
        samples.record(20, 2)
        assertEquals(WindowFrameStats(20, 1, 1), samples.take())
    }
}
