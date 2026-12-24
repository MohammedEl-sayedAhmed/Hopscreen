package io.github.mohammedelsayedahmed.hopscreen.service

import io.github.mohammedelsayedahmed.hopscreen.service.LockScreenAccess.State
import org.junit.Assert.assertEquals
import org.junit.Test

class LockScreenAccessTest {

    private fun xiaomi(mode: Int) = LockScreenAccess.state("Xiaomi") { mode }

    @Test
    fun aNewAppOnAXiaomiPhoneIsOff() {
        // Seen on MIUI 14 (Android 12): the app-op of a new install is "ignore", which is mode 1.
        assertEquals(State.OFF, xiaomi(1))
        assertEquals(State.OFF, xiaomi(2))
    }

    @Test
    fun theSwitchTurnedOnIsAllowed() {
        assertEquals(State.ALLOWED, xiaomi(0))
    }

    @Test
    fun aModeThatSaysNeitherIsUnknown() {
        // 3 is "default", 4 is "foreground", and Xiaomi has modes of its own.
        for (mode in listOf(3, 4, 5, -1)) assertEquals("mode $mode", State.UNKNOWN, xiaomi(mode))
    }

    @Test
    fun anErrorIsUnknown() {
        assertEquals(State.UNKNOWN, LockScreenAccess.state("Xiaomi") { throw NoSuchMethodException("checkOpNoThrow") })
        assertEquals(State.UNKNOWN, LockScreenAccess.state("Xiaomi") { throw IllegalArgumentException("Bad operation #10020") })
    }

    @Test
    fun itReadsTheShowOnLockScreenSwitch() {
        var asked = 0
        LockScreenAccess.state("Xiaomi") { op -> asked = op; 0 }
        assertEquals(10020, asked)
    }

    @Test
    fun anotherMakerIsNeverAsked() {
        for (maker in listOf("Google", "samsung", "", null)) {
            assertEquals("$maker", State.NOT_XIAOMI, LockScreenAccess.state(maker) { error("asked $maker") })
        }
    }

    @Test
    fun theXiaomiBrandsCountAsXiaomi() {
        for (maker in listOf("Xiaomi", "XIAOMI", "Redmi", "POCO")) {
            assertEquals(maker, State.OFF, LockScreenAccess.state(maker) { 1 })
        }
    }
}
