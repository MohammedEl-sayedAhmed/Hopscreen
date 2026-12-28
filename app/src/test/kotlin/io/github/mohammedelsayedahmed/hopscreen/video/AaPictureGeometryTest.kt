package io.github.mohammedelsayedahmed.hopscreen.video

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the Android Auto picture goes on the car screen, and where a touch lands in it (#234). */
class AaPictureGeometryTest {

    /** The content pixel under a car-screen pixel. AaCarPresentation centers the view on the screen. */
    private fun AaPictureGeometry.touch(x: Int, y: Int, screenW: Int, screenH: Int, fill: Boolean = false): Pair<Int, Int> {
        val (w, h) = viewSize(screenW, screenH, fill)
        return contentPixel(x - (screenW - w) / 2f, y - (screenH - h) / 2f, w, h)
    }

    @Test
    fun `a 1760x720 screen shows one video pixel on one screen pixel`() {
        val picture = AaPictureGeometry(1920, 1080, widthMargin = 160, heightMargin = 360)
        assertEquals(1f, picture.scale(1760, 720, fill = false), 0f)
        assertEquals(1920 to 1080, picture.viewSize(1760, 720, fill = false))
    }

    @Test
    fun `at 1760x720 every touch lands on its own pixel`() {
        val picture = AaPictureGeometry(1920, 1080, widthMargin = 160, heightMargin = 360)
        for (at in listOf(0 to 0, 1759 to 0, 0 to 719, 1759 to 719, 880 to 360)) {
            assertEquals(at, picture.touch(at.first, at.second, 1760, 720))
        }
        for (x in 0 until 1760) assertEquals(x, picture.touch(x, 360, 1760, 720).first)
        for (y in 0 until 720) assertEquals(y, picture.touch(880, y, 1760, 720).second)
    }

    @Test
    fun `a screen wider than the video scales the picture up, and touches follow`() {
        val picture = AaPictureGeometry(1920, 1080, widthMargin = 0, heightMargin = 540)
        assertEquals(2560 to 1440, picture.viewSize(2560, 720, fill = false))
        assertEquals(0 to 0, picture.touch(0, 0, 2560, 720))
        assertEquals(960 to 270, picture.touch(1280, 360, 2560, 720))
        assertEquals(1919 to 539, picture.touch(2559, 719, 2560, 720))
    }

    @Test
    fun `whole picture keeps the bars, and a touch on a bar gives the nearest edge`() {
        val picture = AaPictureGeometry(1920, 1080, widthMargin = 0, heightMargin = 0)
        assertEquals(1280 to 720, picture.viewSize(1760, 720, fill = false))
        assertEquals(0 to 540, picture.touch(0, 360, 1760, 720))
        assertEquals(960 to 540, picture.touch(880, 360, 1760, 720))
    }

    @Test
    fun `fill covers the screen, and a touch at the top lands below the cut edge`() {
        val picture = AaPictureGeometry(1920, 1080, widthMargin = 0, heightMargin = 0)
        assertEquals(1920 to 1080, picture.viewSize(1920, 720, fill = true))
        assertEquals(0 to 180, picture.touch(0, 0, 1920, 720, fill = true))
    }
}
