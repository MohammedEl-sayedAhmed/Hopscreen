package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint
import io.github.mohammedelsayedahmed.hopscreen.video.PixelBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The place of the car screen on the phone, and where a finger on it lands (#259). */
class PreviewScreenTest {
    private val car = PreviewScreen.CAR

    @Test
    fun `the picture keeps its shape in the middle of the phone`() {
        // A wide phone: the width decides. With a camera hole at the left and a bar at the bottom.
        assertEquals(PixelBox(0, 73, 2772, 1207), car.placeIn(0, 0, 2772, 1280))
        val box = car.placeIn(110, 0, 2772, 1202)
        assertEquals(110 to 2772, box.left to box.right)
        assertEquals(1760f / 720, box.width.toFloat() / box.height, 0.003f)
        // Upright, before the phone turned.
        assertEquals(PixelBox(0, 1124, 1280, 1648), car.placeIn(0, 0, 1280, 2772))
        // A screen that is wider than the car's: the height decides.
        assertEquals(PixelBox(120, 0, 1880, 720), car.placeIn(0, 0, 2000, 720))
    }

    @Test
    fun `no room gives an empty place and no error`() {
        assertEquals(0, car.placeIn(0, 0, 0, 0).width)
        assertEquals(0, car.placeIn(100, 100, 50, 50).width)
    }

    @Test
    fun `a finger lands on the same part of the car screen`() {
        assertEquals(TouchPoint(3, 0f, 0f), car.finger(3, 0f, 0f, 2772, 1134))
        assertEquals(TouchPoint(0, 880f, 360f), car.finger(0, 1386f, 567f, 2772, 1134))
        val last = car.finger(1, 2771.9f, 1133.9f, 2772, 1134)
        assertTrue("$last", last.x > 1759f && last.x < 1760f && last.y > 719f && last.y < 720f)
    }
}
