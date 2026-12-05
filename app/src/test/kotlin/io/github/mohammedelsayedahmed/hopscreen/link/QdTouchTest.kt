package io.github.mohammedelsayedahmed.hopscreen.link

import android.view.MotionEvent
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Messages shaped like the ones a QDriveLink car sent on 2026-12-04 (see #53). */
class QdTouchTest {
    private data class Finger(val id: Int, val action: Int, val x: Float, val y: Float)

    private fun message(raw: Int, count: Int, vararg fingers: Finger): ByteArray {
        val bb = ByteBuffer.allocate(5 + 10 * fingers.size)
        bb.putInt(raw).put(count.toByte())
        fingers.forEach { bb.put(it.id.toByte()).put(it.action.toByte()).putFloat(it.x).putFloat(it.y) }
        return bb.array()
    }

    @Test
    fun `one finger down, move and up keep working`() {
        val down = QdTouch.parse(message(0, 1, Finger(0, 1, 219.8f, 170.76f)))!!
        assertEquals(MotionEvent.ACTION_DOWN, down.action)
        assertEquals(listOf(TouchPoint(0, 219.8f, 170.76f)), down.points)
        assertEquals(MotionEvent.ACTION_MOVE, QdTouch.parse(message(2, 1, Finger(0, 3, 1f, 2f)))!!.action)
        assertEquals(MotionEvent.ACTION_UP, QdTouch.parse(message(1, 1, Finger(0, 2, 1f, 2f)))!!.action)
    }

    @Test
    fun `second finger down gives both fingers and pointer index 1`() {
        // raw 261 = ACTION_POINTER_DOWN with pointer index 1.
        val t = QdTouch.parse(message(261, 2, Finger(0, 3, 1323.2f, 226.7f), Finger(1, 1, 753.5f, 296.6f)))!!
        assertEquals(MotionEvent.ACTION_POINTER_DOWN, t.action and MotionEvent.ACTION_MASK)
        assertEquals(1, (t.action and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        assertEquals(listOf(TouchPoint(0, 1323.2f, 226.7f), TouchPoint(1, 753.5f, 296.6f)), t.points)
    }

    @Test
    fun `two fingers moving is one move with both points`() {
        val t = QdTouch.parse(message(2, 2, Finger(0, 3, 1308.2f, 225.7f), Finger(1, 3, 760f, 300f)))!!
        assertEquals(MotionEvent.ACTION_MOVE, t.action)
        assertEquals(2, t.points.size)
    }

    @Test
    fun `first finger up while the second stays down`() {
        // raw 6 = ACTION_POINTER_UP with pointer index 0.
        val t = QdTouch.parse(message(6, 2, Finger(0, 2, 1066f, 269f), Finger(1, 3, 800f, 300f)))!!
        assertEquals(MotionEvent.ACTION_POINTER_UP, t.action)
        assertEquals(listOf(0, 1), t.points.map { it.id })
    }

    @Test
    fun `the last finger can have id 1`() {
        val t = QdTouch.parse(message(1, 1, Finger(1, 2, 800f, 300f)))!!
        assertEquals(MotionEvent.ACTION_UP, t.action)
        assertEquals(1, t.points.single().id)
    }

    @Test
    fun `an unknown action int falls back to the finger actions`() {
        val t = QdTouch.parse(message(99, 2, Finger(0, 3, 1f, 1f), Finger(1, 1, 2f, 2f)))!!
        assertEquals(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), t.action)
    }

    @Test
    fun `a count of 2 with only one finger block is a one-finger touch`() {
        val t = QdTouch.parse(message(2, 2, Finger(0, 3, 5f, 6f)))!!
        assertEquals(MotionEvent.ACTION_MOVE, t.action)
        assertEquals(1, t.points.size)
    }

    @Test
    fun `messages Android would refuse are dropped`() {
        // More than 16 fingers.
        val many = (0 until 17).map { Finger(it, 3, 1f, 1f) }.toTypedArray()
        assertNull(QdTouch.parse(message(2, 17, *many)))
        // An id above 31.
        assertNull(QdTouch.parse(message(2, 2, Finger(0, 3, 1f, 1f), Finger(40, 3, 2f, 2f))))
        // The same id twice.
        assertNull(QdTouch.parse(message(2, 2, Finger(1, 3, 1f, 1f), Finger(1, 3, 2f, 2f))))
    }

    @Test
    fun `too short or unreadable messages are dropped`() {
        assertNull(QdTouch.parse(ByteArray(14)))
        assertNull(QdTouch.parse(message(7, 1, Finger(0, 9, 1f, 1f))))
    }
}
