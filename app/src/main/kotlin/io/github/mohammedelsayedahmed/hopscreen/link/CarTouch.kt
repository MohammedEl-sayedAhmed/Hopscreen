package io.github.mohammedelsayedahmed.hopscreen.link

import android.view.MotionEvent
import java.nio.ByteBuffer

/** One finger on the car screen, in car screen pixels. [id] stays the same while the finger is down. */
data class TouchPoint(val id: Int, val x: Float, val y: Float)

/**
 * A touch from the car: a full Android action, pointer index included
 * (for example `ACTION_POINTER_DOWN` for the second finger), and every finger that is down.
 */
data class CarTouch(val action: Int, val points: List<TouchPoint>) {
    companion object {
        /** A one-finger touch, for car protocols that send one point per message. */
        fun single(action: Int, x: Int, y: Int) = CarTouch(action, listOf(TouchPoint(0, x.toFloat(), y.toFloat())))
    }
}

/**
 * Reads the QDLink JSON-mode touch message (`QdFrames.TYPE_TOUCH`):
 * int32 action, int8 finger count, then per finger:
 * int8 id, int8 finger action (1 down, 2 up, 3 move), float32 x, float32 y.
 *
 * The action int is an Android action with the pointer index in bits 8-15:
 * a QDriveLink car sent 0, 1, 2, 261 (second finger down), 262 and 6 (one finger up).
 */
object QdTouch {
    private const val HEADER = 5
    private const val FINGER = 10
    /** Android's limits: at most 16 fingers in one event, ids 0..31, each id once. */
    private const val MAX_FINGERS = 16
    private const val MAX_ID = 31

    /**
     * The touch in [p], or null when [p] is too short, its action cannot be read,
     * or Android would refuse it (too many fingers, an id out of range, an id twice).
     */
    fun parse(p: ByteArray): CarTouch? {
        if (p.size < HEADER + FINGER) return null
        val bb = ByteBuffer.wrap(p)
        val count = (p[4].toInt() and 0xFF).coerceAtLeast(1)
        if (count > MAX_FINGERS) return null
        val fingers = minOf(count, (p.size - HEADER) / FINGER)
        val points = (0 until fingers).map { i ->
            val o = HEADER + i * FINGER
            TouchPoint(p[o].toInt() and 0xFF, bb.getFloat(o + 2), bb.getFloat(o + 6))
        }
        if (points.any { it.id > MAX_ID } || points.distinctBy { it.id }.size != points.size) return null
        val fingerActions = (0 until fingers).map { p[HEADER + it * FINGER + 1].toInt() }
        val action = resolveAction(bb.getInt(0), fingerActions) ?: return null
        return CarTouch(action, points)
    }

    /**
     * One finger: the finger action wins, as before multi-touch, with the int as a fallback.
     * Several fingers: the int when it is a valid multi-finger action, else the finger actions.
     */
    internal fun resolveAction(raw: Int, fingerActions: List<Int>): Int? {
        if (fingerActions.size == 1) {
            return when (fingerActions[0]) {
                1 -> MotionEvent.ACTION_DOWN
                2 -> MotionEvent.ACTION_UP
                3 -> MotionEvent.ACTION_MOVE
                else -> raw.takeIf { it in 0..2 }
            }
        }
        val masked = raw and MotionEvent.ACTION_MASK
        val index = (raw and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val rawValid = when (masked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL -> index == 0
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> index < fingerActions.size
            else -> false
        }
        if (rawValid) return raw
        val down = fingerActions.indexOf(1)
        if (down >= 0) return pointerAction(MotionEvent.ACTION_POINTER_DOWN, down)
        val up = fingerActions.indexOf(2)
        if (up >= 0) return pointerAction(MotionEvent.ACTION_POINTER_UP, up)
        return MotionEvent.ACTION_MOVE
    }

    private fun pointerAction(masked: Int, index: Int) = masked or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
}
