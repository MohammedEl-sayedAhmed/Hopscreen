package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideContentTest {

    @Test
    fun `each state has its own title`() {
        assertEquals(
            listOf(R.string.car_waiting_title, R.string.car_starting, R.string.car_not_responding_title, R.string.car_closed_title),
            CarScreen.entries.map { GuideContent.of(it).title },
        )
    }

    @Test
    fun `waiting marks one row of the menu, and not responding marks stop and then start`() {
        assertEquals(listOf(R.string.menu_start_server), GuideContent.of(CarScreen.WAITING).menu)
        assertEquals(listOf(R.string.menu_stop_server, R.string.menu_start_server), GuideContent.of(CarScreen.NOT_RESPONDING).menu)
    }

    @Test
    fun `only starting moves, and only closed has a button`() {
        assertEquals(listOf(CarScreen.STARTING), CarScreen.entries.filter { GuideContent.of(it).movingLine })
        assertEquals(listOf(CarScreen.CLOSED), CarScreen.entries.filter { GuideContent.of(it).button })
        for (screen in listOf(CarScreen.STARTING, CarScreen.CLOSED)) assertEquals(emptyList<Int>(), GuideContent.of(screen).menu)
    }
}
