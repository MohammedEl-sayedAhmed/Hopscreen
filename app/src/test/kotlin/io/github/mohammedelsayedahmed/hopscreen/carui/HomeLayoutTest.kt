package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {

    private val screens = listOf(1760 to 720, 1920 to 720, 1280 to 720, 1024 to 600, 800 to 480, 1920 to 1080)

    private fun layout(w: Int, h: Int, rtl: Boolean = false) = HomeLayout(CarUnits(w, h), rtl)
    private fun HomeLayout.cards() = listOf(music, clock, drive, allApps, settings)

    @Test
    fun `1760 x 720 has the places of the build sheet`() {
        val home = layout(1760, 720)
        assertEquals(Place(140f, 20f, 700f, 680f), home.music)
        assertEquals(Place(860f, 20f, 880f, 360f), home.clock)
        assertEquals(Place(860f, 400f, 670f, 300f), home.drive)
        assertEquals(Place(1550f, 400f, 190f, 140f), home.allApps)
        assertEquals(Place(1550f, 560f, 190f, 140f), home.settings)
    }

    @Test
    fun `the narrow layout has the places of the build sheet`() {
        for ((w, h) in listOf(1280 to 720, 1024 to 600, 800 to 480)) {
            val width = CarUnits(w, h).width
            val home = layout(w, h)
            assertEquals(Place(140f, 20f, 440f, 680f), home.music)
            assertEquals(Place(600f, 20f, width - 620f, 360f), home.clock)
            assertEquals(Place(600f, 400f, width - 790f, 300f), home.drive)
            assertEquals(Place(width - 170f, 400f, 150f, 140f), home.allApps)
            assertEquals(Place(width - 170f, 560f, 150f, 140f), home.settings)
        }
    }

    @Test
    fun `the cards never touch, and they stay beside the bar and inside the screen`() {
        for ((w, h) in screens) for (rtl in listOf(false, true)) {
            val cards = layout(w, h, rtl).cards()
            for (c in cards) {
                assertTrue("$w x $h $c", c.x >= 140f && c.right <= CarUnits(w, h).width - 20f && c.y >= 20f && c.bottom <= 700f)
            }
            for ((i, a) in cards.withIndex()) for (b in cards.drop(i + 1)) {
                val apart = maxOf(b.x - a.right, a.x - b.right, b.y - a.bottom, a.y - b.bottom)
                assertTrue("$w x $h $a $b", apart >= 19.9f)
            }
        }
    }

    @Test
    fun `Arabic mirrors the cards beside the bar`() {
        val home = layout(1760, 720, rtl = true)
        assertEquals(Place(1040f, 20f, 700f, 680f), home.music)
        assertEquals(Place(140f, 20f, 880f, 360f), home.clock)
        assertEquals(Place(350f, 400f, 670f, 300f), home.drive)
        assertEquals(Place(140f, 400f, 190f, 140f), home.allApps)
        assertEquals(Place(140f, 560f, 190f, 140f), home.settings)
    }

    @Test
    fun `the music buttons fit in their cards and stay large enough for a finger`() {
        for ((w, h) in screens) {
            val units = CarUnits(w, h)
            val home = layout(w, h)
            val startGuide = units.pick(156 + 2 * (124 + 52), 120 + 2 * (100 + 20))
            val musicCard = units.pick(168 + 2 * (116 + 56), 128 + 2 * (102 + 18))
            assertTrue("$w x $h", startGuide <= home.drive.width && musicCard <= home.music.width - 48)
            // 800 x 480 has the smallest pixels: 100 units are 67 px there.
            assertTrue("$w x $h", 100 * units.scale >= 66f && home.allApps.height * units.scale >= 84f)
        }
    }
}
