package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * The phone's location source (#3): a start that fails after some providers took the listener
 * removes the listener again, so no updates run on. A last known fix older than two minutes is not
 * used, because it can be from another place (#114).
 */
class AndroidLocationSourceTest {

    private val lm = mock(LocationManager::class.java)
    private val context = mock(Context::class.java).also {
        `when`(it.checkSelfPermission(anyString())).thenReturn(PackageManager.PERMISSION_GRANTED)
        `when`(it.getSystemService(LocationManager::class.java)).thenReturn(lm)
        `when`(lm.getProviders(true)).thenReturn(listOf("network", "gps"))
    }

    private fun <T> withMainLooper(block: () -> T): T =
        mockStatic(Looper::class.java).use { looper ->
            looper.`when`<Looper> { Looper.getMainLooper() }.thenReturn(mock(Looper::class.java))
            block()
        }

    private fun registered(): LocationListener {
        val captor = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(lm).requestLocationUpdates(eq("network"), anyLong(), anyFloat(), captor.capture(), any(Looper::class.java))
        return captor.value
    }

    @Test
    fun `a provider that refuses after another took the listener leaves no updates running`() {
        doThrow(IllegalArgumentException("provider gone")).`when`(lm)
            .requestLocationUpdates(eq("gps"), anyLong(), anyFloat(), any(LocationListener::class.java), any(Looper::class.java))
        val source = AndroidLocationSource(context)

        assertFalse(withMainLooper { source.startUpdates { } })
        val listener = registered()
        verify(lm).removeUpdates(listener)
    }

    @Test
    fun `a start that works keeps the listener until the stop`() {
        val source = AndroidLocationSource(context)

        assertTrue(withMainLooper { source.startUpdates { } })
        val listener = registered()
        verify(lm, never()).removeUpdates(any(LocationListener::class.java))
        source.stopUpdates()
        val captor = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(lm, times(1)).removeUpdates(captor.capture())
        assertSame(listener, captor.value)
    }

    /** The phone has run for one hour. */
    private val now = 3_600_000_000_000L
    private val minute = 60_000_000_000L

    /** A saved fix, [age] nanoseconds old, at made-up coordinates near Cairo. */
    private fun savedFix(age: Long, longitude: Double): Location = mock(Location::class.java).also {
        `when`(it.elapsedRealtimeNanos).thenReturn(now - age)
        `when`(it.time).thenReturn(1_700_000_000_000L - age / 1_000_000)
        `when`(it.longitude).thenReturn(longitude)
        `when`(it.latitude).thenReturn(30.0444)
    }

    private fun sourceWith(network: Location?, gps: Location?): AndroidLocationSource {
        `when`(lm.getLastKnownLocation("network")).thenReturn(network)
        `when`(lm.getLastKnownLocation("gps")).thenReturn(gps)
        return AndroidLocationSource(context, nowNanos = { now })
    }

    @Test
    fun `an old last known fix is not used`() {
        assertNull(sourceWith(network = savedFix(age = 3 * 60 * minute, longitude = 29.9187), gps = null).lastKnown())
        assertNull(sourceWith(network = null, gps = savedFix(age = 2 * minute + 1, longitude = 29.9187)).lastKnown())
    }

    @Test
    fun `a fresh last known fix is used`() {
        assertEquals(31.2357, sourceWith(network = savedFix(age = 30_000_000_000L, longitude = 31.2357), gps = null).lastKnown()!!.longitude, 0.0)
        assertEquals(31.2357, sourceWith(network = null, gps = savedFix(age = 2 * minute, longitude = 31.2357)).lastKnown()!!.longitude, 0.0)
    }

    @Test
    fun `a fresh fix wins over an old one from another provider`() {
        val fix = sourceWith(network = savedFix(age = 5 * 60 * minute, longitude = 29.9187), gps = savedFix(age = minute, longitude = 31.2357)).lastKnown()
        assertEquals(31.2357, fix!!.longitude, 0.0)
    }
}
