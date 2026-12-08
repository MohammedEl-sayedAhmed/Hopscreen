package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The car's location request (QUERY_GPS, #3): what the reply holds with the setting on and off,
 * and when the phone's location updates run. The fake source stands for the phone's providers.
 */
class CarFeaturesLocationTest {

    private class FakeSource(var known: LocationFix? = null, val canStart: Boolean = true) : LocationSource {
        var starts = 0
        var stops = 0
        var running = false
        private var sink: ((LocationFix) -> Unit)? = null

        /** The callback of the newest start, kept after the stop: the phone can still deliver a fix queued before it. */
        var captured: ((LocationFix) -> Unit)? = null

        override fun lastKnown() = known
        override fun startUpdates(onFix: (LocationFix) -> Unit): Boolean {
            starts++
            if (!canStart) return false
            running = true
            sink = onFix
            captured = onFix
            return true
        }
        override fun stopUpdates() { stops++; running = false; sink = null }

        /** The phone delivers a fresh fix. */
        fun deliver(fix: LocationFix) { sink?.invoke(fix) }
    }

    private val fix = LocationFix(
        longitude = 31.2357, latitude = 30.0444, speed = 13.5, altitude = 23.0, bearing = 90.0, time = 1_700_000_000_000L,
    )
    private val noFix = """{"status":false}"""

    private var on = true
    private val source = FakeSource(known = fix)
    private val features = CarFeatures(source, enabled = { on }, online = { true })

    private fun rawGps() = String(features.replyBody(CarFeatures.QUERY_GPS)!!, Charsets.UTF_8)
    private fun queryGps() = JSONObject(rawGps())

    @Test
    fun `with the setting on the reply has every field`() {
        val reply = queryGps()
        assertTrue(reply.getBoolean("status"))
        assertEquals(31.2357, reply.getDouble("longitude"), 0.0)
        assertEquals(30.0444, reply.getDouble("latitude"), 0.0)
        assertEquals(13.5, reply.getDouble("speed"), 0.0)
        assertEquals(23.0, reply.getDouble("altitude"), 0.0)
        assertEquals(90.0, reply.getDouble("course"), 0.0)
        assertEquals(1_700_000_000_000L, reply.getLong("time"))
        listOf("province", "city", "district", "road", "number", "poiname").forEach { assertEquals("", reply.getString(it)) }
    }

    @Test
    fun `with the setting off the reply is status false and nothing else`() {
        on = false
        assertEquals(noFix, rawGps())
    }

    @Test
    fun `with the setting off a request reads no location and starts no updates`() {
        on = false
        repeat(3) { features.replyBody(CarFeatures.QUERY_GPS) }
        assertEquals(0, source.starts)
        assertFalse(source.running)
    }

    @Test
    fun `with the setting on and no fix yet the reply is status false`() {
        source.known = null
        assertEquals(noFix, rawGps())
        assertTrue(source.running)
    }

    @Test
    fun `no updates start before the car asks`() {
        // A session start only builds the features. A car that never asks (QDLink) never starts anything.
        assertEquals(0, source.starts)
        assertFalse(source.running)
        features.replyBody(CarFeatures.CHECK_NETWORK)
        assertEquals(0, source.starts)
    }

    @Test
    fun `features has no public start, so a session start cannot start the updates`() {
        assertTrue(CarFeatures::class.java.methods.none { it.name == "start" })
    }

    @Test
    fun `updates start at the first request and only once`() {
        queryGps()
        queryGps()
        queryGps()
        assertEquals(1, source.starts)
        assertTrue(source.running)
    }

    @Test
    fun `the first reply uses the last known fix and later replies use fresh ones`() {
        assertEquals(30.0444, queryGps().getDouble("latitude"), 0.0)
        source.deliver(fix.copy(latitude = 30.1, time = 1_700_000_001_000L))
        assertEquals(30.1, queryGps().getDouble("latitude"), 0.0)
    }

    @Test
    fun `updates stop when the session ends and do not start again`() {
        queryGps()
        features.stop()
        assertFalse(source.running)
        assertEquals(noFix, rawGps())
        assertEquals(1, source.starts)
        assertFalse(source.running)
    }

    @Test
    fun `updates stop when the setting is turned off during a session`() {
        queryGps()
        assertTrue(source.running)
        on = false
        features.settingChanged()
        assertFalse(source.running)
        assertEquals(1, source.stops)
        assertEquals(noFix, rawGps())
    }

    @Test
    fun `a fix that arrives after the stop is dropped`() {
        queryGps()
        val late = source.captured!!
        features.stop()
        late(fix.copy(latitude = 12.0))
        assertEquals(noFix, rawGps())
    }

