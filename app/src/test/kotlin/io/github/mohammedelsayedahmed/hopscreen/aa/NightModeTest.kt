package io.github.mohammedelsayedahmed.hopscreen.aa

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.location.Location
import android.location.LocationManager
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarLook
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.ZonedDateTime

class NightModeTest {

    private fun cairo(time: String) =
        NightMode.isNight(30.04, 31.24, ZonedDateTime.parse("2026-11-07T$time+02:00[Africa/Cairo]").toInstant().toEpochMilli())

    // sunrise-sunset.org, Cairo 7 Nov 2026: sunrise 06:13, sunset 17:03.
    @Test
    fun `flips within minutes of Cairo's real sunrise and sunset`() {
        val expected = mapOf("06:06" to true, "06:20" to false, "12:00" to false, "16:56" to false, "17:10" to true, "23:00" to true)
        assertEquals(expected, expected.keys.associateWith { cairo(it) })
    }

    /** A phone with these settings. It is day or night there, or null: it knows no place. */
    private class PhoneAt(vararg stored: Pair<String, Any>) {
        private val phone = mock(LocationManager::class.java)
        val prefs = FakeSharedPreferences(mapOf(*stored))
        val context: Context = prefs.context()

        init {
            `when`(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)).thenReturn(PackageManager.PERMISSION_GRANTED)
            `when`(context.getSystemService(LocationManager::class.java)).thenReturn(phone)
            sun(null)
        }

        fun sun(night: Boolean?) {
            // At any time, it is day at one of these places and night at another one.
            val longitude = listOf(0.0, 90.0, 180.0, 270.0).first { NightMode.isNight(0.0, it, System.currentTimeMillis()) == (night ?: true) }
            val place = mock(Location::class.java)
            `when`(place.longitude).thenReturn(longitude)
            `when`(phone.getProviders(true)).thenReturn(if (night == null) emptyList() else listOf("gps"))
            `when`(phone.getLastKnownLocation("gps")).thenReturn(place)
        }
    }

    private val newScreen = AppSettings.KEY_NEW_CAR_SCREEN to true

    @After fun forget() = NightMode.forget()

    @Test
    fun `the last answer stays when the location goes off, until the next car link`() {
        val phone = PhoneAt()
        phone.sun(night = false)
        val context = phone.context

        NightMode.forget()
        assertNull(NightMode.night.value)
        assertEquals(false, NightMode.current(context))
        assertEquals(false, NightMode.night.value)

        phone.sun(null)
        assertNull(NightMode.current(context))
        assertEquals(false, NightMode.night.value)

        NightMode.forget()
        assertNull(NightMode.night.value)
    }

    // --- the driver's choice (#263) ---

    @Test
    fun `the chosen look decides over the sun, at once`() {
        val phone = PhoneAt(newScreen)
        NightMode.forget()
        phone.sun(night = true)
        NightMode.choose(phone.context, CarLook.DAY)
        assertEquals("our pages", false, NightMode.night.value)
        assertEquals("Android Auto", false, NightMode.current(phone.context))
        phone.sun(night = false)
        NightMode.choose(phone.context, CarLook.NIGHT)
        assertEquals(true, NightMode.night.value)
        assertEquals(true, NightMode.current(phone.context))
        NightMode.choose(phone.context, CarLook.AUTO)
        assertEquals("the sun again", false, NightMode.night.value)
        assertEquals(false, NightMode.current(phone.context))
        assertEquals("auto", phone.prefs.getString("car_look", null))
    }

    @Test
    fun `the chosen look decides over the phone's dark mode`() {
        for (phoneMode in listOf(Configuration.UI_MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_NO)) {
            val phone = PhoneAt(newScreen)
            val resources = mock(Resources::class.java)
            `when`(resources.configuration).thenReturn(Configuration().apply { uiMode = phoneMode })
            `when`(phone.context.resources).thenReturn(resources)
            NightMode.choose(phone.context, CarLook.DAY)
            assertEquals(false, NightMode.night.value)
            NightMode.choose(phone.context, CarLook.NIGHT)
            assertEquals(true, NightMode.night.value)
        }
    }

    @Test
    fun `back to Auto without a location, our pages and Android Auto get the same answer`() {
        val phone = PhoneAt(newScreen)
        NightMode.forget()
        assertNull("nobody chose, so Android Auto keeps its own look", NightMode.current(phone.context))
        NightMode.choose(phone.context, CarLook.DAY)
        NightMode.choose(phone.context, CarLook.AUTO)
        assertEquals("night, as our pages without a location", true, NightMode.current(phone.context))
        assertEquals(true, NightMode.night.value)
        phone.sun(night = false)
        NightMode.current(phone.context)
        phone.sun(null)
        NightMode.choose(phone.context, CarLook.NIGHT)
        NightMode.choose(phone.context, CarLook.AUTO)
        assertEquals("the sun's last answer", false, NightMode.night.value)
    }

    @Test
    fun `without the new car screen, a stored look does not count`() {
        val phone = PhoneAt("car_look" to "night")
        NightMode.forget()
        phone.sun(night = false)
        assertEquals(false, NightMode.current(phone.context))
    }

    @Test
    fun `after the new car screen goes off, an old choice does not reach Android Auto`() {
        val phone = PhoneAt(newScreen)
        NightMode.forget()
        NightMode.choose(phone.context, CarLook.DAY)
        phone.prefs.edit().putBoolean(AppSettings.KEY_NEW_CAR_SCREEN, false).apply()
        assertNull("nobody can see the choice now, and there is no location", NightMode.current(phone.context))
    }

    @Test
    fun `an unknown stored look is Auto`() {
        assertEquals(CarLook.AUTO, AppSettings.carLook(PhoneAt().context))
        assertEquals(CarLook.AUTO, AppSettings.carLook(PhoneAt("car_look" to "sepia").context))
        assertEquals(listOf("auto", "day", "night"), CarLook.entries.map { it.stored })
    }

    @Test
    fun `Android Auto gets the first answer and then each new one`() {
        var answer: Boolean? = null
        val sent = mutableListOf<Boolean>()
        val messages = NightMessages({ answer }, { sent += it })
        for (next in listOf(null, false, false, true, null, true, false)) {
            answer = next
            messages.update()
        }
        assertEquals(listOf(false, true, false), sent)
    }
}
