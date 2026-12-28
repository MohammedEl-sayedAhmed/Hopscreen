package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.Context
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.mohammedelsayedahmed.hopscreen.link.CaptureConfig
import io.github.mohammedelsayedahmed.hopscreen.link.CarScreenInfo
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.UiSize
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import io.github.mohammedelsayedahmed.hopscreen.video.AaPictureGeometry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

/** What Android Auto is asked for on each kind of car screen (#234): the visible pixels, the density and the size in dp. */
class AaSizeOnCarTest {

    private val MEDIUM = "aa_ui_size" to "medium"
    private val saved = Triple(CarScreenInfo.width, CarScreenInfo.height, CarScreenInfo.isPortrait)

    @Before fun noCar() = car(0, 0, null)
    @After fun restoreCar() = car(saved.first, saved.second, saved.third)

    /** CarScreenInfo is shared by all tests and update() refuses 0x0, so the tests write its fields. */
    private fun car(width: Int, height: Int, portrait: Boolean?) {
        for ((name, value) in listOf("width" to width, "height" to height, "isPortrait" to portrait)) {
            CarScreenInfo::class.java.getDeclaredField(name).apply { isAccessible = true }.set(CarScreenInfo, value)
        }
    }

    private fun context(vararg stored: Pair<String, Any>, phone: DisplayMetrics = screen(1080, 2400, 420)): Context {
        val context = FakeSharedPreferences(mapOf(*stored)).context()
        val resources = Mockito.mock(Resources::class.java)
        Mockito.`when`(resources.displayMetrics).thenReturn(phone)
        Mockito.`when`(context.resources).thenReturn(resources)
        return context
    }

    private fun screen(width: Int, height: Int, dpi: Int) = DisplayMetrics().apply { widthPixels = width; heightPixels = height; densityDpi = dpi }

    private fun preview(width: Int, height: Int, dpi: Int, vararg stored: Pair<String, Any>) =
        AaServiceDiscovery.configFromSettings(context(*stored, phone = screen(width, height, dpi)), preview = true)

    private fun config(width: Int, height: Int, vararg stored: Pair<String, Any>): AaServiceDiscovery.Config {
        car(width, height, if (width == 0) null else height > width)
        return AaServiceDiscovery.configFromSettings(context(*stored))
    }

    /** video, visible pixels, density, dp */
    private fun describe(c: AaServiceDiscovery.Config) =
        "${c.resolution.width}x${c.resolution.height} ${c.touchWidth}x${c.touchHeight} ${c.density} ${c.uiWidthDp}x${c.uiHeightDp}"

    @Test
    fun `medium on each car screen`() {
        assertEquals("1920x1080 1760x720 213 1322x541", describe(config(1760, 720, MEDIUM)))
        assertEquals("1920x1080 1920x720 213 1442x541", describe(config(1920, 720, MEDIUM)))
        assertEquals("1280x720 1024x600 177 926x542", describe(config(1024, 600, MEDIUM)))
        // Wider than the video: only the shape is matched, and the picture is scaled up.
        assertEquals("1920x1080 1920x540 159 1932x543", describe(config(2560, 720, MEDIUM)))
        assertEquals("1080x1920 1080x1920 319 542x963", describe(config(1080, 1920, MEDIUM)))
    }

    @Test
    fun `medium changes nothing on 16 to 9 screens and with no car`() {
        for ((width, height, density) in listOf(Triple(1280, 720, 213), Triple(1920, 1080, 319), Triple(0, 0, 213))) {
            val c = config(width, height, MEDIUM)
            assertEquals("margins of ${width}x$height", 0 to 0, c.widthMargin to c.heightMargin)
            assertEquals("density of ${width}x$height", density, c.density)
        }
    }

    @Test
    fun `the margins of the 1760x720 screen leave its own pixels`() {
        val c = config(1760, 720)
        assertEquals(160 to 360, c.widthMargin to c.heightMargin)
    }

    @Test
    fun `small is the default on every car screen`() {
        assertEquals("1920x1080 1760x720 177 1591x651", describe(config(1760, 720)))
        assertEquals("1920x1080 1920x720 177 1736x651", describe(config(1920, 720)))
        assertEquals("1280x720 1280x720 177 1157x651", describe(config(1280, 720)))
        assertEquals("1920x1080 1920x1080 265 1159x652", describe(config(1920, 1080)))
        assertEquals("1080x1920 1080x1920 265 652x1159", describe(config(1080, 1920)))
        for ((width, height) in listOf(1760 to 720, 1024 to 600, 2560 to 720, 0 to 0)) {
            assertEquals(config(width, height, "aa_ui_size" to "small"), config(width, height))
        }
    }

    @Test
    fun `large on a wide screen`() {
        assertEquals("1920x1080 1760x720 256 1100x450", describe(config(1760, 720, "aa_ui_size" to "large")))
        assertEquals("1920x1080 1920x1080 384 800x450", describe(config(1920, 1080, "aa_ui_size" to "large")))
    }

