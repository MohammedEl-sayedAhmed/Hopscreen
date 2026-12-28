package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicKeysTest {

    private val sent = mutableListOf<Pair<Int, Boolean>>()
    private val keys = MusicKeys { keyCode, down -> sent += keyCode to down }

    @Test
    fun `each button is one press and one release of its own media key`() {
        // The numbers of Android: MEDIA_PREVIOUS 88, MEDIA_PLAY_PAUSE 85, MEDIA_NEXT 87.
        keys.previous()
        assertEquals(listOf(88 to true, 88 to false), sent)
        sent.clear()
        keys.playOrPause()
        assertEquals(listOf(85 to true, 85 to false), sent)
        sent.clear()
        keys.next()
        assertEquals(listOf(87 to true, 87 to false), sent)
    }
}
