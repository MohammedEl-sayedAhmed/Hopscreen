package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

/** The frame counters and the Android Auto part of the 5-second stats line (#41). */
class PerfStatsTest {

    @Test
    fun `the counter gives frames and kbit per second once a second has passed`() {
        val counter = FrameRateCounter()
        // 31 frames of 5000 bytes, one every 34 ms. The 31st closes a window of 1020 ms and counts too:
        // 31 frames / 1.02 s = 30.4 fps, 155000 bytes * 8 / 1020 ms = 1215.7 kbit/s.
        for (i in 0..30) counter.record(5000, now = 1_000L + i * 34L)
        assertEquals(30.4f, counter.fps, 0.1f)
        assertEquals(1215.7f, counter.kbps, 0.5f)
    }

    @Test
    fun `the counter shows nothing before the first second ends`() {
        val counter = FrameRateCounter()
        counter.record(5000, now = 1_000L)
        counter.record(5000, now = 1_500L)
        assertEquals(0f, counter.fps, 0f)
    }

    @Test
    fun `the AA part shows every step that has frames`() {
        assertEquals("AA 30fps/5200kbps decoded 30fps shown 14fps", PerfStats.aaPart(30.4f, 5200.9f, 30f, 14.6f))
        assertEquals("AA 30fps/5200kbps", PerfStats.aaPart(30f, 5200f, 0f, 0f))
        assertEquals("AA 6fps/93kbps decoded 6fps", PerfStats.aaPart(6f, 93f, 6f, 0f))
    }

    @Test
    fun `the AA part ends with the totals, so one line gives decoded versus shown`() {
        assertEquals(
            "AA 30fps/5200kbps decoded 30fps shown 30fps | total decoded 5200 shown 5190 bunched 40",
            PerfStats.aaPart(30f, 5200f, 30f, 30f, decodedTotal = 5200, shownTotal = 5190, bunchedTotal = 40),
        )
        // A device that reports no shown frames keeps the rest.
        assertEquals(
            "AA 30fps/5200kbps decoded 30fps | total decoded 5200 bunched 0",
            PerfStats.aaPart(30f, 5200f, 30f, 0f, decodedTotal = 5200, shownTotal = 0, bunchedTotal = 0),
        )
    }

    @Test
    fun `the counter keeps a running total across windows`() {
        val counter = FrameRateCounter()
        for (i in 0..60) counter.record(100, now = 1_000L + i * 34L)
        assertEquals(61L, counter.total)
    }

    @Test
    fun `a decoder output less than 8 ms after the last one counts as bunched`() {
        val counter = BunchCounter()
        counter.record(100_000_000L)
        counter.record(133_000_000L) // 33 ms later: normal
        counter.record(134_000_000L) // 1 ms later: bunched
        counter.record(141_999_999L) // 7.999 ms later: bunched
        counter.record(150_000_000L) // exactly 8 ms later: not bunched
        assertEquals(2L, counter.total)
    }

    @Test
    fun `the first decoder output is never bunched`() {
        val counter = BunchCounter()
        counter.record(1L)
        assertEquals(0L, counter.total)
    }
}
