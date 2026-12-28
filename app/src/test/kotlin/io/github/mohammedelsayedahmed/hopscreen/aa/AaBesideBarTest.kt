package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.Context
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.mohammedelsayedahmed.hopscreen.link.CaptureConfig
import io.github.mohammedelsayedahmed.hopscreen.link.CarScreenInfo
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.UiSize
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

/** What Android Auto is asked for while our own bar stands beside it (#253): the area, the density and the keys. */
class AaBesideBarTest {

    private val fields = listOf("width", "height", "pictureWidth", "pictureHeight", "isPortrait")
        .map { CarScreenInfo::class.java.getDeclaredField(it).apply { isAccessible = true } }
    private val saved = fields.map { it.get(CarScreenInfo) }
    private val newScreen = AppSettings.KEY_NEW_CAR_SCREEN to true

    @Before fun noCar() = fields.dropLast(1).forEach { it.set(CarScreenInfo, 0) }
    @After fun restoreCar() = fields.zip(saved).forEach { (field, value) -> field.set(CarScreenInfo, value) }

    private fun context(vararg stored: Pair<String, Any>): Context {
        val context = FakeSharedPreferences(mapOf(*stored)).context()
        val resources = Mockito.mock(Resources::class.java)
        Mockito.`when`(resources.displayMetrics).thenReturn(DisplayMetrics().apply { widthPixels = 1080; heightPixels = 2400; densityDpi = 420 })
        Mockito.`when`(context.resources).thenReturn(resources)
        return context
    }

    /** What a CarbitLink car of this size gets. */
    private fun config(width: Int, height: Int, vararg stored: Pair<String, Any>): AaServiceDiscovery.Config {
        val drawn = CaptureConfig(width, height, 30, 1, 0, 0, 0, 0)
        CarScreenInfo.update(width, height, drawn.encodeWidth, drawn.encodeHeight)
        return AaServiceDiscovery.configFromSettings(context(*stored))
    }

    /** video, area of Android Auto, density, dp */
    private fun describe(c: AaServiceDiscovery.Config) =
        "${c.resolution.width}x${c.resolution.height} ${c.touchWidth}x${c.touchHeight} ${c.density} ${c.uiWidthDp}x${c.uiHeightDp}"

    @Test
    fun `the area of each size on a wide screen`() {
        fun size(name: String) = describe(config(1760, 720, newScreen, "aa_ui_size" to name))
        assertEquals("1920x1080 1690x680 177 1528x615", size("small"))
        assertEquals("1920x1080 1708x680 213 1283x511", size("medium"))
        // 256 without our bar. The area is lower than the screen, and it keeps the 450 dp of AgDR-0027 (AgDR-0031).
        assertEquals("1920x1080 1722x680 241 1143x451", size("large"))
    }

    @Test
    fun `no size gives Android Auto less than 450 dp of height beside our bar`() {
        val cars = listOf(1760 to 720, 1920 to 720, 1920 to 1080, 1280 to 720, 1024 to 600, 2560 to 720, 800 to 480, 480 to 272)
        for ((width, height) in cars) for (size in UiSize.entries) for (quality in listOf("auto", "720", "1080")) {
            val c = config(width, height, newScreen, "aa_ui_size" to size.stored, "aa_picture_size" to quality)
            val name = "$size $quality on ${width}x$height"
            assertNotNull(name, c.area)
            // The exact size: the rounded one can hide 449.6.
            val heightDp = c.touchHeight * 160f / c.density
            assertTrue("$name gives $heightDp dp", heightDp >= 450f)
            // The reported limit has a width too.
            val widthDp = c.touchWidth * 160f / c.density
            assertTrue("$name gives $widthDp dp of width", widthDp >= 748f)
        }
    }

    @Test
    fun `the area follows the picture that Hopscreen draws, not the size that the car reports`() {
        // CarbitLink draws 1024 x 592 on a screen of 1024 x 600.
        val area = config(1024, 600, newScreen).area!!
        assertEquals(1024 to 592, area.screenWidth to area.screenHeight)
        assertEquals(1f, area.scale, 0f)
    }

    @Test
    fun `Fill and no crop change nothing beside our bar`() {
        val plain = config(1760, 720, newScreen)
        assertNotNull(plain.area)
        assertEquals(plain, config(1760, 720, newScreen, "aa_fill_mode" to "fill"))
        assertEquals(plain, config(1760, 720, newScreen, "aa_auto_crop" to false))
    }

    @Test
    fun `a typed number stays the density`() {
        // Also above 241: the driver typed it, and without our bar nothing stops it either.
        for (typed in listOf(200, 300)) {
            assertEquals(typed, config(1760, 720, newScreen, "video_dpi_auto" to false, "video_dpi_manual" to "$typed").density)
        }
    }

