package io.github.mohammedelsayedahmed.hopscreen.video

import io.github.mohammedelsayedahmed.hopscreen.aa.AaTouchAction
import org.junit.Assert.assertEquals
import org.junit.Test

/** A cancel must not leave a finger down for Android Auto (#241). */
class AaOpenFingersTest {
    private val fingers = AaOpenFingers()
    private val first = Triple(600, 300, 0)
    private val second = Triple(900, 300, 1)

    @Test
    fun `with no finger down there is nothing to lift`() {
        assertEquals(emptyList<AaTouch>(), fingers.liftAll())
        fingers.sent(AaTouch(listOf(first), 0, AaTouchAction.DOWN))
        fingers.sent(AaTouch(listOf(first), 0, AaTouchAction.UP))
        assertEquals(emptyList<AaTouch>(), fingers.liftAll())
    }

    @Test
    fun `one finger goes up where it was last, and only once`() {
        fingers.sent(AaTouch(listOf(first), 0, AaTouchAction.DOWN))
        val moved = Triple(650, 310, 0)
        fingers.sent(AaTouch(listOf(moved), 0, AaTouchAction.MOVED))
        assertEquals(listOf(AaTouch(listOf(moved), 0, AaTouchAction.UP)), fingers.liftAll())
        assertEquals(emptyList<AaTouch>(), fingers.liftAll())
    }

    @Test
    fun `two fingers go up one after the other`() {
        fingers.sent(AaTouch(listOf(first), 0, AaTouchAction.DOWN))
        fingers.sent(AaTouch(listOf(first, second), 1, AaTouchAction.POINTER_DOWN))
        assertEquals(
            listOf(AaTouch(listOf(first, second), 0, AaTouchAction.POINTER_UP), AaTouch(listOf(second), 0, AaTouchAction.UP)),
            fingers.liftAll(),
        )
    }

    @Test
    fun `a finger that went up already is not lifted again`() {
        fingers.sent(AaTouch(listOf(first), 0, AaTouchAction.DOWN))
        fingers.sent(AaTouch(listOf(first, second), 1, AaTouchAction.POINTER_DOWN))
        fingers.sent(AaTouch(listOf(first, second), 0, AaTouchAction.POINTER_UP))
        assertEquals(listOf(AaTouch(listOf(second), 0, AaTouchAction.UP)), fingers.liftAll())
    }
}
