package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.Screen
import org.junit.Assert.assertEquals
import org.junit.Test

class TapUnlockTest {

    @Test
    fun `seven quick taps open it and each tap says how many are left`() {
        val unlock = TapUnlock()
        assertEquals(listOf(6, 5, 4, 3, 2, 1, 0), (0 until 7).map { unlock.tap(it * 300L) })
    }

    @Test
    fun `a pause starts the count again`() {
        val unlock = TapUnlock()
        repeat(5) { unlock.tap(it * 300L) }
        // 5 s of nothing, then a new first tap.
        assertEquals(6, unlock.tap(6_200))
    }

    @Test
    fun `the count starts again after it opened`() {
        val unlock = TapUnlock()
        repeat(7) { unlock.tap(it * 100L) }
        assertEquals(6, unlock.tap(800))
    }

    @Test
    fun `the first taps stay silent`() {
        assertEquals(3, TapUnlock.HINT_FROM)
    }

    @Test
    fun `Back from an Advanced screen goes up one level`() {
        val none = Screen.HOME
        for (sub in listOf(Screen.CAR_PICTURE, Screen.SOUND_MIC, Screen.UPDATES, Screen.DEVELOPER)) {
            assertEquals(sub.name, Screen.ADVANCED, backTarget(sub, false, none))
        }
        assertEquals(Screen.DEVELOPER, backTarget(Screen.CAR_TEST, false, none))
        assertEquals(Screen.SETTINGS, backTarget(Screen.ADVANCED, false, none))
        assertEquals(Screen.SETTINGS, backTarget(Screen.CAR_HOME, false, none))
        assertEquals(Screen.CAR_HOME, backTarget(Screen.CAR_WIDGET, false, none))
        assertEquals(Screen.HOME, backTarget(Screen.SETTINGS, false, none))
    }

    @Test
    fun `Back keeps the old paths of Help, About and Nearby cars`() {
        assertEquals(Screen.SETTINGS, backTarget(Screen.ABOUT, fromSettings = true, nearbyFrom = Screen.HOME))
        assertEquals(Screen.SETTINGS, backTarget(Screen.HELP, fromSettings = true, nearbyFrom = Screen.HOME))
        assertEquals(Screen.HOME, backTarget(Screen.ABOUT, fromSettings = false, nearbyFrom = Screen.HOME))
        assertEquals(Screen.SETUP, backTarget(Screen.NEARBY, fromSettings = false, nearbyFrom = Screen.SETUP))
    }
}
