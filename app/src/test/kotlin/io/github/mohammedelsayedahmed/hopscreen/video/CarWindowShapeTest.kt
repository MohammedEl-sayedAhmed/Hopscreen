package io.github.mohammedelsayedahmed.hopscreen.video

import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the one window of the new car screen can stay, and when it needs a new one (#241). */
class CarWindowShapeTest {
    private val built = CarWindowShape(1760, 720, 213)

    @Test
    fun `a new encoder surface, page or language on the same screen keeps the window`() {
        assertTrue(built.canStay(showing = true, display = CarWindowShape(1760, 720, 213)))
    }

    @Test
    fun `a new width, height or density needs a new window`() {
        assertFalse(built.canStay(showing = true, display = CarWindowShape(1280, 720, 213)))
        assertFalse(built.canStay(showing = true, display = CarWindowShape(1760, 1080, 213)))
        assertFalse(built.canStay(showing = true, display = CarWindowShape(1760, 720, 160)))
    }

    @Test
    fun `the size in dp follows the density`() {
        assertEquals(1322 to 540, built.widthDp to built.heightDp)
        assertEquals(901 to 540, CarWindowShape(800, 480, 142).let { it.widthDp to it.heightDp })
    }

    @Test
    fun `a touch past an edge lands on the last pixel`() {
        assertEquals(TouchPoint(3, 1759f, 719f), built.inside(TouchPoint(3, 1760f, 720.5f)))
        assertEquals(TouchPoint(0, 0f, 0f), built.inside(TouchPoint(0, -1f, -0.5f)))
        assertEquals(TouchPoint(0, 880f, 360f), built.inside(TouchPoint(0, 880f, 360f)))
    }

    @Test
    fun `a window that Android closed needs a new one`() {
        assertFalse(built.canStay(showing = false, display = built))
    }
}
