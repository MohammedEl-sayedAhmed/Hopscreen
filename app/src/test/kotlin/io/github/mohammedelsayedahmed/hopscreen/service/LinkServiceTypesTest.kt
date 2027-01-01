package io.github.mohammedelsayedahmed.hopscreen.service

import android.content.pm.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The foreground types that the link service asks Android for, call by call (#267, AgDR-0035). The start of this
 * service is the most sensitive part of the app: a wrong type ends the app while the driver plugs in.
 */
class LinkServiceTypesTest {
    private val car = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    private val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    private val location = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION

    // Android 17, as in the drives.
    private val driver = LinkServiceTypes.Ask(sdkInt = 37, micGranted = true, wifiDirectLocation = false, readsLocation = false)
    private val withLocation = driver.copy(readsLocation = true)

    /** Plays Android: refuses each call whose types are in [refuse], and keeps the calls. */
    private class Android(private vararg val refuse: Int) {
        val calls = mutableListOf<Int>()
        val start: (Int) -> Unit = { types ->
            calls += types
            if (types in refuse) throw SecurityException("refused")
        }
    }

    private fun start(ask: LinkServiceTypes.Ask, android: Android) = LinkServiceTypes.start(LinkServiceTypes.plan(ask), call = android.start)

    // --- A driver who uses neither "Send location to the car" nor "New car screen": the calls of before #267 ---

    @Test
    fun `without the location, the calls are the two of before`() {
        assertEquals(listOf(car or mic, car), LinkServiceTypes.plan(driver).steps)
    }

    @Test
    fun `without the location and the microphone, the one call of before`() {
        assertEquals(listOf(car), LinkServiceTypes.plan(driver.copy(micGranted = false)).steps)
    }

    @Test
    fun `Android 10 has no microphone type, so it is never asked`() {
        assertEquals(listOf(car), LinkServiceTypes.plan(driver.copy(sdkInt = 29)).steps)
        assertEquals(listOf(car or mic, car), LinkServiceTypes.plan(driver.copy(sdkInt = 30)).steps)
    }

    @Test
    fun `a wireless start up to Android 12 keeps the location type in every call, as before`() {
        val wireless = driver.copy(sdkInt = 32, wifiDirectLocation = true)
        assertEquals(listOf(car or mic or location, car or location), LinkServiceTypes.plan(wireless).steps)
        // The setting adds nothing to it: the type is the same one.
        assertEquals(LinkServiceTypes.plan(wireless), LinkServiceTypes.plan(wireless.copy(readsLocation = true)))
    }

    @Test
    fun `without the location, Android gets the same calls as before, taken or refused`() {
        val taken = Android()
        assertEquals(LinkServiceTypes.Taken(car or mic, refused = false), start(driver, taken))
        assertEquals(listOf(car or mic), taken.calls)

        val refused = Android(car or mic)
        assertEquals(LinkServiceTypes.Taken(car, refused = true), start(driver, refused))
        assertEquals(listOf(car or mic, car), refused.calls)
    }

    @Test
    fun `without the location, an error that is no refusal reaches the caller at once, as before`() {
        val calls = mutableListOf<Int>()
        try {
            LinkServiceTypes.start(LinkServiceTypes.plan(driver)) { types ->
                calls += types
                throw IllegalStateException("not allowed now")
            }
            fail("the error must reach the caller")
        } catch (e: IllegalStateException) {
            assertEquals(listOf(car or mic), calls)
        }
    }

    // --- A driver who uses one of the two, with the location permission ---

    @Test
    fun `with the location, all types first, then without the location, then the car link alone`() {
        assertEquals(listOf(car or mic or location, car or mic, car), LinkServiceTypes.plan(withLocation).steps)
    }

    @Test
    fun `step 1, Android takes all types`() {
        val android = Android()
        assertEquals(LinkServiceTypes.Taken(car or mic or location, refused = false), start(withLocation, android))
        assertEquals(listOf(car or mic or location), android.calls)
    }

    @Test
    fun `step 2, the microphone is not lost because of the location`() {
        val android = Android(car or mic or location)
        assertEquals(LinkServiceTypes.Taken(car or mic, refused = true), start(withLocation, android))
        assertEquals(listOf(car or mic or location, car or mic), android.calls)
    }

    @Test
    fun `step 3, the car link alone when Android refuses both`() {
        val android = Android(car or mic or location, car or mic)
        assertEquals(LinkServiceTypes.Taken(car, refused = true), start(withLocation, android))
        assertEquals(listOf(car or mic or location, car or mic, car), android.calls)
    }

    @Test
    fun `with the location and no microphone, its type first and then the car link alone`() {
        val ask = withLocation.copy(micGranted = false)
        assertEquals(listOf(car or location, car), LinkServiceTypes.plan(ask).steps)
        val android = Android(car or location)
        assertEquals(LinkServiceTypes.Taken(car, refused = true), start(ask, android))
        assertEquals(listOf(car or location, car), android.calls)
    }

    @Test
    fun `any error of the call with the new type leads to the calls of before`() {
        // Whatever Android says to the location type, the driver gets the start that the app made before #267.
        val calls = mutableListOf<Int>()
        val taken = LinkServiceTypes.start(LinkServiceTypes.plan(withLocation)) { types ->
            calls += types
            if (types and location != 0) throw IllegalStateException("a new rule of Android")
        }
        assertEquals(LinkServiceTypes.Taken(car or mic, refused = true), taken)
        assertEquals(listOf(car or mic or location, car or mic), calls)
    }

    @Test
    fun `the last call has no net, as before`() {
        // A lapsed accessory permission refuses the car link type itself: the service handles that error.
        val error = SecurityException("no accessory permission")
        val calls = mutableListOf<Int>()
        try {
            LinkServiceTypes.start(LinkServiceTypes.plan(withLocation)) { types ->
                calls += types
                throw if (types == car) error else SecurityException("refused")
            }
            fail("the last error must reach the caller")
        } catch (e: SecurityException) {
            assertSame(error, e)
        }
        assertEquals(listOf(car or mic or location, car or mic, car), calls)
    }

    @Test
    fun `each refusal is told with its types`() {
        val told = mutableListOf<Int>()
        LinkServiceTypes.start(LinkServiceTypes.plan(withLocation), onRefused = { types, _ -> told += types }, call = Android(car or mic or location, car or mic).start)
        assertEquals(listOf(car or mic or location, car or mic), told)
    }

    // --- Who needs the location type ---

    @Test
    fun `the location is asked only with the permission and one of the two settings`() {
        assertFalse(LinkServiceTypes.wantsLocation(precise = true, rough = true, sendToCar = false, newCarScreen = false))
        assertFalse(LinkServiceTypes.wantsLocation(precise = false, rough = false, sendToCar = true, newCarScreen = true))
        assertTrue(LinkServiceTypes.wantsLocation(precise = true, rough = true, sendToCar = true, newCarScreen = false))
        assertTrue(LinkServiceTypes.wantsLocation(precise = true, rough = true, sendToCar = false, newCarScreen = true))
    }

    @Test
    fun `a rough location is enough for the car, and not for the speed`() {
        assertTrue(LinkServiceTypes.wantsLocation(precise = false, rough = true, sendToCar = true, newCarScreen = false))
        assertFalse(LinkServiceTypes.wantsLocation(precise = false, rough = true, sendToCar = false, newCarScreen = true))
    }

    @Test
    fun `a precise location is enough too`() {
        assertTrue(LinkServiceTypes.wantsLocation(precise = true, rough = false, sendToCar = true, newCarScreen = false))
    }

    @Test
    fun `the names for the log`() {
        assertEquals("microphone", LinkServiceTypes.names(mic))
        assertEquals("location", LinkServiceTypes.names(location))
        assertEquals("microphone and location", LinkServiceTypes.names(car or mic or location))
        assertEquals("no extra", LinkServiceTypes.names(car))
    }
}
