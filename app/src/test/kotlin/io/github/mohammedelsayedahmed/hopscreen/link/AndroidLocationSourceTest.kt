package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import org.junit.Assert.assertFalse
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
 * removes the listener again, so no updates run on.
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
}