    @Test
    fun `no size gives Android Auto a short side under 450 dp`() {
        val cars = listOf(1760 to 720, 1920 to 720, 1920 to 1080, 1280 to 720, 1024 to 600, 2560 to 720, 1080 to 1920, 800 to 480, 480 to 272, 0 to 0)
        for ((width, height) in cars) for (size in UiSize.values()) for (quality in listOf("auto", "720", "1080")) {
            val c = config(width, height, "aa_ui_size" to size.stored, "aa_picture_size" to quality)
            // The exact size: the rounded one can hide 449.6.
            val shortDp = minOf(c.touchWidth, c.touchHeight) * 160f / c.density
            assertTrue("$size $quality on ${width}x$height gives $shortDp dp", shortDp >= 450f)
        }
    }

    @Test
    fun `a typed number wins over the size`() {
        val c = config(1760, 720, "video_dpi_auto" to false, "video_dpi_manual" to "200", "aa_ui_size" to "large")
        assertEquals("1920x1080 1760x720 200 1408x576", describe(c))
    }

    @Test
    fun `a typed number gives fewer dp on a screen smaller than the video`() {
        val typed = arrayOf<Pair<String, Any>>("video_dpi_auto" to false, "video_dpi_manual" to "200")
        // Before the exact margins, these were 1536x628, 982x576 and 960x576 dp (AgDR-0027).
        assertEquals("1920x1080 1760x720 200 1408x576", describe(config(1760, 720, *typed)))
        assertEquals("1280x720 1024x600 200 819x480", describe(config(1024, 600, *typed)))
        assertEquals("1280x720 800x480 200 640x384", describe(config(800, 480, *typed)))
    }

    @Test
    fun `Fill takes the density from the whole video, so a wide screen shows fewer dp than the size says`() {
        val c = config(1760, 720, "aa_fill_mode" to "fill")
        assertEquals(265, c.density)
        val scale = AaPictureGeometry(c.resolution.width, c.resolution.height, c.widthMargin, c.heightMargin).scale(1760, 720, fill = true)
        assertEquals(474f, 720 / scale * 160 / c.density, 0.5f)
    }

    @Test
    fun `CarbitLink rounds to a multiple of 16, so 600 and 1080 pixels are scaled a little`() {
        fun scale(width: Int, height: Int): Float {
            val c = config(width, height)
            val drawn = CaptureConfig(width, height, 30, 1, 0, 0, 0, 0)
            return AaPictureGeometry(c.resolution.width, c.resolution.height, c.widthMargin, c.heightMargin).scale(drawn.encodeWidth, drawn.encodeHeight, fill = false)
        }
        assertEquals(1f, scale(1760, 720), 0f)
        assertEquals(0.987f, scale(1024, 600), 0.0005f)
        assertEquals(0.993f, scale(1920, 1080), 0.0005f)
        assertEquals(0.993f, scale(1080, 1920), 0.0005f)
    }

    @Test
    fun `without a crop Android Auto draws in the whole video, so its size stays as before`() {
        // Whole picture and Fill send no margin.
        assertEquals("1920x1080 1920x1080 319 963x542", describe(config(1760, 720, MEDIUM, "aa_auto_crop" to false)))
        assertEquals("1920x1080 1920x1080 319 963x542", describe(config(1760, 720, MEDIUM, "aa_fill_mode" to "fill")))
    }

    @Test
    fun `the preview on the phone gets no margin of the last car`() {
        car(1760, 720, false)
        val c = AaServiceDiscovery.configFromSettings(context(), preview = true)
        assertEquals("1080x1920 1080x1920 336 514x914", describe(c))
    }

    @Test
    fun `no phone screen makes the preview ask for more than 1080p`() {
        // The nearest offered size of these screens is 2560x1440, and Android Auto starts no video for it (#248).
        assertEquals("1920x1080 1920x1080 360 853x480", describe(preview(2772, 1280, 520)))
        assertEquals("1080x1920 1080x1920 360 480x853", describe(preview(1280, 2772, 520)))
        assertEquals("1920x1080 1920x1080 336 914x514", describe(preview(3200, 1440, 560)))
        // A small phone keeps the smaller size.
        assertEquals("1280x720 1280x720 256 800x450", describe(preview(1600, 720, 320)))
    }

    @Test
    fun `texts in the preview are about as large as in the other apps of the phone`() {
        // The whole screen stands for the area between the system bars, which is a little smaller.
        for ((width, height, dpi) in listOf(Triple(2772, 1280, 520), Triple(1280, 2772, 520), Triple(2400, 1080, 440), Triple(1600, 720, 320))) {
            val c = preview(width, height, dpi)
            val scale = maxOf(width.toFloat() / c.resolution.width, height.toFloat() / c.resolution.height)
            assertEquals("on ${width}x$height", dpi.toFloat(), c.density * scale, 1f)
        }
    }

    @Test
    fun `a custom size above 1080p becomes 1080p, in the car and in the preview`() {
        fun custom(width: Int, height: Int) = arrayOf<Pair<String, Any>>(
            "video_resolution_mode" to "custom", "video_resolution_custom_width" to "$width", "video_resolution_custom_height" to "$height",
        )
        assertEquals("1920x1080 1760x720 177 1591x651", describe(config(1760, 720, *custom(2560, 1440))))
        assertEquals("1080x1920 1080x1920 265 652x1159", describe(config(1080, 1920, *custom(2160, 3840))))
        assertEquals(1920, preview(2772, 1280, 520, *custom(3840, 2160)).resolution.width)
        assertEquals(1280, config(1760, 720, *custom(1280, 720)).resolution.width)
    }
}
