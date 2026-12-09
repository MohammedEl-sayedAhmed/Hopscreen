package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watch of "Send location to the car" that each car session runs (#114): the listener is registered at
 * the start, a change of the setting reaches the car features, and the end removes the listener and then
 * stops the features.
 */
class LocationSettingWatchTest {

    private val prefs = FakeSharedPreferences(mapOf(AppSettings.KEY_SEND_LOCATION_TO_CAR to true))
    private val calls = mutableListOf<String>()
    private val watch = LocationSettingWatch(
        prefs = { prefs },
        settingChanged = { calls += "settingChanged" },
        stop = { calls += "stop listeners=${prefs.listeners.size}" },
    )

    @Test
    fun `the start registers one listener and nothing else`() {
        watch.start()
        assertEquals(1, prefs.listeners.size)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a change of the setting reaches the features, another setting does not`() {
        watch.start()
        prefs.edit().putBoolean(AppSettings.KEY_SEND_LOCATION_TO_CAR, false).apply()
        prefs.edit().putBoolean("some_other_setting", true).apply()
        assertEquals(listOf("settingChanged"), calls)
    }

    @Test
    fun `the end removes the listener, then stops the features`() {
        watch.start()
        watch.end()
        assertEquals(0, prefs.listeners.size)
        assertEquals(listOf("stop listeners=0"), calls)

        prefs.edit().putBoolean(AppSettings.KEY_SEND_LOCATION_TO_CAR, true).apply()
        assertEquals("a change after the end reaches nothing", listOf("stop listeners=0"), calls)
    }

    @Test
    fun `an end without a start still stops the features`() {
        watch.end()
        assertEquals(listOf("stop listeners=0"), calls)
    }
}
