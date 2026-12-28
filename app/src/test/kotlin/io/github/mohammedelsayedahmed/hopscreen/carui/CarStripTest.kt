package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarStripTest {

    @Test
    fun `on the wide screen the strip stands where the sheet draws it`() {
        assertEquals(Place(1016f, 40f, 704f, 104f), stripPlace(CarUnits(1760, 720)))
        assertEquals(Place(1176f, 40f, 704f, 104f), stripPlace(CarUnits(1920, 720)))
    }

    @Test
    fun `on a narrow screen the strip starts after the search field of the map and ends 40 from the edge`() {
        for ((width, height) in listOf(1280 to 720, 1024 to 600, 800 to 480, 1600 to 720)) {
            val units = CarUnits(width, height)
            val place = stripPlace(units)
            assertTrue("$width x $height starts at ${place.x}", place.x >= 640f)
            assertEquals("$width x $height", units.width - 40f, place.right, 0.01f)
            assertEquals(40f, place.y)
            assertEquals(104f, place.height)
        }
        assertEquals(600f, stripPlace(CarUnits(1280, 720)).width)
        assertEquals("the narrowest screen with a design", 520f, stripPlace(CarUnits(800, 480)).width, 0.01f)
    }

    @Test
    fun `white on the glass has 6 to 1 over a pure white map`() {
        // The glass is #111214 at 66%. Over white, each channel is 0.66 of the glass and 0.34 of 255.
        fun channel(glass: Int) = (0.66 * glass + 0.34 * 255) / 255
        fun linear(c: Double) = if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        val under = 0.2126 * linear(channel(0x11)) + 0.7152 * linear(channel(0x12)) + 0.0722 * linear(channel(0x14))
        val contrast = 1.05 / (under + 0.05)
        assertTrue("contrast $contrast", contrast >= 6.0)
        assertEquals(0xA8, (StripGlass.alpha * 255).toInt())
    }
}
