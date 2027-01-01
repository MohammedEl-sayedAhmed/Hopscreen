package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogTest {

    @Test
    fun `the method and the Asr rule of the prayer times stay out of the log`() {
        assertFalse(SettingsLog.logged("car_home_prayer_method"))
        assertFalse(SettingsLog.logged("car_home_prayer_asr"))
        assertTrue(SettingsLog.logged("car_home_prayer"))
        assertTrue(SettingsLog.logged("video_frame_rate"))
    }

    @Test
    fun `what a trip costs stays out of the log`() {
        assertFalse(SettingsLog.logged("car_home_fuel_use"))
        assertFalse(SettingsLog.logged("car_home_fuel_price"))
        assertFalse(SettingsLog.logged("car_home_currency"))
    }

    @Test
    fun `a change shows the old and the new value`() {
        assertEquals("video_frame_rate: \"60\" -> \"30\"", SettingsLog.describe("video_frame_rate", "60", "30"))
        assertEquals("debug_overlay: false -> true", SettingsLog.describe("debug_overlay", false, true))
    }

    @Test
    fun `a new and a removed setting are named so`() {
        assertEquals("aa_picture_size = \"auto\" (set)", SettingsLog.describe("aa_picture_size", null, "auto"))
        assertEquals("video_downscale_720p removed (was true)", SettingsLog.describe("video_downscale_720p", true, null))
    }

    @Test
    fun `sets are sorted and long values are cut`() {
        assertEquals("s = [a, b, c] (set)", SettingsLog.describe("s", null, setOf("c", "a", "b")))
        val long = "x".repeat(300)
        assertEquals("k = \"${"x".repeat(199)}…(302 chars) (set)", SettingsLog.describe("k", null, long))
    }

    @Test
    fun `a set source wins and is restored after the block`() {
        ActivityLog.withSettingSource("car profile") {
            assertEquals("car profile", ActivityLog.settingSource())
            ActivityLog.withSettingSource("one-time move") { assertEquals("one-time move", ActivityLog.settingSource()) }
            assertEquals("car profile", ActivityLog.settingSource())
        }
    }
}
