package io.github.mohammedelsayedahmed.hopscreen.settings

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.BuildIdentity
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaAudioRoute
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaFillMode
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaSize
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarOrientation
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.FitChoice
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.UiSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The stored values behind the Advanced screens (#44): removals, the merged Fit to screen choice, typed numbers. */
class AdvancedSettingsTest {

    private val removed = listOf("audio_sample_rate", "audio_stereo", "usb_role_override", "auto_reconnect_usb")

    @Test
    fun `the four settings nothing read are dropped once and other settings stay`() {
        val prefs = FakeSharedPreferences(
            mapOf(
                "audio_sample_rate" to "44100", "audio_stereo" to false, "usb_role_override" to "host", "auto_reconnect_usb" to false,
                "auto_save_crash_log" to true, "late_bluetooth_repair" to true,
                "video_frame_rate" to "60", "aa_picture_size" to "1080", "update_auto_check" to false,
            ),
        )
        AppSettings.dropRemovedSettings(prefs.context())
        assertEquals(setOf("video_frame_rate", "aa_picture_size", "update_auto_check"), prefs.all.keys)
        assertEquals("60", prefs.getString("video_frame_rate", null))
    }

    @Test
    fun `dropping removed settings twice changes nothing the second time`() {
        val prefs = FakeSharedPreferences(mapOf("audio_stereo" to true, "debug_overlay" to true))
        AppSettings.dropRemovedSettings(prefs.context())
        AppSettings.dropRemovedSettings(prefs.context())
        assertEquals(setOf("debug_overlay"), prefs.all.keys)
    }

    @Test
    fun `removed keys are found by name only`() {
        assertEquals(removed, AppSettings.removedKeysIn(removed.toSet() + "video_frame_rate"))
        assertEquals(emptyList<String>(), AppSettings.removedKeysIn(setOf("video_frame_rate", "aa_audio_route")))
    }

    @Test
    fun `no code reads a removed setting any more`() {
        val sources = File("src/main").walkTopDown().filter { it.isFile && it.extension in setOf("kt", "xml") }.toList()
        assertTrue("run from the app module", sources.isNotEmpty())
        val hits = sources.filter { it.name != "AppSettings.kt" }.flatMap { f ->
            val text = f.readText()
            removed.filter { it in text }.map { "${f.name}: $it" }
        }
        assertTrue("Removed settings still named: $hits", hits.isEmpty())
        // AppSettings names them once, in the list of keys to drop.
        val own = File("src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/settings/AppSettings.kt").readText()
        removed.forEach { assertEquals(it, 1, Regex("\"$it\"").findAll(own).count()) }
    }

    @Test
    fun `Fit to screen reads the two stored values as one choice`() {
        assertEquals(FitChoice.BEST, FitChoice.of(AaFillMode.FIT, autoCrop = true))
        assertEquals(FitChoice.WHOLE, FitChoice.of(AaFillMode.FIT, autoCrop = false))
        assertEquals(FitChoice.FILL, FitChoice.of(AaFillMode.FILL, autoCrop = true))
        // Fill ignores auto-crop, so both stored values of it are the same choice.
        assertEquals(FitChoice.FILL, FitChoice.of(AaFillMode.FILL, autoCrop = false))
    }

    @Test
    fun `old stored values give the choice the old screen showed`() {
        // The defaults of the old screen: fit with auto-crop on.
        assertEquals(FitChoice.BEST, AppSettings.fitChoice(FakeSharedPreferences().context()))
        val whole = FakeSharedPreferences(mapOf("aa_fill_mode" to "fit", "aa_auto_crop" to false))
        assertEquals(FitChoice.WHOLE, AppSettings.fitChoice(whole.context()))
        val fill = FakeSharedPreferences(mapOf("aa_fill_mode" to "fill", "aa_auto_crop" to true))
        assertEquals(FitChoice.FILL, AppSettings.fitChoice(fill.context()))
    }

    @Test
    fun `a Fit to screen choice writes the old keys, so no stored value moves`() {
        val prefs = FakeSharedPreferences(mapOf("aa_fill_mode" to "fit", "aa_auto_crop" to true))
        val context = prefs.context()
        AppSettings.setFitChoice(context, FitChoice.WHOLE)
        assertEquals("fit", prefs.getString("aa_fill_mode", null))
        assertFalse(prefs.getBoolean("aa_auto_crop", true))
        AppSettings.setFitChoice(context, FitChoice.FILL)
        assertEquals("fill", prefs.getString("aa_fill_mode", null))
        assertFalse("Fill leaves auto-crop as it was", prefs.getBoolean("aa_auto_crop", true))
        AppSettings.setFitChoice(context, FitChoice.BEST)
        assertEquals("fit", prefs.getString("aa_fill_mode", null))
        assertTrue(prefs.getBoolean("aa_auto_crop", false))
        assertEquals(FitChoice.BEST, AppSettings.fitChoice(context))
    }

    @Test
    fun `the stored text of every bar choice is the one the readers parse`() {
        assertEquals(listOf("auto", "720", "1080"), AaSize.values().map { it.stored })
        assertEquals(listOf("auto", "landscape", "portrait"), CarOrientation.values().map { it.stored })
        assertEquals(listOf("bt_preferred", "device_only", "phone_direct"), AaAudioRoute.values().map { it.stored })
        for (size in AaSize.values()) {
            assertEquals(size, AppSettings.aaSize(FakeSharedPreferences(mapOf("aa_picture_size" to size.stored)).context()))
        }
        for (shape in CarOrientation.values()) {
            assertEquals(shape, AppSettings.carOrientation(FakeSharedPreferences(mapOf("car_orientation" to shape.stored)).context()))
        }
        for (route in AaAudioRoute.values()) {
            assertEquals(route, AppSettings.aaAudioRoute(FakeSharedPreferences(mapOf("aa_audio_route" to route.stored)).context()))
        }
    }

    @Test
    fun `the 60 fps bar is on only for 60 or more`() {
        fun on(stored: String?) = AppSettings.frameRateIs60(FakeSharedPreferences(if (stored == null) emptyMap() else mapOf("video_frame_rate" to stored)).context())
        assertTrue(on("60"))
        assertFalse(on("30"))
        // An old value of 24 fps already ran as 30, and the bar shows it as 30.
        assertFalse(on("24"))
        assertFalse(on(null))
    }

    @Test
    fun `a typed number is kept, moved into its range, or refused`() {
        assertEquals(213, AppSettings.parseNumber("213", 80..640))
        assertEquals(213, AppSettings.parseNumber(" 213 ", 80..640))
        assertEquals(80, AppSettings.parseNumber("5", 80..640))
        assertEquals(640, AppSettings.parseNumber("9999", 80..640))
        assertNull(AppSettings.parseNumber("", 80..640))
        assertNull(AppSettings.parseNumber("abc", 80..640))
        assertNull(AppSettings.parseNumber("12.5", 80..640))
    }

    @Test
    fun `each size follows the short side of the visible picture`() {
        assertEquals(listOf(177, 213, 256), UiSize.values().map { AppSettings.autoVideoDpi(1760, 720, it) })
        assertEquals(listOf(265, 319, 384), UiSize.values().map { AppSettings.autoVideoDpi(1920, 1080, it) })
        assertEquals(80, AppSettings.autoVideoDpi(800, 100, UiSize.MEDIUM))
        assertEquals(640, AppSettings.autoVideoDpi(3840, 2160, UiSize.LARGE))
    }

    @Test
    fun `the size is small until another one is chosen, and an unknown value reads as small`() {
        assertEquals(UiSize.SMALL, AppSettings.uiSize(FakeSharedPreferences().context()))
        assertEquals(UiSize.SMALL, AppSettings.uiSize(FakeSharedPreferences(mapOf("aa_ui_size" to "huge")).context()))
        assertEquals(listOf("small", "medium", "large"), UiSize.values().map { it.stored })
        for (size in UiSize.values()) {
            assertEquals(size, AppSettings.uiSize(FakeSharedPreferences(mapOf("aa_ui_size" to size.stored)).context()))
        }
    }

    @Test
    fun `a number typed before the sizes came stays in use, and a chosen size keeps it stored`() {
        val prefs = FakeSharedPreferences(mapOf("video_dpi_auto" to false, "video_dpi_manual" to "200"))
        val context = prefs.context()
        assertEquals(200, AppSettings.videoDpi(context, 1760, 720))
        assertEquals("number", AppSettings.sizeName(context))
        AppSettings.setUiSize(context, UiSize.MEDIUM)
        assertEquals(213, AppSettings.videoDpi(context, 1760, 720))
        assertEquals("medium", AppSettings.sizeName(context))
        assertEquals("200", prefs.getString("video_dpi_manual", null))
    }

    @Test
    fun `Number starts from the density in use, and a number typed before stays`() {
        val fresh = FakeSharedPreferences()
        AppSettings.useDpiNumber(fresh.context(), densityNow = 177)
        assertFalse(AppSettings.videoDpiAuto(fresh.context()))
        assertEquals(177, AppSettings.videoDpi(fresh.context(), 1760, 720))
        val typed = FakeSharedPreferences(mapOf("video_dpi_manual" to "200"))
        AppSettings.useDpiNumber(typed.context(), densityNow = 177)
        assertEquals(200, AppSettings.videoDpi(typed.context(), 1760, 720))
    }

    @Test
    fun `a second tap on Number keeps a typed 160`() {
        val prefs = FakeSharedPreferences(mapOf("video_dpi_auto" to false, "video_dpi_manual" to "160"))
        AppSettings.useDpiNumber(prefs.context(), densityNow = 177)
        assertEquals(160, AppSettings.videoDpi(prefs.context(), 1760, 720))
    }

    @Test
    fun `Developer tools stay hidden until they are opened, and then stay open`() {
        val prefs = FakeSharedPreferences()
        val context = prefs.context()
        assertFalse(AppSettings.developerToolsUnlocked(context))
        AppSettings.setDeveloperToolsUnlocked(context)
        assertTrue(AppSettings.developerToolsUnlocked(context))
    }

    @Test
    fun `a change to a picture setting reconnects Android Auto, a change to sound or logging does not`() {
        val reconnect = listOf(
            "aa_picture_size", "aa_fill_mode", "aa_auto_crop", "video_dpi_auto", "video_dpi_manual", "aa_ui_size", "car_orientation",
            "video_resolution_mode", "video_resolution_custom_width", "video_resolution_custom_height", "video_frame_rate",
            "aa_test_buttons",
        )
        reconnect.forEach { assertTrue(it, it in AppSettings.VIDEO_SETTING_KEYS) }
        listOf("aa_audio_route", "debug_overlay", "debug_verbose_logging", "update_auto_check").forEach {
            assertFalse(it, it in AppSettings.VIDEO_SETTING_KEYS)
        }
    }

    @Test
    fun `a car profile keeps the size, the picture quality and the fit choice`() {
        assertTrue("aa_picture_size" in CarProfiles.PROFILE_KEYS)
        assertTrue("aa_ui_size" in CarProfiles.PROFILE_KEYS)
        assertTrue("aa_fill_mode" in CarProfiles.PROFILE_KEYS)
        assertTrue("aa_auto_crop" in CarProfiles.PROFILE_KEYS)
        removed.forEach { assertFalse(it in CarProfiles.PROFILE_KEYS) }
    }

    @Test
    fun `the wait for Bluetooth is on in a preview and off in a release, and a stored choice wins`() {
        val none = FakeSharedPreferences().context()
        assertTrue(AppSettings.waitForBluetooth(none, default = true))
        assertFalse(AppSettings.waitForBluetooth(none, default = false))
        // With no stored choice, the default is what the running build is.
        assertEquals(BuildIdentity.current.isPreview, AppSettings.waitForBluetooth(none))

        val off = FakeSharedPreferences(mapOf(AppSettings.KEY_WAIT_FOR_BLUETOOTH to false)).context()
        assertFalse(AppSettings.waitForBluetooth(off, default = true))
        val on = FakeSharedPreferences(mapOf(AppSettings.KEY_WAIT_FOR_BLUETOOTH to true)).context()
        assertTrue(AppSettings.waitForBluetooth(on, default = false))
    }

    @Test
    fun `a stored choice of the old music repair does not carry over`() {
        for (old in listOf(true, false)) {
            val context = FakeSharedPreferences(mapOf("late_bluetooth_repair" to old)).context()
            assertEquals(!old, AppSettings.waitForBluetooth(context, default = !old))
        }
    }

    @Test
    fun `turning the wait off and on again forgets the refusal and the missed waits, and keeps the outputs`() {
        val context = FakeSharedPreferences().context()
        val memory = AppSettings.bluetoothWaitMemory(context)
        memory.hadOutputs = true
        memory.missedWaits = 3
        memory.refused = true

        AppSettings.setWaitForBluetooth(context, false)
        assertFalse(AppSettings.waitForBluetooth(context, default = true))
        assertEquals("off alone forgets nothing", listOf(true, 3, true), listOf(memory.hadOutputs, memory.missedWaits, memory.refused))
        AppSettings.setWaitForBluetooth(context, true)
        assertTrue(AppSettings.waitForBluetooth(context, default = false))
        assertEquals(listOf(true, 0, false), listOf(memory.hadOutputs, memory.missedWaits, memory.refused))
    }

    @Test
    fun `the phone keeps what the wait for Bluetooth learned`() {
        val context = FakeSharedPreferences().context()
        AppSettings.bluetoothWaitMemory(context).let {
            assertEquals(listOf(false, 0, false), listOf(it.hadOutputs, it.missedWaits, it.refused))
            it.hadOutputs = true
            it.missedWaits = 2
            it.refused = true
        }
        AppSettings.bluetoothWaitMemory(context).let { assertEquals(listOf(true, 2, true), listOf(it.hadOutputs, it.missedWaits, it.refused)) }
    }
}
