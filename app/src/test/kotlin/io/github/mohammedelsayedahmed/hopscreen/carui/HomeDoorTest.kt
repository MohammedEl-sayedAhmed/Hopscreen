package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
