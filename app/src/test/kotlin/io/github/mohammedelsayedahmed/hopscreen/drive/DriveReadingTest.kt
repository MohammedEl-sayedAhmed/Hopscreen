package io.github.mohammedelsayedahmed.hopscreen.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveReadingTest {

    private class FakeGps(var allowed: Boolean = true, var starts: Boolean = true) : DriveReading.Gps {
        var onValue: ((GpsValue) -> Unit)? = null
        var startCalls = 0
        var stopCalls = 0
        val running get() = onValue != null

        override fun allowed() = allowed

        override fun start(onValue: (GpsValue) -> Unit): Boolean {
            startCalls++
            if (starts) this.onValue = onValue
            return starts
        }

        override fun stop() {
            stopCalls++
            onValue = null
        }
    }

    private class FakeTimer : DriveReading.Timer {
        var atMs: Long? = null
        var run: (() -> Unit)? = null
        var now = 0L

        override fun after(ms: Long, run: () -> Unit) {
            atMs = now + ms
            this.run = run
        }

        override fun cancel() {
            atMs = null
            run = null
        }
    }

    private val gps = FakeGps()
    private val timer = FakeTimer()
    private var nowMs = 100_000L
    private val reading = DriveReading(gps, { nowMs }, timer)
    private val car = Any()

    /** Time goes on by [ms], and a timer that is due runs. */
    private fun pass(ms: Long) {
        nowMs += ms
        timer.now = nowMs
        val due = timer.atMs
        if (due != null && due <= nowMs) timer.run.also { timer.cancel() }?.invoke()
    }

    /** One GPS value a second later, at [kmh]. */
    private fun value(kmh: Double, accuracy: Float = 5f) {
        pass(1000)
        gps.onValue?.invoke(GpsValue(nowMs, 24.0, 25.0, (kmh / 3.6).toFloat(), accuracy))
    }

    private fun connect() {
        timer.now = nowMs
        reading.linkStarted(car)
        reading.homeOnScreen(true)
    }

    private val now get() = reading.now.value

    @Test
    fun `nothing reads the GPS before a car link`() {
        reading.homeOnScreen(true)
        assertEquals(0, gps.startCalls)
        assertFalse(now.trip)
        assertNull(now.speedKmh)
    }

    @Test
    fun `the GPS runs only while a link runs and Home is on the car's screen`() {
        reading.linkStarted(car)
        assertFalse("a link whose screen has no Home needs no GPS", gps.running)
        reading.homeOnScreen(true)
        assertTrue(gps.running)
        reading.homeOnScreen(false)
        assertFalse(gps.running)
        reading.homeOnScreen(true)
        assertTrue(gps.running)
        reading.linkEnded(car)
        assertFalse("the reading stops with the link", gps.running)
        assertEquals(2, gps.startCalls)
        assertEquals(2, gps.stopCalls)
    }

    @Test
    fun `Home of the last link does not start the GPS for the next one`() {
        connect()
        reading.linkEnded(car)
        reading.linkStarted(Any())
        assertFalse(gps.running)
    }

    @Test
    fun `without the location permission, no GPS, no speed and no trip to show`() {
        gps.allowed = false
        connect()
        assertEquals(0, gps.startCalls)
        assertFalse(now.allowed)
        assertNull(now.speedKmh)
    }

    @Test
    fun `a permission that comes later counts at the next page change`() {
        gps.allowed = false
        connect()
        gps.allowed = true
        reading.homeOnScreen(true)
        assertTrue(gps.running)
        assertTrue(now.allowed)
    }

    @Test
    fun `a GPS that refuses is asked again at the next page change`() {
        gps.starts = false
        connect()
        assertFalse(gps.running)
        gps.starts = true
        reading.homeOnScreen(true)
        assertTrue(gps.running)
        assertEquals(2, gps.startCalls)
    }

    @Test
    fun `the speed shows with each value and goes to nothing five seconds after the last one`() {
        connect()
        assertNull(now.speedKmh)
        value(63.6)
        assertEquals(64, now.speedKmh)
        value(65.2)
        assertEquals(65, now.speedKmh)
        pass(4999)
        assertEquals(65, now.speedKmh)
        pass(2)
        assertNull("never an old speed", now.speedKmh)
        value(50.0)
        assertEquals(50, now.speedKmh)
    }

    @Test
    fun `values that do not count do not hold the old speed`() {
        connect()
        value(60.0)
        repeat(6) { value(60.0, accuracy = 300f) }
        assertNull(now.speedKmh)
    }

    @Test
    fun `the trip counts the way in steps of 100 metres`() {
        connect()
        assertTrue(now.trip)
        assertEquals(0, now.tripMetres)
        repeat(62) { value(72.0) }
        // 61 s at 20 m/s are 1220 m.
        assertEquals(1200, now.tripMetres)
        assertEquals(62_000L, reading.tripMs())
    }

    @Test
    fun `a link that comes back after five minutes goes on with the trip`() {
        connect()
        repeat(62) { value(72.0) }
        reading.linkEnded(car)
        assertFalse(now.trip)
        assertNull(now.speedKmh)
        pass(5 * 60_000L)
        connect()
        assertTrue(now.trip)
        assertEquals(1200, now.tripMetres)
        assertNull("the speed of before the break is gone", now.speedKmh)
        assertEquals(62_000L + 5 * 60_000L, reading.tripMs())
    }

    @Test
    fun `a link that comes back after fifteen minutes starts a new trip`() {
        connect()
        repeat(62) { value(72.0) }
        reading.linkEnded(car)
        pass(15 * 60_000L)
        connect()
        assertEquals(0, now.tripMetres)
        assertEquals(0L, reading.tripMs())
    }

    @Test
    fun `a new link that starts before the old one ended keeps the reading and the trip`() {
        connect()
        repeat(62) { value(72.0) }
        val next = Any()
        reading.linkStarted(next)
        reading.linkEnded(car)
        assertTrue(gps.running)
        assertEquals(1, gps.startCalls)
        assertEquals(1200, now.tripMetres)
        reading.linkEnded(next)
        assertFalse(gps.running)
    }

    @Test
    fun `the end of a link that never started changes nothing`() {
        connect()
        reading.linkEnded(Any())
        assertTrue(gps.running)
        assertTrue(now.trip)
    }

    @Test
    fun `a value that was on its way when the reading stopped is dropped`() {
        connect()
        val late = gps.onValue!!
        reading.linkEnded(car)
        late(GpsValue(nowMs + 1000, 24.0, 25.0, 20f, 5f))
        assertNull(now.speedKmh)
    }

    @Test
    fun `the text form of the values holds no value`() {
        connect()
        value(63.6)
        assertEquals("DriveNow", now.toString())
        val text = GpsValue(1, 24.0, 25.0, 20f, 5f).toString()
        assertFalse(text, text.contains("24.0") || text.contains("25.0") || text.contains("20.0"))
    }
}
