package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDoorTest {

    private val lines = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var keysGoOut = true
    private val door = HomeDoor(
        openPage = { asked += it.log; keysGoOut },
        askAssistant = { asked += "assistant" },
        log = { lines += it },
    )
    private val session = Any()

    @Test
    fun `Home shows before Android Auto runs, and its start brings Android Auto to the front`() {
        door.withoutAndroidAuto(CarScreen.STARTING)
        assertTrue(door.open)
        door.withoutAndroidAuto(CarScreen.WAITING)
        assertTrue(door.open)
        door.withAndroidAuto(session)
        assertFalse(door.open)
        assertEquals(listOf("Home opens: Android Auto is STARTING", "Home closes: Android Auto starts"), lines)
    }

    @Test
    fun `the exit icon opens Home and All apps closes it`() {
        door.withAndroidAuto(session)
        door.exitIcon()
        assertTrue(door.open)
        door.exitIcon()
        door.allApps()
        assertFalse(door.open)
        door.allApps()
        assertEquals(listOf("Home opens: exit icon", "Home closes: All apps"), lines)
    }

    @Test
    fun `a new picture size for the same session leaves Home as it is`() {
        door.withAndroidAuto(session)
        door.withAndroidAuto(session)
        assertFalse(door.open)
        door.exitIcon()
        door.withAndroidAuto(session)
        assertTrue(door.open)
    }

    @Test
    fun `a new session never starts behind Home`() {
        door.withAndroidAuto(session)
        door.exitIcon()
        door.withAndroidAuto(Any())
        assertFalse(door.open)
    }

    @Test
    fun `without Android Auto, All apps and a late exit icon change nothing`() {
        door.withAndroidAuto(session)
        door.withoutAndroidAuto(CarScreen.CLOSED)
        door.allApps()
        assertTrue(door.open)
        door.exitIcon()
        assertTrue(door.open)
        assertEquals(listOf("Home opens: Android Auto is CLOSED"), lines)
    }

    @Test
    fun `a size without a layout closes Home`() {
        door.withAndroidAuto(session)
        door.exitIcon()
        door.noLayout()
        assertFalse(door.open)
    }

    // --- the bar (#253) ---

    /** Android Auto shows its first picture. */
    private fun androidAutoRuns() {
        door.withAndroidAuto(session)
        door.pictureShows(session)
    }

    private fun working() = BarButton.entries.filter(door.bar::works)

    @Test
    fun `Maps, Phone and Voice are off until Android Auto shows a picture`() {
        door.withoutAndroidAuto(CarScreen.WAITING)
        assertEquals(listOf(BarButton.HOME, BarButton.MUSIC), working())
        BarButton.entries.forEach(door::press)
        assertTrue("Music stays on Home: the buttons for the music stand there", door.open)
        assertEquals(BarButton.HOME, door.bar.chosen)
        door.withAndroidAuto(session)
        assertEquals("the session starts, and nothing shows yet", listOf(BarButton.HOME, BarButton.MUSIC), working())
        door.press(BarButton.MAPS)
        assertEquals("no key was sent", emptyList<String>(), asked)
        door.pictureShows(session)
        assertEquals(BarButton.entries, working())
        door.withoutAndroidAuto(CarScreen.CLOSED)
        assertEquals(listOf(BarButton.HOME, BarButton.MUSIC), working())
    }

    @Test
    fun `a picture of an older session turns nothing on`() {
        door.withAndroidAuto(session)
        door.withAndroidAuto(Any())
        door.pictureShows(session)
        assertFalse(door.bar.androidAuto)
    }

    @Test
    fun `Maps, Music and Phone bring Android Auto to the front with their own page`() {
        androidAutoRuns()
        for (button in listOf(BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)) {
            door.press(BarButton.HOME)
            assertTrue(door.open)
            assertEquals(BarButton.HOME, door.bar.chosen)
            door.press(button)
            assertFalse(door.open)
            assertEquals(button, door.bar.chosen)
        }
        assertEquals(listOf("maps", "music", "phone"), asked)
        assertEquals(listOf("Home opens: home button", "Home closes: maps button"), lines.takeLast(6).take(2))
    }

    @Test
    fun `a page that Android Auto was not asked for does not look selected`() {
        androidAutoRuns()
        door.press(BarButton.MAPS)
        keysGoOut = false
        door.press(BarButton.PHONE)
        assertEquals(null, door.bar.chosen)
    }

    @Test
    fun `after All apps no button looks selected`() {
        androidAutoRuns()
        assertEquals("nobody chose a page yet", null, door.bar.chosen)
        door.press(BarButton.MAPS)
        door.exitIcon()
        assertEquals(BarButton.HOME, door.bar.chosen)
        door.allApps()
        assertFalse(door.open)
        assertEquals(null, door.bar.chosen)
        assertEquals(listOf("maps", "all apps"), asked)
    }

    @Test
    fun `Voice asks for the assistant and changes no page`() {
        androidAutoRuns()
        door.press(BarButton.MAPS)
        door.press(BarButton.VOICE)
        assertEquals(listOf("maps", "assistant"), asked)
        assertEquals(BarButton.MAPS, door.bar.chosen)
        door.press(BarButton.HOME)
        door.press(BarButton.VOICE)
        assertTrue(door.open)
    }

    @Test
    fun `the bar shows the time and the cover only while Home does not`() {
        door.withoutAndroidAuto(CarScreen.STARTING)
        assertFalse(door.bar.timeShows || door.bar.coverMayShow)
        door.withAndroidAuto(session)
        assertTrue(door.bar.timeShows)
        assertFalse("no session gives a song before its first picture", door.bar.coverMayShow)
        door.pictureShows(session)
        assertTrue(door.bar.timeShows && door.bar.coverMayShow)
        door.press(BarButton.HOME)
        assertFalse(door.bar.timeShows || door.bar.coverMayShow)
    }

    // --- a call (#257) ---

    private val runs = CallLook.of(listOf(CarCall(CarCall.State.ACTIVE, "Mama", "+44 7700 900123", 1_000)))
    private val rings = CallLook.of(listOf(CarCall(CarCall.State.RINGING, "Mama", "+44 7700 900123", null)))

    @Test
    fun `the strip shows a running call only while Android Auto is in front with a picture`() {
        door.calls = runs
        door.withoutAndroidAuto(CarScreen.CLOSED)
        assertNull(door.strip)
        door.withAndroidAuto(session)
        assertNull("no picture yet", door.strip)
        door.pictureShows(session)
        assertSame(runs.call, door.strip)
        door.press(BarButton.HOME)
        assertNull("Home has the call card", door.strip)
        door.press(BarButton.MAPS)
        assertSame(runs.call, door.strip)
        door.press(BarButton.MUSIC)
        assertSame(runs.call, door.strip)
        door.exitIcon()
        door.allApps()
        assertSame(runs.call, door.strip)
    }

    @Test
    fun `the strip hides while anything rings and when the call ends`() {
        androidAutoRuns()
        door.calls = rings
        assertNull(door.strip)
        door.calls = runs
        assertSame(runs.call, door.strip)
        door.calls = CallLook.NONE
        assertNull(door.strip)
    }

    @Test
    fun `on the Phone page of our bar the strip hides, and the Phone button shows the call time`() {
        androidAutoRuns()
        door.calls = runs
        door.press(BarButton.MAPS)
        assertNull(door.bar.timedCall)
        door.press(BarButton.PHONE)
        assertNull("that page shows the call itself", door.strip)
        assertSame(runs.call, door.bar.timedCall)
        door.press(BarButton.HOME)
        assertNull("Home has the call card", door.bar.timedCall)
        door.calls = CallLook.NONE
        door.press(BarButton.PHONE)
        assertNull(door.bar.timedCall)
    }

    @Test
    fun `a Phone page that Android Auto was not asked for keeps the strip`() {
        androidAutoRuns()
        door.calls = runs
        keysGoOut = false
        door.press(BarButton.PHONE)
        assertSame(runs.call, door.strip)
        assertNull(door.bar.timedCall)
    }

    @Test
    fun `the Phone button shows the call on every page`() {
        door.withoutAndroidAuto(CarScreen.WAITING)
        assertEquals(PhoneCall.NONE, door.bar.call)
        androidAutoRuns()
        for (button in listOf(BarButton.HOME, BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)) {
            door.press(button)
            door.calls = rings
            assertEquals(button.log, PhoneCall.RINGS, door.bar.call)
            assertNull("a ring has no time", door.bar.timedCall)
            door.calls = runs
            assertEquals(button.log, PhoneCall.RUNS, door.bar.call)
            door.calls = CallLook.NONE
            assertEquals(button.log, PhoneCall.NONE, door.bar.call)
        }
    }

    @Test
    fun `a call never changes the page in front`() {
        androidAutoRuns()
        door.press(BarButton.MAPS)
        lines.clear()
        for (look in listOf(rings, runs, CallLook.NONE)) {
            door.calls = look
            assertFalse(door.open)
            assertEquals(BarButton.MAPS, door.bar.chosen)
        }
        door.press(BarButton.HOME)
        for (look in listOf(rings, runs, CallLook.NONE)) {
            door.calls = look
            assertTrue(door.open)
            assertEquals(BarButton.HOME, door.bar.chosen)
        }
        assertEquals(listOf("Home opens: home button"), lines)
        assertEquals(listOf("maps"), asked)
    }

    // --- Settings (#263) ---

    @Test
    fun `the Settings card opens Settings in the place of Home, and the Home button goes back`() {
        androidAutoRuns()
        door.openSettings()
        assertFalse("only from Home", door.open || door.settings)
        door.press(BarButton.HOME)
        lines.clear()
        door.openSettings()
        assertTrue(door.open && door.settings)
        assertEquals(BarButton.HOME, door.bar.chosen)
        door.press(BarButton.HOME)
        assertTrue(door.open)
        assertFalse(door.settings)
        assertEquals(listOf("Settings opens: Settings card", "Settings closes: home button"), lines)
    }

    @Test
    fun `Maps, Music and Phone leave Settings as they leave Home, and the next Home is Home`() {
        androidAutoRuns()
        for (button in listOf(BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)) {
            door.press(BarButton.HOME)
            door.openSettings()
            door.press(button)
            assertFalse(door.open || door.settings)
            assertEquals(button, door.bar.chosen)
            assertEquals("Settings closes: ${button.log} button", lines.last())
        }
        door.exitIcon()
        assertTrue(door.open)
        assertFalse(door.settings)
    }

    @Test
    fun `Settings works before Android Auto runs and stays when its state changes`() {
        door.withoutAndroidAuto(CarScreen.STARTING)
        door.openSettings()
        door.withoutAndroidAuto(CarScreen.WAITING)
        assertTrue(door.settings)
        door.press(BarButton.MUSIC)
        assertFalse("the music buttons stand on Home", door.settings)
        assertTrue(door.open)
        door.openSettings()
        door.withAndroidAuto(session)
        assertFalse("a new session comes to the front", door.open || door.settings)
    }

    @Test
    fun `a new picture size and a late exit icon leave Settings as it is`() {
        androidAutoRuns()
        door.press(BarButton.HOME)
        door.openSettings()
        door.withAndroidAuto(session)
        door.exitIcon()
        assertTrue(door.settings)
    }

    @Test
    fun `without our bar, Settings does not open, and an open one goes back to Home`() {
        door.withoutAndroidAuto(CarScreen.WAITING)
        door.openSettings()
        door.hasBar = false
        assertTrue(door.open)
        assertFalse(door.settings)
        door.openSettings()
        assertFalse(door.settings)
        door.hasBar = true
        door.openSettings()
        assertTrue(door.settings)
    }

    @Test
    fun `on Settings the bar shows the time, the cover and the time of a call`() {
        androidAutoRuns()
        door.press(BarButton.HOME)
        door.openSettings()
        door.calls = runs
        assertTrue(door.bar.timeShows && door.bar.coverMayShow)
        assertSame("no card and no strip shows the call here", runs.call, door.bar.timedCall)
        assertNull(door.strip)
        door.calls = rings
        assertNull(door.bar.timedCall)
        assertTrue("a call never changes the page", door.settings)
        door.calls = runs
        door.press(BarButton.HOME)
        assertNull("Home has the call card", door.bar.timedCall)
    }
}
