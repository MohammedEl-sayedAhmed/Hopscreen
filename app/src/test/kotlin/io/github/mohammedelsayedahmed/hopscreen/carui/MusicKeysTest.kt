package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicKeysTest {

    private var clock = 1000L
    private val events = mutableListOf<MusicKeyEvent>()
    private val sent get() = events.map { it.keyCode to it.down }

    /** The clock goes on with each look at it, as between the press and the release on a slow phone. */
    private val keys = MusicKeys({ clock++ }) { events += it }

    @Test
    fun `each button is one press and one release of its own media key`() {
        // The numbers of Android: MEDIA_PREVIOUS 88, MEDIA_PLAY_PAUSE 85, MEDIA_NEXT 87.
        keys.previous()
        assertEquals(listOf(88 to true, 88 to false), sent)
        events.clear()
        keys.playOrPause()
        assertEquals(listOf(85 to true, 85 to false), sent)
        events.clear()
        keys.next()
        assertEquals(listOf(87 to true, 87 to false), sent)
    }

    @Test
    fun `the release carries the time of its own press`() {
        keys.playOrPause()
        keys.playOrPause()
        assertEquals(
            listOf(
                MusicKeyEvent(85, down = true, downAt = 1000, at = 1000),
                MusicKeyEvent(85, down = false, downAt = 1000, at = 1001),
                MusicKeyEvent(85, down = true, downAt = 1002, at = 1002),
                MusicKeyEvent(85, down = false, downAt = 1002, at = 1003),
            ),
            events,
        )
    }
}
