package io.github.mohammedelsayedahmed.hopscreen.video

import android.view.MotionEvent
import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint
import io.github.mohammedelsayedahmed.hopscreen.video.CarTouchRouter.Routed
import io.github.mohammedelsayedahmed.hopscreen.video.CarTouchRouter.Target.LAYER
import io.github.mohammedelsayedahmed.hopscreen.video.CarTouchRouter.Target.VIDEO
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which finger goes to our own layer and which one to Android Auto (#241). The layer has a bar of 128 px at the left. */
class CarTouchRouterTest {
    private var barShows = true
    private val router = CarTouchRouter()

    private fun send(action: Int, vararg points: TouchPoint) =
        router.route(action, points.toList()) { barShows && it.x < 128f }

    private fun at(index: Int, action: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun bar(id: Int, y: Float = 100f) = TouchPoint(id, 60f, y)
    private fun map(id: Int, x: Float = 900f) = TouchPoint(id, x, 300f)

    @Test
    fun `one finger on the bar stays with the layer, also when it slides over the map`() {
        assertEquals(listOf(Routed(LAYER, MotionEvent.ACTION_DOWN, listOf(bar(0)))), send(MotionEvent.ACTION_DOWN, bar(0)))
        assertEquals(listOf(Routed(LAYER, MotionEvent.ACTION_MOVE, listOf(map(0)))), send(MotionEvent.ACTION_MOVE, map(0)))
        assertEquals(listOf(Routed(LAYER, MotionEvent.ACTION_UP, listOf(map(0)))), send(MotionEvent.ACTION_UP, map(0)))
    }

    @Test
    fun `two complete taps in a row are two touches with no cancel between them`() {
        repeat(2) {
            assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_DOWN, listOf(map(0)))), send(MotionEvent.ACTION_DOWN, map(0)))
            assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_UP, listOf(map(0)))), send(MotionEvent.ACTION_UP, map(0)))
        }
    }

    @Test
    fun `one finger on the map stays with Android Auto, also when it slides over the bar`() {
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_DOWN, listOf(map(0)))), send(MotionEvent.ACTION_DOWN, map(0)))
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_MOVE, listOf(bar(0)))), send(MotionEvent.ACTION_MOVE, bar(0)))
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_UP, listOf(bar(0)))), send(MotionEvent.ACTION_UP, bar(0)))
    }

    @Test
    fun `with nothing on the layer every touch goes to Android Auto`() {
        barShows = false
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_DOWN, listOf(bar(0)))), send(MotionEvent.ACTION_DOWN, bar(0)))
    }

    @Test
    fun `a pinch on the map reaches Android Auto unchanged`() {
        send(MotionEvent.ACTION_DOWN, map(0))
        val down = at(1, MotionEvent.ACTION_POINTER_DOWN)
        assertEquals(listOf(Routed(VIDEO, down, listOf(map(0), map(1)))), send(down, map(0), map(1)))
        assertEquals(
            listOf(Routed(VIDEO, MotionEvent.ACTION_MOVE, listOf(map(0, 700f), map(1, 1100f)))),
            send(MotionEvent.ACTION_MOVE, map(0, 700f), map(1, 1100f)),
        )
        val up = at(0, MotionEvent.ACTION_POINTER_UP)
        assertEquals(listOf(Routed(VIDEO, up, listOf(map(0), map(1)))), send(up, map(0), map(1)))
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_UP, listOf(map(1)))), send(MotionEvent.ACTION_UP, map(1)))
    }

    @Test
    fun `with one finger on the bar, a second one on the map is a touch of its own`() {
        send(MotionEvent.ACTION_DOWN, bar(0))
        assertEquals(
            listOf(Routed(VIDEO, MotionEvent.ACTION_DOWN, listOf(map(1)))),
            send(at(1, MotionEvent.ACTION_POINTER_DOWN), bar(0), map(1)),
        )
        assertEquals(
            listOf(
                Routed(LAYER, MotionEvent.ACTION_MOVE, listOf(bar(0, 120f))),
                Routed(VIDEO, MotionEvent.ACTION_MOVE, listOf(map(1, 950f))),
            ),
            send(MotionEvent.ACTION_MOVE, bar(0, 120f), map(1, 950f)),
        )
        // The finger on the bar goes up first. The map hears nothing of it.
        assertEquals(
            listOf(Routed(LAYER, MotionEvent.ACTION_UP, listOf(bar(0)))),
            send(at(0, MotionEvent.ACTION_POINTER_UP), bar(0), map(1)),
        )
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_UP, listOf(map(1)))), send(MotionEvent.ACTION_UP, map(1)))
    }

    @Test
    fun `a pinch with a third finger on the bar keeps its own finger numbers`() {
        send(MotionEvent.ACTION_DOWN, bar(0))
        send(at(1, MotionEvent.ACTION_POINTER_DOWN), bar(0), map(1))
        // Finger 2 is number 2 on the car screen, but number 1 of the fingers on the map.
        assertEquals(
            listOf(Routed(VIDEO, at(1, MotionEvent.ACTION_POINTER_DOWN), listOf(map(1), map(2)))),
            send(at(2, MotionEvent.ACTION_POINTER_DOWN), bar(0), map(1), map(2)),
        )
        assertEquals(
            listOf(Routed(VIDEO, at(0, MotionEvent.ACTION_POINTER_UP), listOf(map(1), map(2)))),
            send(at(1, MotionEvent.ACTION_POINTER_UP), bar(0), map(1), map(2)),
        )
    }

    @Test
    fun `a finger keeps its side when the layer comes or goes under it`() {
        barShows = false
        send(MotionEvent.ACTION_DOWN, bar(0))
        barShows = true
        assertEquals(listOf(Routed(VIDEO, MotionEvent.ACTION_UP, listOf(bar(0)))), send(MotionEvent.ACTION_UP, bar(0)))

        send(MotionEvent.ACTION_DOWN, bar(0))
        barShows = false
        assertEquals(listOf(Routed(LAYER, MotionEvent.ACTION_MOVE, listOf(bar(0)))), send(MotionEvent.ACTION_MOVE, bar(0)))
        assertEquals(listOf(Routed(LAYER, MotionEvent.ACTION_UP, listOf(bar(0)))), send(MotionEvent.ACTION_UP, bar(0)))
    }

    @Test
    fun `a finger that nobody saw going down goes nowhere`() {
        assertEquals(emptyList<Routed>(), send(MotionEvent.ACTION_MOVE, map(0)))
        assertEquals(emptyList<Routed>(), send(MotionEvent.ACTION_UP, map(0)))
        send(MotionEvent.ACTION_DOWN, map(0))
        router.forget()
        assertEquals(emptyList<Routed>(), send(MotionEvent.ACTION_MOVE, map(0)))
    }

    @Test
    fun `a new first finger ends a touch whose end the car never sent`() {
        send(MotionEvent.ACTION_DOWN, bar(0))
        assertEquals(
            listOf(
                Routed(LAYER, MotionEvent.ACTION_CANCEL, listOf(map(0))),
                Routed(VIDEO, MotionEvent.ACTION_DOWN, listOf(map(0))),
            ),
            send(MotionEvent.ACTION_DOWN, map(0)),
        )
    }

    @Test
    fun `cancel reaches both sides`() {
        send(MotionEvent.ACTION_DOWN, bar(0))
        send(at(1, MotionEvent.ACTION_POINTER_DOWN), bar(0), map(1))
        assertEquals(listOf(LAYER, VIDEO), send(MotionEvent.ACTION_CANCEL, bar(0), map(1)).map { it.target })
        assertEquals(emptyList<Routed>(), send(MotionEvent.ACTION_MOVE, bar(0), map(1)))
    }

    @Test
    fun `an index with no finger is dropped`() {
        assertEquals(emptyList<Routed>(), send(at(3, MotionEvent.ACTION_POINTER_DOWN), map(0)))
        assertEquals(emptyList<Routed>(), send(MotionEvent.ACTION_DOWN))
    }
}
