package io.github.mohammedelsayedahmed.hopscreen.video

import android.view.MotionEvent
import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint

/**
 * Shares the fingers on the car screen between our own layer and Android Auto's video (#241). The place where a
 * finger goes down decides, and the finger stays on that side until it goes up. So a finger that starts on
 * our layer never becomes a touch on the map, and a second finger can use the map meanwhile.
 *
 * Each side gets a complete touch of its own, as if the other fingers were not there. Android's own
 * views cannot do this here: the layer covers the whole screen, so it would also get the second finger.
 */
internal class CarTouchRouter {
    enum class Target { LAYER, VIDEO }

    /** A touch for one side: a full Android action, and the fingers of that side. */
    data class Routed(val target: Target, val action: Int, val points: List<TouchPoint>)

    /** The side of each finger that is down, by its id. */
    private val sides = mutableMapOf<Int, Target>()

    /** Splits one car touch. [onLayer] tells if our layer shows something under a finger. */
    fun route(action: Int, points: List<TouchPoint>, onLayer: (TouchPoint) -> Boolean): List<Routed> {
        val finger = points.getOrNull((action and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            ?: return emptyList()
        return when (action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> cancelAll(points) + down(finger, points, onLayer)
            MotionEvent.ACTION_POINTER_DOWN -> down(finger, points, onLayer)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(finger, points)
            MotionEvent.ACTION_MOVE -> Target.entries.mapNotNull { side ->
                val mine = points.of(side)
                if (mine.isEmpty()) null else Routed(side, MotionEvent.ACTION_MOVE, mine)
            }
            MotionEvent.ACTION_CANCEL -> cancelAll(points)
            else -> emptyList()
        }
    }

    /** For a new window: it saw no finger going down, so it must not get the rest of a touch. */
    fun forget() = sides.clear()

    private fun down(finger: TouchPoint, points: List<TouchPoint>, onLayer: (TouchPoint) -> Boolean): List<Routed> {
        val side = if (onLayer(finger)) Target.LAYER else Target.VIDEO
        sides[finger.id] = side
        return listOf(change(side, finger, points, only = MotionEvent.ACTION_DOWN, oneOfMore = MotionEvent.ACTION_POINTER_DOWN))
    }

    private fun up(finger: TouchPoint, points: List<TouchPoint>): List<Routed> {
        val side = sides[finger.id] ?: return emptyList()
        val touch = change(side, finger, points, only = MotionEvent.ACTION_UP, oneOfMore = MotionEvent.ACTION_POINTER_UP)
        sides.remove(finger.id)
        return listOf(touch)
    }

    /** The action for one finger that goes down or up. Its index counts only the fingers of its own side. */
    private fun change(side: Target, finger: TouchPoint, points: List<TouchPoint>, only: Int, oneOfMore: Int): Routed {
        val mine = points.of(side)
        val action = if (mine.size == 1) only else oneOfMore or (mine.indexOf(finger) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        return Routed(side, action, mine)
    }

    /** Ends every open touch. Where the fingers are does not matter for a cancel. */
    private fun cancelAll(points: List<TouchPoint>): List<Routed> {
        val open = Target.entries.filter { it in sides.values }
        sides.clear()
        return open.map { Routed(it, MotionEvent.ACTION_CANCEL, points) }
    }

    private fun List<TouchPoint>.of(side: Target) = filter { sides[it.id] == side }
}
