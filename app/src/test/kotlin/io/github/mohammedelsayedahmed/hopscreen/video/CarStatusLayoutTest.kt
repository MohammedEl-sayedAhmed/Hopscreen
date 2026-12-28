package io.github.mohammedelsayedahmed.hopscreen.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarStatusLayoutTest {

    /** The page on a car screen of [w] x [h] px, with the density that the car display gets. */
    private class Screen(val w: Int, val h: Int) {
        private val density = CarDisplay.densityDpi(w, h) / 160f
        val widthDp = w / density
        val heightDp = h / density
        val page = CarStatusLayout.of(widthDp, heightDp)
        override fun toString() = "$w x $h"
    }

    private val wideScreens = listOf(
        Screen(1760, 720), Screen(1920, 720), Screen(1280, 720), Screen(1920, 1080), Screen(1024, 600), Screen(800, 480), Screen(1280, 480),
    )
    private val tallScreens = listOf(Screen(720, 1280), Screen(1080, 1920))
    private val carScreens = wideScreens + tallScreens

    @Test
    fun `1760 x 720 has the measurements of the design`() {
        val page = Screen(1760, 720).page
        assertFalse(page.tall)
        assertEquals(1f, page.scale, 0f)
        assertEquals(72f, page.side, 0.5f)
        assertEquals(144f, page.clockSize, 0.5f)
        assertEquals(162f, page.clockBaseline - page.clockSize * CarStatusLayout.CAPS, 1f)
        assertEquals(733f, page.titleStart, 1f)
        assertEquals(207f, page.actionTop, 1f)
        assertEquals(246f, page.drawingTop, 1f)
        assertEquals(156f, page.drawingHeight, 0.5f)
    }

    @Test
    fun `a wide car screen has two halves and a tall one puts the clock on top`() {
        for (s in wideScreens) assertFalse("$s", s.page.tall)
        for (s in tallScreens) assertTrue("$s", s.page.tall)
    }

    @Test
    fun `no car screen shrinks the page`() {
        for (s in carScreens) assertEquals("$s", 1f, s.page.scale, 0f)
    }

    @Test
    fun `the longest title and the widest time fit on each car screen`() {
        for (s in carScreens) {
            // "Start Android Auto on your phone" is 447 dp wide in the phone's standard font.
            assertTrue("$s: ${s.page.titleRoom}", s.page.titleRoom >= 450f)
            // "20:00" is about 2.4 times as wide as the digits' size.
            assertTrue("$s: ${s.page.clockRoom}", s.page.clockRoom >= 2.4f * s.page.clockSize)
        }
    }

    @Test
    fun `nothing leaves the screen and nothing overlaps on each car screen`() {
        for (s in carScreens) check("$s", s.page, s.widthDp, s.heightDp)
    }

    @Test
    fun `nothing leaves the screen and nothing overlaps at any other size`() {
        for (w in 200..2000 step 40) for (h in 200..2000 step 40) {
            check("$w x $h dp", CarStatusLayout.of(w.toFloat(), h.toFloat()), w.toFloat(), h.toFloat())
        }
    }

    /** Checks the page with a title of two lines, the tallest case. */
    private fun check(screen: String, page: CarStatusLayout, w: Float, h: Float) {
        val s = page.scale
        val clockTop = page.clockBaseline - page.clockSize * CarStatusLayout.CAPS
        val titleTop = page.titleBaseline - CarStatusLayout.TITLE * CarStatusLayout.CAPS * s
        val nameBottom = page.nameBaseline + 6f * s
        val bottom = page.drawingTop + page.drawingHeight + CarStatusLayout.TITLE_LINE * s
        val dateBottom = page.dateBaseline + 8f * s
        assertTrue("$screen: scale $s", s > 0f && s <= 1f)
        assertTrue("$screen: the name touches the clock", clockTop > nameBottom + 5f * s)
        assertTrue("$screen: the name touches the title", titleTop > nameBottom + 5f * s)
        assertTrue("$screen: the drawing leaves the screen", bottom <= h)
        assertTrue("$screen: the date leaves the screen", dateBottom <= h)
        assertTrue("$screen: the drawing is too wide", page.titleStart + CarStatusLayout.DRAWING_WIDTH * s <= w - page.side + 0.1f)
        assertTrue("$screen: the title is too wide", page.titleStart + page.titleRoom <= w - page.side + 0.1f)
        if (page.tall) {
            assertTrue("$screen: the date touches the title", titleTop > dateBottom + 10f * s)
        } else {
            assertTrue("$screen: the halves touch", page.side + page.clockRoom < page.titleStart)
            assertEquals("$screen: the rows differ", titleTop, clockTop, 0.1f)
        }
    }

    @Test
    fun `a narrower screen gets less side space and a smaller clock before anything shrinks`() {
        val narrow = Screen(1280, 720).page
        assertEquals(48f, narrow.side, 0.5f)
        assertEquals(120f, narrow.clockSize, 0.5f)
        assertEquals(457f, narrow.titleStart, 1f)
    }

    @Test
    fun `a square screen puts the clock on top`() {
        assertTrue(CarStatusLayout.of(600f, 600f).tall)
        assertTrue(CarStatusLayout.of(2000f, 2000f).tall)
    }

    @Test
    fun `a small screen shrinks all sizes`() {
        val page = CarStatusLayout.of(440f, 220f)
        assertEquals(0.5f, page.scale, 0.001f)
        assertEquals(21.3f, page.side, 0.5f)
        assertEquals(78f, page.drawingHeight, 0.5f)
    }

    @Test
    fun `a size that is not known yet gets the layout of the reference screen`() {
        val reference = CarStatusLayout.of(1322f, 541f)
        assertEquals(reference, CarStatusLayout.of(0f, 0f))
        assertEquals(reference, CarStatusLayout.of(-1f, 500f))
    }
}
