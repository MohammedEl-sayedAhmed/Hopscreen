package io.github.mohammedelsayedahmed.hopscreen.video

import io.github.mohammedelsayedahmed.hopscreen.aa.AaTouchAction

/** One touch message for Android Auto: every finger that is down as x, y and id, the finger that changed, and an [AaTouchAction]. */
internal data class AaTouch(val pointers: List<Triple<Int, Int, Int>>, val actionIndex: Int, val action: Int)

/** Remembers which fingers are down for Android Auto. It has no message for a cancel, so [liftAll] ends each finger with its own up. */
internal class AaOpenFingers {
    private var open = emptyList<Triple<Int, Int, Int>>()

    fun sent(touch: AaTouch) {
        val up = touch.action == AaTouchAction.UP || touch.action == AaTouchAction.POINTER_UP
        open = if (up) touch.pointers.filterIndexed { i, _ -> i != touch.actionIndex } else touch.pointers
    }

    /** The messages that lift every open finger where it was last, one after the other. */
    fun liftAll(): List<AaTouch> {
        val ups = open.indices.map { i ->
            val left = open.drop(i)
            AaTouch(left, 0, if (left.size == 1) AaTouchAction.UP else AaTouchAction.POINTER_UP)
        }
        open = emptyList()
        return ups
    }
}
