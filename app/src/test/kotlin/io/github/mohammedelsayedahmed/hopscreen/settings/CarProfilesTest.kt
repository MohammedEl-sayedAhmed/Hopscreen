package io.github.mohammedelsayedahmed.hopscreen.settings

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaAudioRoute
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaFillMode
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaSize
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarOrientation
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.ResolutionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Car profiles against settings that have no stored value. A screen stores a value only when the
 * user changes it, so a new install has none (#44).
 */
class CarProfilesTest {

    /** Saves a profile from [prefs] and loads it back into the same preferences, like the two buttons do. */
    private fun saveThenLoad(prefs: FakeSharedPreferences, change: () -> Unit) {
        val saved = CarProfiles.snapshotValues(prefs)
        change()
        val editor = prefs.edit()
        CarProfiles.restoreValues(saved, editor)
        editor.apply()
    }

    @Test
    fun `a profile saved on a new install holds a value for every profile key`() {
        val saved = CarProfiles.snapshotValues(FakeSharedPreferences())
        assertEquals(CarProfiles.PROFILE_KEYS.toSet(), saved.keys)
    }

    @Test
    fun `loading a profile saved on a new install brings the defaults back`() {
        val prefs = FakeSharedPreferences()
        val context = prefs.context()
        saveThenLoad(prefs) {
            AppSettings.setFitChoice(context, AppSettings.FitChoice.FILL)
            AppSettings.putString(context, "video_dpi_manual", "240")
            AppSettings.putString(context, "aa_ui_size", "large")
            AppSettings.putBoolean(context, "video_dpi_auto", false)
            AppSettings.putString(context, "aa_picture_size", "1080")
            AppSettings.putString(context, "aa_audio_route", "device_only")
            AppSettings.putString(context, "car_orientation", "portrait")
            assertEquals(AaFillMode.FILL, AppSettings.aaFillMode(context))
        }
        assertEquals(AaFillMode.FIT, AppSettings.aaFillMode(context))
        assertEquals(AppSettings.FitChoice.BEST, AppSettings.fitChoice(context))
        assertTrue(AppSettings.videoDpiAuto(context))
        assertEquals(AppSettings.UiSize.SMALL, AppSettings.uiSize(context))
        assertEquals(160, AppSettings.manualVideoDpi(context))
        assertEquals(AaSize.AUTO, AppSettings.aaSize(context))
        assertEquals(AaAudioRoute.PHONE_DIRECT, AppSettings.aaAudioRoute(context))
        assertEquals(CarOrientation.AUTO, AppSettings.carOrientation(context))
        assertEquals(ResolutionMode.AUTO, AppSettings.resolutionMode(context))
        assertEquals(30, AppSettings.frameRate(context))
        assertEquals(6000, AppSettings.videoBitrateKbps(context))
    }

    @Test
    fun `the saved defaults are the values the readers use when nothing is stored`() {
        val prefs = FakeSharedPreferences()
        val context = prefs.context()
        // Writing the defaults changes nothing that the readers return.
        val before = listOf(
            AppSettings.aaFillMode(context), AppSettings.aaAutoCrop(context), AppSettings.aaSize(context),
            AppSettings.videoDpiAuto(context), AppSettings.uiSize(context), AppSettings.manualVideoDpi(context), AppSettings.aaAudioRoute(context),
            AppSettings.carOrientation(context), AppSettings.resolutionMode(context), AppSettings.frameRate(context),
            AppSettings.videoBitrateKbps(context), AppSettings.customResolution(context),
        )
        val editor = prefs.edit()
        CarProfiles.restoreValues(CarProfiles.snapshotValues(prefs), editor)
        editor.apply()
        val after = listOf(
            AppSettings.aaFillMode(context), AppSettings.aaAutoCrop(context), AppSettings.aaSize(context),
            AppSettings.videoDpiAuto(context), AppSettings.uiSize(context), AppSettings.manualVideoDpi(context), AppSettings.aaAudioRoute(context),
            AppSettings.carOrientation(context), AppSettings.resolutionMode(context), AppSettings.frameRate(context),
            AppSettings.videoBitrateKbps(context), AppSettings.customResolution(context),
        )
        assertEquals(before, after)
    }

    @Test
    fun `a profile keeps a stored value over the default`() {
        val prefs = FakeSharedPreferences(mapOf("aa_fill_mode" to "fill", "video_dpi_auto" to false, "video_dpi_manual" to "200"))
        val saved = CarProfiles.snapshotValues(prefs)
        assertEquals("fill", saved["aa_fill_mode"])
        assertEquals(false, saved["video_dpi_auto"])
        assertEquals("200", saved["video_dpi_manual"])
        assertEquals("phone_direct", saved["aa_audio_route"])
    }

    @Test
    fun `a profile saved by the old version with keys missing loads and leaves the other values`() {
        val prefs = FakeSharedPreferences(mapOf("aa_fill_mode" to "fill", "aa_picture_size" to "1080", "video_dpi_manual" to "200"))
        val oldProfile = mapOf<String, Any>("video_dpi_auto" to false, "video_dpi_manual" to "240", "car_orientation" to "landscape")
        val editor = prefs.edit()
        CarProfiles.restoreValues(oldProfile, editor)
        editor.apply()
        assertEquals("240", prefs.getString("video_dpi_manual", null))
        assertEquals(false, prefs.getBoolean("video_dpi_auto", true))
        assertEquals("landscape", prefs.getString("car_orientation", null))
        assertEquals("fill", prefs.getString("aa_fill_mode", null))
        assertEquals("1080", prefs.getString("aa_picture_size", null))
    }

    @Test
    fun `a profile from before the sizes loads as small, a newer one brings its own size`() {
        val prefs = FakeSharedPreferences(mapOf("aa_ui_size" to "large"))
        fun load(profile: Map<String, Any>) = prefs.edit().also { CarProfiles.restoreValues(profile, it) }.apply()
        load(mapOf("video_dpi_auto" to true))
        assertEquals("small", prefs.getString("aa_ui_size", null))
        load(mapOf("video_dpi_auto" to true, "aa_ui_size" to "medium"))
        assertEquals("medium", prefs.getString("aa_ui_size", null))
    }

    @Test
    fun `after a profile with no typed number, Number starts from the density in use`() {
        val prefs = FakeSharedPreferences()
        saveThenLoad(prefs) {}
        assertEquals("the profile stores the default", "160", prefs.getString("video_dpi_manual", null))
        AppSettings.useDpiNumber(prefs.context(), densityNow = 265)
        assertEquals(265, AppSettings.videoDpi(prefs.context(), 1920, 1080))
    }

    @Test
    fun `an empty profile loads and changes nothing`() {
        val prefs = FakeSharedPreferences(mapOf("aa_fill_mode" to "fill"))
        val editor = prefs.edit()
        CarProfiles.restoreValues(emptyMap(), editor)
        editor.apply()
        assertEquals(setOf("aa_fill_mode"), prefs.all.keys)
    }
}
