package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarUiTest {

    @Test
    fun `one unit is one pixel on the reference screen`() {
        val units = CarUnits(1760, 720)
        assertEquals(1f, units.scale, 0f)
        assertEquals(1760f, units.width, 0f)
    }

    @Test
    fun `units of the same screen are equal`() {
        assertEquals(CarUnits(1024, 600), CarUnits(1024, 600))
        assertNotEquals(CarUnits(1024, 600), CarUnits(1280, 720))
    }

    @Test
    fun `the width decides the layout`() {
        assertTrue(CarUnits(1760, 720).wide)
        assertTrue(CarUnits(1920, 720).wide)
        for ((w, h) in listOf(1280 to 720, 1024 to 600, 800 to 480, 1920 to 1080)) {
            val units = CarUnits(w, h)
            assertTrue("$w x $h", units.designed)
            assertFalse("$w x $h", units.wide)
        }
        assertEquals(1228.8f, CarUnits(1024, 600).width, 0.1f)
        assertEquals(1200f, CarUnits(800, 480).width, 0f)
    }

    @Test
    fun `portrait screens and very narrow ones have no design`() {
        for ((w, h) in listOf(720 to 1280, 1080 to 1920, 1080 to 1440, 1024 to 768, 799 to 480, 0 to 0)) {
            assertFalse("$w x $h", CarUnits(w, h).designed)
        }
    }

    @Test
    fun `every text has a contrast of 4,5 to 1, and a button that is off has 3 to 1`() {
        for ((name, c) in listOf("day" to CarColors.Day, "night" to CarColors.Night)) {
            val texts = listOf(
                c.text to c.card, c.text to c.raised, c.text to c.ground, c.text2 to c.card, c.text2 to c.raised, c.onInk to c.ink,
            )
            for ((text, surface) in texts) assertTrue("$name $text on $surface", contrast(text, surface) >= 4.5f)
            for (surface in listOf(c.card, c.ground)) assertTrue("$name off on $surface", contrast(c.off, surface) >= 3f)
        }
        // Two values of the build sheet, so that this formula is the same as the one there.
        assertEquals(8.3f, contrast(CarColors.Day.text2, CarColors.Day.card), 0.05f)
        assertEquals(6.9f, contrast(CarColors.Night.text2, CarColors.Night.raised), 0.05f)
    }

    /** The contrast of WCAG 2. */
    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
