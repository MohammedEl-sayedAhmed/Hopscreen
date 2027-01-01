package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.SharedPreferences.OnSharedPreferenceChangeListener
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

/** A size that the driver taps on the car's screen counts at the next connection (#263). On the phone, it restarts the session at once. */
class SizeAtNextConnectionTest {

    private val fields = listOf("width", "height", "pictureWidth", "pictureHeight", "isPortrait")
        .map { CarScreenInfo::class.java.getDeclaredField(it).apply { isAccessible = true } }
    private val saved = fields.map { it.get(CarScreenInfo) }

    @After fun restoreCar() = fields.zip(saved).forEach { (field, value) -> field.set(CarScreenInfo, value) }

    private val prefs = FakeSharedPreferences(mapOf(AppSettings.KEY_NEW_CAR_SCREEN to true))
    private val context = prefs.context()

    /** The settings whose change asked for a new session, as an open page of the phone app hears them. */
    private val asked = mutableSetOf<String>()

    init {
        val resources = Mockito.mock(Resources::class.java)
        Mockito.`when`(resources.displayMetrics).thenReturn(DisplayMetrics())
        Mockito.`when`(context.resources).thenReturn(resources)
        prefs.registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener { _, key -> if (AaReconnectBus.reconnectsFor(key)) asked += key!! })
    }

    @Test
    fun `a size tapped in the car does not ask for a new session, and one tapped on the phone does`() {
        AaReconnectBus.atNextConnection { AppSettings.setUiSize(context, UiSize.LARGE) }
        assertEquals(UiSize.LARGE, AppSettings.uiSize(context))
        assertEquals(emptySet<String>(), asked)
        AppSettings.setUiSize(context, UiSize.MEDIUM)
        assertTrue(AppSettings.KEY_UI_SIZE in asked)
    }

    @Test
    fun `an error in the car's change does not turn the phone's restart off`() {
        runCatching { AaReconnectBus.atNextConnection { error("disk full") } }
        assertTrue(AaReconnectBus.reconnectsFor(AppSettings.KEY_UI_SIZE))
    }

    @Test
    fun `the look never asks for a new session`() {
        assertFalse(AaReconnectBus.reconnectsFor(AppSettings.KEY_CAR_LOOK))
        assertFalse(AaReconnectBus.reconnectsFor(null))
    }

    @Test
    fun `a running session keeps its size, also when it connects again`() {
        val drawn = CaptureConfig(1760, 720, 30, 1, 0, 0, 0, 0)
        CarScreenInfo.update(1760, 720, drawn.encodeWidth, drawn.encodeHeight)
        val session = AaSessionProbe(context)
        val before = AaServiceDiscovery.configFromSettings(context, size = session.size)
        AaReconnectBus.atNextConnection { AppSettings.setUiSize(context, UiSize.LARGE) }
        assertEquals(UiSize.SMALL, session.size.size)
        assertEquals("the car's screen has its places from this one", before, AaServiceDiscovery.configFromSettings(context, size = session.size))
        assertEquals("the next session", UiSize.LARGE, AaSessionProbe(context).size.size)
        assertNotEquals(before.density, AaServiceDiscovery.configFromSettings(context).density)
    }

    @Test
    fun `a typed number is no size until the driver taps one`() {
        AppSettings.useDpiNumber(context, densityNow = 200)
        assertEquals(AppSettings.SizeChoice(null, 200), AppSettings.sizeChoice(context))
        AppSettings.setUiSize(context, UiSize.SMALL)
        assertEquals(UiSize.SMALL, AppSettings.sizeChoice(context).size)
    }
}
