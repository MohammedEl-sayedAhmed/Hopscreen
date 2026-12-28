package io.github.mohammedelsayedahmed.hopscreen.video

import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaSize
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.UiSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The area of Android Auto beside our own bar (#253): its own bar is hidden, nothing of the map is, and touches land right. */
class AaAreaTest {

    private val screens = listOf(1760 to 720, 1280 to 720, 1024 to 600, 800 to 480)

    private fun density(width: Int, height: Int, size: UiSize) =
        AaArea.tallEnough(AppSettings.autoVideoDpi(width, height, size), width, height)

    private fun area(width: Int, height: Int, size: UiSize = UiSize.SMALL): AaArea {
        val video = AaServiceDiscovery.defaultResolution(portrait = false, AaSize.AUTO, carLongSide = width)
        return AaArea.beside(width, height, video.width, video.height, density(width, height, size))!!
    }

    private fun AaArea.content() = (videoWidth - widthMargin) to (videoHeight - heightMargin)

    /** The pixel of Android Auto's area under a pixel of the car's screen. */
    private fun AaArea.touch(x: Int, y: Int, width: Int = screenWidth, height: Int = screenHeight): Pair<Int, Int> {
        val video = videoOn(width, height)
        return AaPictureGeometry(videoWidth, videoHeight, widthMargin, heightMargin)
            .contentPixel((x - video.left).toFloat(), (y - video.top).toFloat(), video.width, video.height)
    }

    @Test
    fun `1760 x 720 has the numbers of the build sheet`() {
        val small = area(1760, 720)
        assertEquals(PixelBox(140, 20, 1740, 700), small.visible)
        assertEquals(89, small.ownBar)
        // 1600 + 89 is odd, and the margins are even.
        assertEquals(1690 to 680, small.content())
        assertEquals(PixelBox(-64, -180, 1856, 900), small.videoOn(1760, 720))
        // Android Auto's area starts at x 51.
        assertEquals(51, small.videoOn(1760, 720).left + small.widthMargin / 2)
        assertEquals(listOf(89, 107, 121), UiSize.entries.map { area(1760, 720, it).ownBar })
    }

    @Test
    fun `the picture starts at 140 units, and Android Auto's own bar ends there`() {
        for ((w, h) in screens) for (size in UiSize.entries) {
            val area = area(w, h, size)
            val name = "$w x $h $size $area"
            val s = h / 720f
            assertEquals(name, 140 * s, area.visible.left.toFloat(), 0.5f)
            assertEquals(name, w - 20 * s, area.visible.right.toFloat(), 0.5f)
            assertEquals(name, 20 * s, area.visible.top.toFloat(), 0.5f)
            assertEquals(name, h - 20 * s, area.visible.bottom.toFloat(), 0.5f)
            val areaLeft = area.videoOn(w, h).left + area.widthMargin / 2
            assertEquals(name, area.visible.left, areaLeft + area.ownBar)
            assertTrue(name, area.ownBar * 160f / area.density >= 80f)
            // At most half a pixel of the map lies behind our bar too.
            assertTrue(name, area.ownBar - area.density / 2f <= 0.5f)
            // The left end of the area is on the screen, so our bar covers all of the other one.
            assertTrue(name, areaLeft >= 0)
        }
    }

    @Test
    fun `one pixel of the video is one pixel of the screen, and the video has them all`() {
        for ((w, h) in screens) for (size in UiSize.entries) {
            val area = area(w, h, size)
            val name = "$w x $h $size $area"
            val video = area.videoOn(w, h)
            assertEquals(name, 1f, area.scale, 0f)
            assertEquals(name, area.videoWidth to area.videoHeight, video.width to video.height)
            assertTrue(name, area.widthMargin >= 0 && area.heightMargin >= 0)
            assertTrue(name, area.widthMargin % 2 == 0 && area.heightMargin % 2 == 0)
            val (width, height) = area.content()
            assertTrue(name, width - area.visible.width - area.ownBar in 0..1 && height - area.visible.height in 0..1)
        }
    }

    @Test
    fun `the letters are as large as without our bar, except at Large`() {
        for ((w, h) in screens) for (size in listOf(UiSize.SMALL, UiSize.MEDIUM)) {
            assertEquals("$w x $h $size", AppSettings.autoVideoDpi(w, h, size), area(w, h, size).density)
        }
        // Without our bar: 256, 256, 213 and 170.
        assertEquals(listOf(241, 241, 201, 161), screens.map { (w, h) -> area(w, h, UiSize.LARGE).density })
    }

    @Test
    fun `a density that is low enough stays, and a very small screen gets the lowest one`() {
        assertEquals(241, AaArea.tallEnough(242, 1760, 720))
        assertEquals(241, AaArea.tallEnough(241, 1760, 720))
        assertEquals(177, AaArea.tallEnough(177, 1760, 720))
        assertEquals(80, AaArea.tallEnough(80, 400, 200))
    }

    @Test
    fun `a touch on the picture reaches the pixel that shows there`() {
        for ((w, h) in screens) for (size in UiSize.entries) {
            val area = area(w, h, size)
            val seen = area.visible
            for (x in seen.left until seen.right) assertEquals("$w x $h $size x $x", x - seen.left + area.ownBar, area.touch(x, h / 2).first)
            for (y in seen.top until seen.bottom) assertEquals("$w x $h $size y $y", y - seen.top, area.touch(w / 2, y).second)
        }
    }

    @Test
    fun `the first and the last pixel of the picture belong to Android Auto, and the next ones to us`() {
        val seen = area(1760, 720).visible
        for ((x, y) in listOf(140f to 20f, 1739.9f to 20f, 140f to 699.9f, 1739.9f to 699.9f)) assertTrue("$x $y", seen.contains(x, y))
        for ((x, y) in listOf(139.9f to 300f, 1740f to 300f, 900f to 19.9f, 900f to 700f)) assertTrue("$x $y", !seen.contains(x, y))
    }

    @Test
    fun `a video that is too small is scaled up, and covers the same part of the screen`() {
        // "720p" on a wide screen, a screen wider than every video, and the largest number that a driver can type.
        val cases = listOf(listOf(1760, 720, 1280, 720, 256), listOf(2560, 720, 1920, 1080, 177), listOf(1280, 720, 1280, 720, 640), listOf(1280, 720, 800, 480, 213))
        for ((w, h, videoW, videoH, density) in cases) {
            val area = AaArea.beside(w, h, videoW, videoH, density)!!
            assertTrue("$area", area.scale > 1f)
            val video = area.videoOn(w, h)
            val (width, height) = area.content()
            val left = video.left + area.widthMargin / 2 * area.scale
            assertTrue("$area", width <= videoW && height <= videoH)
            assertTrue("own bar of $area", left + area.density / 2f * area.scale <= area.visible.left)
            assertTrue("right of $area", left + width * area.scale >= area.visible.right - 1)
            assertTrue("bottom of $area", video.top + (area.heightMargin / 2 + height) * area.scale >= area.visible.bottom - 1)
            // The letters keep their size on the screen.
            assertEquals("$area", density.toFloat(), area.density * area.scale, area.scale)
        }
    }

    @Test
    fun `a new screen size in the same session shows the same picture, scaled`() {
        val area = area(1760, 720)
        for ((w, h) in listOf(1280 to 720, 1024 to 592, 1920 to 1080)) {
            val seen = AaArea.visibleOn(w, h)
            val (x, y) = area.touch(seen.left, seen.top, w, h)
            assertTrue("$w x $h $x $y", x in area.ownBar..area.ownBar + 2 && y in 0..2)
            val video = area.videoOn(w, h)
            val right = video.left + (area.widthMargin / 2f + area.content().first) * video.width / area.videoWidth
            assertTrue("$w x $h $right", right <= seen.right + 2)
        }
    }

    @Test
    fun `a screen without a layout has no area`() {
        for ((w, h) in listOf(1080 to 1920, 1024 to 768, 0 to 0)) assertNull(AaArea.beside(w, h, 1920, 1080, 177))
    }
}