    @Test
    fun `a change from a size to a number keeps the picture until the driver types`() {
        val cars = listOf(1760 to 720, 1920 to 720, 2560 to 720, 1280 to 720, 1024 to 600, 800 to 480)
        // Our bar, Android Auto's own bar on the new screen, and the old screen.
        val screens = listOf(listOf(newScreen), listOf(newScreen, AppSettings.KEY_AA_OWN_BAR to true), listOf())
        for ((width, height) in cars) for (size in UiSize.entries) for (quality in listOf("auto", "720", "1080")) for (screen in screens) {
            val stored = (screen + listOf("aa_ui_size" to size.stored, "aa_picture_size" to quality)).toTypedArray()
            val before = config(width, height, *stored)
            val number = arrayOf<Pair<String, Any>>("video_dpi_auto" to false, "video_dpi_manual" to "${before.numberNow}")
            assertEquals("$size $quality on ${width}x$height, $screen", before, config(width, height, *stored, *number))
        }
    }

    @Test
    fun `without our bar the picture is the same as before`() {
        for ((width, height) in listOf(1760 to 720, 1280 to 720, 1024 to 600, 800 to 480, 1080 to 1920)) {
            for (fill in listOf("fit", "fill")) {
                val old = config(width, height, "aa_fill_mode" to fill)
                assertNull(old.area)
                val ownBar = config(width, height, newScreen, AppSettings.KEY_AA_OWN_BAR to true, "aa_fill_mode" to fill)
                assertEquals("$width x $height $fill", old, ownBar.copy(newScreen = false))
                // The switch for Android Auto's own bar means nothing on the old car screen.
                assertEquals(old, config(width, height, AppSettings.KEY_AA_OWN_BAR to true, "aa_fill_mode" to fill))
            }
        }
    }

    @Test
    fun `a screen without a layout, no car and the preview have no area`() {
        assertNull(config(1080, 1920, newScreen).area)
        noCar()
        assertNull(AaServiceDiscovery.configFromSettings(context(newScreen)).area)
        config(1760, 720, newScreen)
        val preview = AaServiceDiscovery.configFromSettings(context(newScreen), preview = true)
        assertNull(preview.area)
        assertEquals(AaKeys.SUPPORTED, preview.keycodes)
    }

    @Test
    fun `a link keeps the car screen that it started with`() {
        config(1760, 720)
        assertNotNull(AaServiceDiscovery.configFromSettings(context(), newScreen = true).area)
        assertNull(AaServiceDiscovery.configFromSettings(context(newScreen), newScreen = false).area)
    }

    // --- the keys ---

    @Test
    fun `the new car screen declares the key of every page and the voice key, also with Android Auto's own bar`() {
        for (c in listOf(config(1760, 720, newScreen), config(1760, 720, newScreen, AppSettings.KEY_AA_OWN_BAR to true))) {
            assertEquals(listOf(3, 5, 6, 84, 65537, 65538, 65540), c.keycodes)
            assertTrue(AaServiceDiscovery.describe(c).endsWith(", keys=3, 5, 6, 84, 65537, 65538, 65540"))
        }
        AaPage.entries.forEach { assertTrue(it.log, it.keycode in AaKeys.SUPPORTED_WITH_NEW_SCREEN) }
        assertEquals(listOf(84), config(1760, 720).keycodes)
        assertEquals(AaKeys.SUPPORTED_WITH_TEST_BUTTONS, config(1760, 720, newScreen, AppSettings.KEY_AA_TEST_BUTTONS to true).keycodes)
    }

    @Test
    fun `a page is one press and one release of its key`() {
        val sent = mutableListOf<Pair<Int, Boolean>>()
        val results = AaPage.entries.map { AaKeys.press(it.keycode) { code, down -> sent += code to down; true } }
        assertEquals(listOf(65538, 65537, 65540, 3).flatMap { listOf(it to true, it to false) }, sent)
        assertTrue(results.all { it == KeyResult.SENT })
        assertEquals(KeyResult.NO_SESSION, AaKeys.press(3, null))
        assertEquals(KeyResult.FAILED, AaKeys.press(3) { _, _ -> false })
    }

    @Test
    fun `Android Auto's own bar is hidden until the switch shows it`() {
        assertFalse(AppSettings.aaOwnBar(FakeSharedPreferences().context()))
        assertTrue(AppSettings.aaOwnBar(FakeSharedPreferences(mapOf(AppSettings.KEY_AA_OWN_BAR to true)).context()))
    }
}
