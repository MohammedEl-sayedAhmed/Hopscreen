package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The lines of the trip on the card "Speed and trip" (#261), with made-up numbers. */
class TripLinesTest {
    private val minute = 60_000L

    @Test
    fun `the trip of the build sheet`() {
        // 12.4 km at 7.5 litres for 100 km and 19.25 a litre are 17.90.
        assertEquals(TripLines("12.4", 0, 26, "18 EGP"), TripLines.of(12_400, 26 * minute, 7.5, 19.25, "EGP"))
    }

    @Test
    fun `a long trip`() {
        assertEquals(TripLines("100", 3, 5, "145 EGP"), TripLines.of(100_300, 185 * minute + 10_000, 7.5, 19.25, "EGP"))
    }

    @Test
    fun `no cost without both numbers`() {
        assertNull(TripLines.of(12_400, 26 * minute, 7.5, null, "EGP").cost)
        assertNull(TripLines.of(12_400, 26 * minute, null, 19.25, "EGP").cost)
    }

    @Test
    fun `a region without a currency shows the number alone`() {
        assertEquals("18", TripLines.of(12_400, 26 * minute, 7.5, 19.25, "").cost)
    }

    @Test
    fun `the start of a trip`() {
        assertEquals(TripLines("0.0", 0, 0, "0 EGP"), TripLines.of(0, 0, 7.5, 19.25, "EGP"))
    }

    @Test
    fun `the text form holds no value`() {
        val text = TripLines.of(12_400, 26 * minute, 7.5, 19.25, "EGP").toString()
        assertFalse(text, text.contains("12") || text.contains("26") || text.contains("18"))
    }
}
