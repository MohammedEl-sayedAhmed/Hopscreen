package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetBoxTest {

    private val wide = CarUnits(1760, 720)

    /** One dp of the car's display in units, at the density of the build sheet's example. */
    private val dp = 1.1f

    private fun box(units: CarUnits, minWidth: Float, minHeight: Float, maxWidth: Float = 0f, maxHeight: Float = 0f) =
        WidgetBox.of(units, WidgetShape(minWidth, minHeight, maxWidth, maxHeight), dp)

    @Test
    fun `a widget of about 2 to 1 gets the high box of the build sheet`() {
        // Two rows of a home screen, in the old and in the new sizes of Android.
        for ((w, h) in listOf(250f to 110f, 180f to 110f, 110f to 110f, 276f to 220f)) {
            val box = box(wide, w, h)
            assertEquals("$w x $h", 416f to 208f, box.width to box.height)
            assertFalse(box.flat)
        }
    }

    @Test
    fun `a flat widget gets the flat box`() {
        // One row of a home screen.
        for ((w, h) in listOf(250f to 40f, 180f to 40f, 276f to 102f, 300f to 100f)) {
            val box = box(wide, w, h)
            assertEquals("$w x $h", 416f to 104f, box.width to box.height)
            assertTrue(box.flat)
        }
    }

    @Test
    fun `the border between the two boxes is 2,5 to 1`() {
        assertFalse(box(wide, 249f, 100f).flat)
        assertTrue(box(wide, 250f, 100f).flat)
    }

    @Test
    fun `a widget that names no size gets the high box`() {
        assertEquals(208f, box(wide, 0f, 0f).height)
        assertEquals(208f, box(wide, 250f, 0f).height)
    }

    @Test
    fun `the narrow box is as wide as the room beside the clock, and half or a quarter as high`() {
        for ((w, h) in listOf(1280 to 720, 1024 to 600, 800 to 480)) {
            val units = CarUnits(w, h)
            val width = minOf(416f, units.width - 934f)
            assertEquals(width to width / 2, box(units, 250f, 110f).let { it.width to it.height })
            assertEquals(width to width / 4, box(units, 250f, 40f).let { it.width to it.height })
        }
        assertEquals(346f, box(CarUnits(1280, 720), 250f, 110f).width)
        assertEquals(266f, box(CarUnits(800, 480), 250f, 110f).width, 0.01f)
    }

    @Test
    fun `the box leaves the clock its room on every screen`() {
        for ((w, h) in listOf(1760 to 720, 1920 to 720, 1280 to 720, 1024 to 600, 800 to 480)) {
            val units = CarUnits(w, h)
            val card = HomeLayout(units, rtl = false).clock
            val box = box(units, 250f, 110f)
            assertTrue("$w x $h", card.width - 20f - box.width >= units.pick(440f, 290f))
        }
    }

    @Test
    fun `the widget fills the box`() {
        val box = box(wide, 250f, 110f)
        assertEquals(416f to 208f, box.widgetWidth to box.widgetHeight)
    }

    @Test
    fun `a widget with a largest size keeps it and is not stretched`() {
        // 200 dp are 220 units, and 100 dp are 110.
        val box = box(wide, 180f, 110f, maxWidth = 200f, maxHeight = 100f)
        assertEquals(416f to 208f, box.width to box.height)
        assertEquals(220f, box.widgetWidth, 0.01f)
        assertEquals(110f, box.widgetHeight, 0.01f)
        // A largest size above the box changes nothing.
        val large = box(wide, 180f, 110f, maxWidth = 900f, maxHeight = 900f)
        assertEquals(416f to 208f, large.widgetWidth to large.widgetHeight)
    }

    @Test
    fun `the widget hears its size in dp of the car's display`() {
        assertEquals(378 to 189, box(wide, 250f, 110f).widgetDp(dp))
        assertEquals(378 to 94, box(wide, 250f, 40f).widgetDp(dp))
        // 1024 x 600 with 160 dpi: one dp is one pixel, and a unit is 600 / 720 of one.
        val narrow = CarUnits(1024, 600)
        val box = WidgetBox.of(narrow, WidgetShape(250f, 110f), 1f / narrow.scale)
        assertEquals(245 to 122, box.widgetDp(1f / narrow.scale))
    }

    @Test
    fun `the sizes that Android rounded to pixels are whole dp again`() {
        // A phone with 420 dpi: 95 dp are 249.4 px, and Android gives 249.
        assertEquals(WidgetShape(180f, 90f, 190f, 95f), WidgetShape.ofPixels(2.625f, 473, 236, 499, 249))
        // 250 x 100 dp is on the border, so it must stay flat.
        assertTrue(WidgetBox.of(wide, WidgetShape.ofPixels(2.625f, 656, 263, 0, 0), dp).flat)
    }

    @Test
    fun `a largest size below the smallest one does not count`() {
        assertEquals(WidgetShape(180f, 90f, 0f, 95f), WidgetShape.ofPixels(1f, 180, 90, 100, 95))
        assertEquals(WidgetShape(180f, 90f, 190f, 0f), WidgetShape.ofPixels(1f, 180, 90, 190, 80))
    }

    @Test
    fun `a widget with a largest size hears exactly this size on every car screen`() {
        for ((w, h) in listOf(1760 to 720, 1280 to 720, 1024 to 600, 800 to 480)) {
            val units = CarUnits(w, h)
            val unitsPerDp = CarDisplay.densityDpi(w, h) / 160f / units.scale
            for (most in 40..90) {
                val box = WidgetBox.of(units, WidgetShape(40f, 20f, most.toFloat(), most.toFloat()), unitsPerDp)
                assertEquals("$w x $h", most to most, box.widgetDp(unitsPerDp))
            }
        }
    }

    @Test
    fun `the prayer under the box has the sizes of the build sheet`() {
        assertEquals(PrayerSizes(60, 44f, 44f, 32f, 20), PrayerSizes.underBox(wide, flat = false))
        assertEquals(PrayerSizes(68, 48f, 48f, 34f, 20), PrayerSizes.underBox(wide, flat = true))
        val narrow = CarUnits(1024, 600)
        assertEquals(PrayerSizes(44, 32f, 32f, 28f, 12), PrayerSizes.underBox(narrow, flat = false))
        assertEquals(PrayerSizes(48, 34f, 34f, 28f, 12), PrayerSizes.underBox(narrow, flat = true))
    }

    @Test
    fun `the phone page says nothing while all is well, and one sentence when the widget does not show`() {
        assertEquals(WidgetState.NONE, WidgetState.of(chosen = false, bound = false, silent = false))
        assertEquals(WidgetState.CHOSEN, WidgetState.of(chosen = true, bound = true, silent = false))
        assertEquals(WidgetState.GONE, WidgetState.of(chosen = true, bound = false, silent = false))
        assertEquals(WidgetState.SILENT, WidgetState.of(chosen = true, bound = true, silent = true))
        assertNull(WidgetState.NONE.sentence)
        assertNull(WidgetState.CHOSEN.sentence)
        assertEquals(R.string.car_widget_gone, WidgetState.GONE.sentence)
        assertEquals(R.string.car_widget_silent, WidgetState.SILENT.sentence)
    }

    @Test
    fun `a widget that is gone is gone, whatever was seen of it before`() {
        assertEquals(WidgetState.GONE, WidgetState.of(chosen = true, bound = false, silent = true))
        // A flag that an earlier choice left behind says nothing.
        assertEquals(WidgetState.NONE, WidgetState.of(chosen = false, bound = false, silent = true))
    }

    @Test
    fun `the row names the widget only while the phone still has it`() {
        assertFalse(WidgetState.NONE.named)
        assertFalse(WidgetState.GONE.named)
        assertTrue(WidgetState.CHOSEN.named)
        assertTrue(WidgetState.SILENT.named)
    }
}
