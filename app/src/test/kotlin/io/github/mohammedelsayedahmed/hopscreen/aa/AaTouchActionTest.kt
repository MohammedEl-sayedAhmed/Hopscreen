package io.github.mohammedelsayedahmed.hopscreen.aa

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The codes sent to Android Auto for each finger step. The pinch on the QDriveLink car on
 * 2026-12-05 did nothing, because the second finger went out as 0 and 1 (a new one-finger touch).
 */
class AaTouchActionTest {

    @Test
    fun `a pinch sends its own codes for the second finger`() {
        // The steps of one pinch, in the order the car sent them: 0, 261, 2, 6, 1.
        val steps = listOf(
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP,
        )
        assertEquals(listOf(0, 5, 2, 6, 1), steps.map { AaTouchAction.of(it) })
    }

    @Test
    fun `the codes are Android Auto's PointerAction numbers`() {
        assertEquals(0, AaTouchAction.DOWN)
        assertEquals(1, AaTouchAction.UP)
        assertEquals(2, AaTouchAction.MOVED)
        assertEquals(5, AaTouchAction.POINTER_DOWN)
        assertEquals(6, AaTouchAction.POINTER_UP)
    }

    @Test
    fun `cancel, hover and outside are not sent`() {
        assertNull(AaTouchAction.of(MotionEvent.ACTION_CANCEL))
        assertNull(AaTouchAction.of(MotionEvent.ACTION_OUTSIDE))
        assertNull(AaTouchAction.of(MotionEvent.ACTION_HOVER_MOVE))
    }

    @Test
    fun `the log names each code`() {
        assertEquals("POINTER_DOWN", AaTouchAction.name(5))
        assertEquals("POINTER_UP", AaTouchAction.name(6))
        assertEquals("code 9", AaTouchAction.name(9))
    }
}
