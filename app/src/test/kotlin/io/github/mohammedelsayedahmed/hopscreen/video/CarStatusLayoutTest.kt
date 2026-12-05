package io.github.mohammedelsayedahmed.hopscreen.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarStatusLayoutTest {

    @Test
    fun `a wide car screen gets the row layout at full size`() {
        // 1760 x 720 px at 213 dpi is 1322 x 541 dp.
        val layout = CarStatusLayout.of(1322f, 541f)
        assertFalse(layout.portrait)
        assertEquals(1f, layout.scale, 0.001f)
    }

    @Test
    fun `a portrait car screen gets the stacked layout at full size`() {
        // 1080 x 1440 px at 319 dpi is 542 x 722 dp.
        val layout = CarStatusLayout.of(542f, 722f)
        assertTrue(layout.portrait)
        assertEquals(1f, layout.scale, 0.001f)
    }

    @Test
    fun `a screen that is only a little wider than tall is stacked`() {
        assertTrue(CarStatusLayout.of(720f, 540f).portrait)
        assertTrue(CarStatusLayout.of(809f, 540f).portrait)
        assertFalse(CarStatusLayout.of(810f, 540f).portrait)
    }

    @Test
    fun `a square screen is stacked`() {
        assertTrue(CarStatusLayout.of(600f, 600f).portrait)
    }

    @Test
    fun `a smaller screen shrinks the sizes`() {
        val wide = CarStatusLayout.of(960f, 541f)
        assertFalse(wide.portrait)
        assertEquals(960f / 1100f, wide.scale, 0.001f)

        val phone = CarStatusLayout.of(411f, 700f)
        assertTrue(phone.portrait)
        assertEquals(411f / 540f, phone.scale, 0.001f)
    }

    @Test
    fun `a shorter portrait screen shrinks the sizes by its height`() {
        // (600 - 2 x 24) / 670 and (680 - 2 x 24) / 670.
        val short = CarStatusLayout.of(542f, 600f)
        assertTrue(short.portrait)
        assertEquals(552f / 670f, short.scale, 0.001f)
        assertEquals(632f / 670f, CarStatusLayout.of(542f, 680f).scale, 0.001f)
    }

    @Test
    fun `the car portrait size needs no shrink and keeps its free edges`() {
        // 542 x 722 dp: 670 dp of page and footer leave 26 dp above and below.
        val layout = CarStatusLayout.of(542f, 722f)
        assertEquals(1f, layout.scale, 0f)
        assertTrue((722f - layout.scale * CarStatusLayout.PORTRAIT_CONTENT_DP) / 2 >= CarStatusLayout.EDGE_DP)
    }

    @Test
    fun `a portrait screen of any height keeps the free edges`() {
        for (h in 520..900 step 20) {
            val s = CarStatusLayout.of(542f, h.toFloat()).scale
            val free = (h - s * CarStatusLayout.PORTRAIT_CONTENT_DP) / 2
            assertTrue("height $h: $free dp free", free >= CarStatusLayout.EDGE_DP - 0.01f)
        }
    }

    @Test
    fun `the scale never grows past one`() {
        assertEquals(1f, CarStatusLayout.of(2400f, 1000f).scale, 0f)
        assertEquals(1f, CarStatusLayout.of(900f, 1600f).scale, 0f)
    }

    @Test
    fun `the scale never drops below the floor`() {
        assertEquals(CarStatusLayout.MIN_SCALE, CarStatusLayout.of(200f, 100f).scale, 0f)
    }

    @Test
    fun `a size that is not known yet gets the stacked layout at full size`() {
        assertEquals(CarStatusLayout(portrait = true, scale = 1f), CarStatusLayout.of(0f, 0f))
        assertEquals(CarStatusLayout(portrait = true, scale = 1f), CarStatusLayout.of(-1f, 500f))
    }
}
