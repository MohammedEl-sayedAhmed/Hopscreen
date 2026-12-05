package io.github.mohammedelsayedahmed.hopscreen.aa

import android.view.MotionEvent

/**
 * The `action` codes of an Android Auto touch message (`PointerAction`). They use the same numbers
 * as Android's masked `MotionEvent` actions. A pinch needs 5 and 6: with 0 and 1 for the second
 * finger, Android Auto sees a new one-finger touch and no pinch starts (#53, car test 2026-12-05).
 */
object AaTouchAction {
    /** The first finger goes down. */
    const val DOWN = 0

    /** The last finger goes up. */
    const val UP = 1

    /** One or more fingers move. */
    const val MOVED = 2

    /** One more finger goes down while a finger is already down. */
    const val POINTER_DOWN = 5

    /** One finger goes up while another finger stays down. */
    const val POINTER_UP = 6

    /** The code for [actionMasked], or null for an action that is not sent (cancel, hover, outside). */
    fun of(actionMasked: Int): Int? = when (actionMasked) {
        MotionEvent.ACTION_DOWN -> DOWN
        MotionEvent.ACTION_UP -> UP
        MotionEvent.ACTION_MOVE -> MOVED
        MotionEvent.ACTION_POINTER_DOWN -> POINTER_DOWN
        MotionEvent.ACTION_POINTER_UP -> POINTER_UP
        else -> null
    }

    /** A short name for the touch log. */
    fun name(code: Int): String = when (code) {
        DOWN -> "DOWN"
        UP -> "UP"
        MOVED -> "MOVED"
        POINTER_DOWN -> "POINTER_DOWN"
        POINTER_UP -> "POINTER_UP"
        else -> "code $code"
    }
}
