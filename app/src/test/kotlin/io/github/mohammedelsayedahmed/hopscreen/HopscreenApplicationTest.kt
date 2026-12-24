package io.github.mohammedelsayedahmed.hopscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class HopscreenApplicationTest {

    @Test
    fun theFrontListenersKnowATimedTryFromAScreenInFront() {
        val triggers = mutableListOf<String>()
        val listener: () -> Unit = { triggers += HopscreenApplication.frontTrigger }
        HopscreenApplication.addFrontListener(listener)
        HopscreenApplication.screenShows("timed try")
        HopscreenApplication.screenShows()
        HopscreenApplication.removeFrontListener(listener)
        assertEquals(listOf("timed try", "app screen in front"), triggers)
    }
}
