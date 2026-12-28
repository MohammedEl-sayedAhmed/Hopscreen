package io.github.mohammedelsayedahmed.hopscreen.drive

import android.location.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** How a location of the phone becomes a value for the speed and the trip (#261). */
class PhoneGpsTest {

    /** A location [second] seconds after the start of a made-up drive at 72 km/h, with [clock] as its clock time. */
    private fun location(second: Int, clock: Long, provider: String = "gps"): Location = mock(Location::class.java).also {
        `when`(it.provider).thenReturn(provider)
        `when`(it.elapsedRealtimeNanos).thenReturn((500 + second) * 1_000_000_000L)
        `when`(it.time).thenReturn(clock)
        `when`(it.latitude).thenReturn(MadeUpDrive.latitude(second * 20.0))
        `when`(it.longitude).thenReturn(MadeUpDrive.LONGITUDE)
        `when`(it.hasSpeed()).thenReturn(true)
        `when`(it.speed).thenReturn(20f)
        `when`(it.hasAccuracy()).thenReturn(true)
        `when`(it.accuracy).thenReturn(5f)
    }

    @Test
    fun `a phone that changes its clock in the drive changes nothing`() {
        // 2026-12-28 12:00:00 UTC. After 30 s the network sets the clock back by one hour, and after 60 s on by two days.
        val noon = 1_798_459_200_000L
        fun clock(second: Int) = noon + second * 1000L + when {
            second < 30 -> 0L
            second < 60 -> -3_600_000L
            else -> 2 * 86_400_000L
        }
        val speed = SpeedReading()
        val trip = Trip()
        trip.linkStarted(500_000)
        for (second in 0..90) {
            val value = PhoneGps.gpsValue(location(second, clock(second)))!!
            if (speed.take(value)) trip.take(value, speed.metresPerSecond)
            assertEquals("second $second", 72, speed.shown(value.atMs))
        }
        assertEquals(90 * 20.0, trip.metres, 0.5)
        assertEquals(90_000L, trip.timeMs(590_000))
    }

    @Test
    fun `the time of a value is the time since the phone started`() {
        assertEquals(507_000L, PhoneGps.gpsValue(location(7, clock = 123))!!.atMs)
    }

    @Test
    fun `only the GPS counts, not the rough place of the network`() {
        assertNull(PhoneGps.gpsValue(location(1, 0, provider = "network")))
        assertNull(PhoneGps.gpsValue(location(1, 0, provider = "passive")))
        assertNull(PhoneGps.gpsValue(location(1, 0, provider = "fused")))
    }

    @Test
    fun `a value without a speed or an accuracy says so`() {
        val bare = location(1, 0).also {
            `when`(it.hasSpeed()).thenReturn(false)
            `when`(it.hasAccuracy()).thenReturn(false)
        }
        val value = PhoneGps.gpsValue(bare)!!
        assertNull(value.speed)
        assertNull(value.accuracy)
        assertNull(value.speedAccuracy)
    }

    @Test
    fun `the phone's own guess of the speed error is kept`() {
        val rough = location(1, 0).also {
            `when`(it.hasSpeedAccuracy()).thenReturn(true)
            `when`(it.speedAccuracyMetersPerSecond).thenReturn(4.5f)
        }
        assertEquals(4.5f, PhoneGps.gpsValue(rough)!!.speedAccuracy!!, 0f)
    }
}
