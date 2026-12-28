package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/**
 * The one location request of the app (#261): the speed on Home asks for the GPS alone, the reply to the car asks
 * for every provider, and both get the values of one listener.
 */
class PhoneLocationTest {

    /** The providers that have the listener now, as the phone would keep them. */
    private val asked = mutableListOf<String>()
    private var listener: LocationListener? = null
    private var requests = 0

    private val lm = mock(LocationManager::class.java).also { lm ->
        `when`(lm.getProviders(true)).thenReturn(listOf("network", "gps", "passive"))
        doAnswer { call ->
            requests++
            asked += call.getArgument<String>(0)
            listener = call.getArgument(3)
            null
        }.`when`(lm).requestLocationUpdates(anyString(), anyLong(), anyFloat(), any(LocationListener::class.java), any(Looper::class.java))
        doAnswer {
            asked.clear()
            null
        }.`when`(lm).removeUpdates(any(LocationListener::class.java))
    }
    private val context = mock(Context::class.java).also { `when`(it.getSystemService(LocationManager::class.java)).thenReturn(lm) }
    private val phone = PhoneLocation(context)

    private fun <T> withMainLooper(block: () -> T): T =
        mockStatic(Looper::class.java).use { looper ->
            looper.`when`<Looper> { Looper.getMainLooper() }.thenReturn(mock(Looper::class.java))
            block()
        }

    private class Got {
        val values = mutableListOf<Location>()
        fun client(everyProvider: Boolean) = PhoneLocation.Client(everyProvider) { values += it }
    }

    @Test
    fun `nobody asks, nothing runs`() {
        assertEquals(0, requests)
    }

    @Test
    fun `the speed alone asks for the GPS and nothing else`() {
        val speed = Got().client(everyProvider = false)
        assertTrue(withMainLooper { phone.add(speed) })
        assertEquals(listOf("gps"), asked)
        phone.remove(speed)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `the car alone asks for every provider that is on, as before`() {
        val car = Got().client(everyProvider = true)
        assertTrue(withMainLooper { phone.add(car) })
        assertEquals(listOf("network", "gps", "passive"), asked)
    }

    @Test
    fun `both share one request, and each value reaches both`() {
        val speed = Got()
        val car = Got()
        val speedClient = speed.client(everyProvider = false)
        val carClient = car.client(everyProvider = true)
        withMainLooper {
            phone.add(speedClient)
            phone.add(carClient)
        }
        assertEquals("each provider has the listener once", listOf("network", "gps", "passive"), asked)
        val value = mock(Location::class.java)
        listener!!.onLocationChanged(value)
        assertEquals(listOf(value), speed.values)
        assertEquals(listOf(value), car.values)

        // The car link's reply stops: the GPS goes on for the speed, and the other providers stop.
        withMainLooper { phone.remove(carClient) }
        assertEquals(listOf("gps"), asked)
        listener!!.onLocationChanged(value)
        assertEquals(2, speed.values.size)
        assertEquals(1, car.values.size)
    }

    @Test
    fun `a second client with the same needs asks the phone for nothing new`() {
        withMainLooper {
            phone.add(Got().client(everyProvider = false))
            phone.add(Got().client(everyProvider = false))
        }
        assertEquals(1, requests)
    }

    @Test
    fun `a provider that refuses the car leaves the speed running`() {
        val speed = Got().client(everyProvider = false)
        withMainLooper { phone.add(speed) }
        doThrow(IllegalArgumentException("provider gone")).`when`(lm)
            .requestLocationUpdates(eq("network"), anyLong(), anyFloat(), any(LocationListener::class.java), any(Looper::class.java))
        val car = Got()
        assertFalse(withMainLooper { phone.add(car.client(everyProvider = true)) })
        assertEquals(listOf("gps"), asked)
        listener!!.onLocationChanged(mock(Location::class.java))
        assertEquals("the client that was refused gets nothing", 0, car.values.size)
    }

    @Test
    fun `a GPS that is off in the phone's list is still asked for the speed`() {
        `when`(lm.getProviders(true)).thenReturn(listOf("network", "passive"))
        withMainLooper {
            phone.add(Got().client(everyProvider = false))
            phone.add(Got().client(everyProvider = true))
        }
        // It gives values as soon as the driver turns it on.
        assertEquals(listOf("network", "passive", "gps"), asked)
    }
}
