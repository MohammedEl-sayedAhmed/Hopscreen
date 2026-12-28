package io.github.mohammedelsayedahmed.hopscreen.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedReadingTest {

    private val speed = SpeedReading()
    private var atMs = 10_000L

    /** One GPS value a second later, with [kmh] as its speed. */
    private fun gps(kmh: Double?, accuracy: Float? = 5f, speedAccuracy: Float? = null): Boolean {
        atMs += 1000
        return speed.take(GpsValue(atMs, 24.0, 25.0, kmh?.let { (it / 3.6).toFloat() }, accuracy, speedAccuracy))
    }

    private fun shown() = speed.shown(atMs)

    @Test
    fun `no value yet shows no speed`() {
        assertNull(shown())
    }

    @Test
    fun `the speed is the GPS speed in whole kilometres an hour`() {
        gps(63.6)
        assertEquals(64, shown())
        gps(120.4)
        assertEquals(120, shown())
    }

    @Test
    fun `a car that stands shows 0 and not the small speeds of the GPS`() {
        for (kmh in listOf(0.4, 1.1, 2.6, 0.0, 2.9, 4.2, 4.9, 1.0)) {
            gps(kmh)
            assertEquals("at $kmh km/h", 0, shown())
        }
    }

    @Test
    fun `the speed leaves 0 only above 5, and goes back to 0 below 3`() {
        gps(4.9)
        assertEquals(0, shown())
        gps(5.4)
        assertEquals(5, shown())
        // Slow traffic: between 3 and 5 the number stays, so it does not change between 0 and 4 all the time.
        gps(3.6)
        assertEquals(4, shown())
        gps(2.9)
        assertEquals(0, shown())
        gps(4.4)
        assertEquals(0, shown())
    }

    @Test
    fun `five seconds without a value show no speed, never the old one`() {
        gps(50.0)
        assertEquals(50, speed.shown(atMs + 5000))
        assertNull(speed.shown(atMs + 5001))
        gps(48.0)
        assertEquals(48, shown())
    }

    @Test
    fun `a value with a bad accuracy does not count`() {
        gps(50.0)
        assertFalse(gps(90.0, accuracy = 80f))
        assertFalse(gps(90.0, accuracy = null))
        assertFalse(gps(90.0, speedAccuracy = 6f))
        assertEquals(50, shown())
        assertTrue(gps(52.0, accuracy = 50f, speedAccuracy = 3f))
        assertEquals(52, shown())
    }

    @Test
    fun `only bad values for five seconds show no speed`() {
        gps(50.0)
        repeat(6) { gps(50.0, accuracy = 200f) }
        assertNull(shown())
    }

    @Test
    fun `a value without a speed does not count`() {
        assertFalse(gps(null))
        assertNull(shown())
        assertFalse(speed.take(GpsValue(atMs + 1000, 24.0, 25.0, Float.NaN, 5f)))
        assertFalse(speed.take(GpsValue(atMs + 1000, 24.0, 25.0, -1f, 5f)))
    }

    @Test
    fun `an older value does not replace a newer one`() {
        gps(50.0)
        assertFalse(speed.take(GpsValue(atMs - 500, 24.0, 25.0, 30f, 5f)))
        assertFalse(speed.take(GpsValue(atMs, 24.0, 25.0, 30f, 5f)))
        assertEquals(50, shown())
    }

    @Test
    fun `the trip gets no speed from a car that stands`() {
        gps(2.0)
        assertEquals(0f, speed.metresPerSecond, 0f)
        gps(36.0)
        assertEquals(10f, speed.metresPerSecond, 0.001f)
    }

    @Test
    fun `after forget, nothing is left of the last drive`() {
        gps(50.0)
        speed.forget()
        assertNull(shown())
        gps(4.0)
        assertEquals(0, shown())
    }

    @Test
    fun `a town drive with stops shows 0 at each stop`() {
        val drive = MadeUpDrive()
        drive.drive(20, 45.0)
        drive.stand(30)
        drive.drive(15, 30.0)
        val shown = drive.values.map { speed.take(it); speed.shown(it.atMs) }
        assertEquals(List(20) { 45 } + List(30) { 0 } + List(15) { 30 }, shown)
    }
}
