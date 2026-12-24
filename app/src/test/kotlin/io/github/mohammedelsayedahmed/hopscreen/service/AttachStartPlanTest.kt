package io.github.mohammedelsayedahmed.hopscreen.service

import io.github.mohammedelsayedahmed.hopscreen.service.AttachStartPlan.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachStartPlanTest {

    @Test
    fun aStartThatAndroidTakesAtOnceShowsNothingOverTheLockScreen() {
        // 21 of the 24 plug-ins with a locked phone in the drive logs: the start was taken in the attach event.
        assertEquals(Step.DONE, AttachStartPlan.next(cableStartKept = false, overLockScreen = false, waitedMs = 0))
    }

    @Test
    fun aRefusedStartShowsTheScreenOverTheLockScreen() {
        // The case of #158: Android refused the start behind the lock screen and the app kept it.
        assertEquals(Step.SHOW_OVER_LOCK_SCREEN, AttachStartPlan.next(cableStartKept = true, overLockScreen = false, waitedMs = 0))
    }

    @Test
    fun theScreenTriesAgainWhileItWaitsOverTheLockScreen() {
        assertEquals(Step.TRY_AGAIN, AttachStartPlan.next(cableStartKept = true, overLockScreen = true, waitedMs = 0))
        assertEquals(Step.TRY_AGAIN, AttachStartPlan.next(cableStartKept = true, overLockScreen = true, waitedMs = AttachStartPlan.GIVE_UP_MS - 1))
    }

    @Test
    fun theScreenClosesWhenTheKeptStartIsMadeOverTheLockScreen() {
        assertEquals(Step.DONE, AttachStartPlan.next(cableStartKept = false, overLockScreen = true, waitedMs = 400))
    }

    @Test
    fun theScreenGivesUpAndLeavesTheKeptStartForTheUnlock() {
        // A phone that does not let the screen show over the lock screen: the #145 path stays.
        assertEquals(Step.GIVE_UP, AttachStartPlan.next(cableStartKept = true, overLockScreen = true, waitedMs = AttachStartPlan.GIVE_UP_MS))
        assertEquals(Step.GIVE_UP, AttachStartPlan.next(cableStartKept = true, overLockScreen = true, waitedMs = 60_000))
    }

    @Test
    fun theScreenGivesUpLongBeforeTheCarStopsServingTheLink() {
        // The car took a start 5.5 s after the plug-in and lost one 19.5 s after it. The tries end well before both.
        assertEquals(true, AttachStartPlan.GIVE_UP_MS < 5_500)
        assertEquals(true, AttachStartPlan.RETRY_MS < AttachStartPlan.GIVE_UP_MS)
    }
}
