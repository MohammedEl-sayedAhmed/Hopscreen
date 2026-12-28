package io.github.mohammedelsayedahmed.hopscreen.aa

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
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

    @Test
    fun `the last answer stays when the location goes off, until the next car link`() {
        // It is day at one of these two places at any time.
        val dayPlace = listOf(0.0, 180.0).first { !NightMode.isNight(0.0, it, System.currentTimeMillis()) }
        val place = mock(Location::class.java)
        `when`(place.longitude).thenReturn(dayPlace)
        val phone = mock(LocationManager::class.java)
        `when`(phone.getProviders(true)).thenReturn(listOf("gps"))
        `when`(phone.getLastKnownLocation("gps")).thenReturn(place)
        val context = mock(Context::class.java)
        `when`(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)).thenReturn(PackageManager.PERMISSION_GRANTED)
        `when`(context.getSystemService(LocationManager::class.java)).thenReturn(phone)

        NightMode.forget()
        assertNull(NightMode.night.value)
        assertEquals(false, NightMode.current(context))
        assertEquals(false, NightMode.night.value)

        `when`(phone.getProviders(true)).thenReturn(emptyList())
        assertNull(NightMode.current(context))
        assertEquals(false, NightMode.night.value)

        NightMode.forget()
        assertNull(NightMode.night.value)
    }
}