    @Test
    fun `a setting turned off while a request runs stops the updates after it and never leaves them running`() {
        var thread: Thread? = null
        var first = true
        val racing = CarFeatures(source, enabled = {
            val value = on
            if (first) {
                first = false
                // The owner turns the setting off just after the request checked it.
                on = false
                thread = Thread { features2!!.settingChanged() }.also { it.start(); it.join(200) }
            }
            value
        }, online = { true })
        features2 = racing
        racing.replyBody(CarFeatures.QUERY_GPS)
        thread!!.join(5_000)
        assertFalse(source.running)
        assertEquals(noFix, String(racing.replyBody(CarFeatures.QUERY_GPS)!!, Charsets.UTF_8))
        assertFalse(source.running)
    }

    private var features2: CarFeatures? = null

    @Test
    fun `turning the setting off drops the old fix, and turning it on again starts afresh`() {
        queryGps()
        on = false
        features.settingChanged()
        on = true
        source.known = fix.copy(latitude = 29.9)
        assertEquals(29.9, queryGps().getDouble("latitude"), 0.0)
        assertEquals(2, source.starts)
        assertTrue(source.running)
    }

    @Test
    fun `a setting change that leaves it on stops nothing`() {
        queryGps()
        features.settingChanged()
        assertTrue(source.running)
        assertEquals(0, source.stops)
    }

    @Test
    fun `without the location permission the reply is status false and nothing runs`() {
        val denied = FakeSource(known = null, canStart = false)
        val f = CarFeatures(denied, enabled = { true }, online = { true })
        assertEquals(noFix, String(f.replyBody(CarFeatures.QUERY_GPS)!!, Charsets.UTF_8))
        assertFalse(denied.running)
        f.stop()
        assertEquals(0, denied.stops)
    }

    @Test
    fun `a source that cannot start is asked once, not at every request, and sends no fix`() {
        val failing = FakeSource(known = fix, canStart = false)
        val f = CarFeatures(failing, enabled = { true }, online = { true })
        repeat(5) { assertEquals(noFix, String(f.replyBody(CarFeatures.QUERY_GPS)!!, Charsets.UTF_8)) }
        assertEquals(1, failing.starts)
        // A new session builds new features, and tries once more.
        val next = CarFeatures(failing, enabled = { true }, online = { true })
        repeat(3) { next.replyBody(CarFeatures.QUERY_GPS) }
        assertEquals(2, failing.starts)
    }

    @Test
    fun `after a failed start, the setting going off and on again gives one more try`() {
        val failing = FakeSource(known = fix, canStart = false)
        var setting = true
        val f = CarFeatures(failing, enabled = { setting }, online = { true })
        repeat(3) { f.replyBody(CarFeatures.QUERY_GPS) }
        assertEquals(1, failing.starts)
        // A change that leaves the setting on gives no new try.
        f.settingChanged()
        repeat(3) { f.replyBody(CarFeatures.QUERY_GPS) }
        assertEquals(1, failing.starts)
        setting = false
        f.settingChanged()
        repeat(3) { assertEquals(noFix, String(f.replyBody(CarFeatures.QUERY_GPS)!!, Charsets.UTF_8)) }
        assertEquals(1, failing.starts)
        setting = true
        f.settingChanged()
        repeat(3) { assertEquals(noFix, String(f.replyBody(CarFeatures.QUERY_GPS)!!, Charsets.UTF_8)) }
        assertEquals(2, failing.starts)
        f.stop()
        setting = false
        f.settingChanged()
        setting = true
        f.settingChanged()
        f.replyBody(CarFeatures.QUERY_GPS)
        assertEquals(2, failing.starts)
        assertEquals(0, failing.stops)
    }

    @Test
    fun `the network reply does not depend on the location setting`() {
        on = false
        assertEquals("""{"status":1}""", String(features.replyBody(CarFeatures.CHECK_NETWORK)!!, Charsets.UTF_8))
        assertNull(features.replyBody(0x12345))
    }

    @Test
    fun `the setting is off by default, is stored under its key, and is read and written`() {
        val prefs = FakeSharedPreferences()
        val context = prefs.context()
        assertFalse(AppSettings.sendLocationToCar(context))
        AppSettings.setSendLocationToCar(context, true)
        assertEquals(true, prefs.all[AppSettings.KEY_SEND_LOCATION_TO_CAR])
        assertEquals("send_location_to_car", AppSettings.KEY_SEND_LOCATION_TO_CAR)
        assertTrue(AppSettings.sendLocationToCar(context))
    }
}
