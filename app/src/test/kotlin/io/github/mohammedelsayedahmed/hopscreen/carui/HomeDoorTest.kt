package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDoorTest {

    private val lines = mutableListOf<String>()
    private val door = HomeDoor { lines += it }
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
}
