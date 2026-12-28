package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The place for the prayer times, from a made-up source that gives one or refuses. */
class PrayerPlaceTest {

    private val memory = PrayerPlace()
    private val here = GeoPlace(12.25, 34.75)

    @Test
    fun `a refused place is the last known one, so the prayer stays`() {
        assertSame(here, memory.read(on = { true }) { here })
        repeat(3) { assertSame(here, memory.read(on = { true }) { null }) }
    }

    @Test
    fun `a new place takes the place of the old one`() {
        memory.read(on = { true }) { here }
        val there = GeoPlace(-12.25, 34.75)
        assertSame(there, memory.read(on = { true }) { there })
        assertSame(there, memory.read(on = { true }) { null })
    }

    @Test
    fun `a place that was never known gives nothing`() {
        assertNull(memory.read(on = { true }) { null })
    }

    @Test
    fun `prayer times that are off forget the place and do not ask for one`() {
        memory.read(on = { true }) { here }
        var asked = 0
        assertNull(memory.read(on = { false }) { asked++; here })
        assertEquals(0, asked)
        assertNull(memory.read(on = { true }) { null })
    }

    @Test
    fun `a switch that goes off during the question keeps no place`() {
        var on = true
        assertNull(memory.read(on = { on }) { on = false; here })
        assertNull(memory.read(on = { true }) { null })
    }

    @Test
    fun `the switch on the phone can forget the place at once`() {
        memory.read(on = { true }) { here }
        memory.forget()
        assertNull(memory.read(on = { true }) { null })
    }

    @Test
    fun `the text of a place does not hold it`() {
        for (number in listOf("12.25", "34.75")) assertFalse(here.toString().contains(number))
    }
}
