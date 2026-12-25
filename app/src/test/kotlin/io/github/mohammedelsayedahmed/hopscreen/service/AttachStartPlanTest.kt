package io.github.mohammedelsayedahmed.hopscreen.service

import io.github.mohammedelsayedahmed.hopscreen.service.AttachStartPlan.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachStartPlanTest {

    private fun next(cableStartKept: Boolean, overLockScreen: Boolean, waitedMs: Long, sinceMadeMs: Long = 0, phoneLocked: Boolean = true) =
        AttachStartPlan.next(cableStartKept, overLockScreen, phoneLocked, waitedMs, sinceMadeMs)

    @Test
    fun aStartThatAndroidTakesAtOnceShowsNothingOverTheLockScreen() {
        // 27 of the 30 plug-ins with a locked phone in the drive logs: Android took the start that the attach event made.
        assertEquals(Step.DONE, next(cableStartKept = false, overLockScreen = false, waitedMs = 0))
    }

    @Test
    fun aRefusedStartShowsTheScreenOverTheLockScreen() {
        // The case of #158: Android refused the start behind the lock screen and the app kept it.
        assertEquals(Step.SHOW_OVER_LOCK_SCREEN, next(cableStartKept = true, overLockScreen = false, waitedMs = 0))
    }

    @Test
    fun theScreenTriesAgainWhileItWaitsOverTheLockScreen() {
        assertEquals(Step.TRY_AGAIN, next(cableStartKept = true, overLockScreen = true, waitedMs = 0))
        assertEquals(Step.TRY_AGAIN, next(cableStartKept = true, overLockScreen = true, waitedMs = AttachStartPlan.GIVE_UP_MS - 1))
    }

    @Test
    fun theScreenStaysOverTheLockScreenUntilTheServiceHasTheMicrophone() {
        // Android gives the microphone type only while the app is on top, and the service starts a moment later.
        assertEquals(Step.HOLD, next(cableStartKept = false, overLockScreen = true, waitedMs = 400, sinceMadeMs = 0))
        assertEquals(Step.HOLD, next(cableStartKept = false, overLockScreen = true, waitedMs = 800, sinceMadeMs = AttachStartPlan.HOLD_MS - 1))
        assertEquals(Step.DONE, next(cableStartKept = false, overLockScreen = true, waitedMs = 900, sinceMadeMs = AttachStartPlan.HOLD_MS))
    }

    @Test
    fun theScreenWaitsForTheUnlockWhenThePhoneIgnoresTheRequest() {
        // A Xiaomi phone with "Show on Lock screen" off: the start waits for the unlock, as in #145.
        assertEquals(Step.WAIT_FOR_UNLOCK, next(cableStartKept = true, overLockScreen = true, waitedMs = AttachStartPlan.GIVE_UP_MS))
        assertEquals(Step.WAIT_FOR_UNLOCK, next(cableStartKept = true, overLockScreen = true, waitedMs = 600_000))
    }

    @Test
    fun aWaitingScreenClosesWhenTheKeptStartIsGone() {
        // The cable went out, or the unlock let the start through.
        assertEquals(Step.DONE, next(cableStartKept = false, overLockScreen = true, waitedMs = 600_000, sinceMadeMs = AttachStartPlan.HOLD_MS))
    }

    @Test
    fun theScreenNeverStaysOnAnUnlockedPhone() {
        // It has no content and takes the touches, so it must close even if Android still refuses the start.
        assertEquals(Step.GIVE_UP, next(cableStartKept = true, overLockScreen = true, waitedMs = AttachStartPlan.GIVE_UP_MS, phoneLocked = false))
    }

    @Test
    fun homeDoesNotShowOnALockedPhoneAfterAStartOverTheLockScreen() {
        assertEquals(false, AttachStartPlan.opensHome(overLockScreen = true, phoneLocked = true))
    }

    @Test
    fun homeOpensAfterAStartAtOnceAndAfterTheUnlock() {
        assertEquals(true, AttachStartPlan.opensHome(overLockScreen = false, phoneLocked = true))
        assertEquals(true, AttachStartPlan.opensHome(overLockScreen = false, phoneLocked = false))
        assertEquals(true, AttachStartPlan.opensHome(overLockScreen = true, phoneLocked = false))
    }

    @Test
    fun theScreenGivesUpLongBeforeTheCarStopsServingTheLink() {
        // The car took a start 5.5 s after the plug-in and lost one 19.5 s after it. The tries end well before both.
        assertEquals(true, AttachStartPlan.GIVE_UP_MS < 5_500)
        assertEquals(true, AttachStartPlan.RETRY_MS < AttachStartPlan.GIVE_UP_MS)
    }
}
