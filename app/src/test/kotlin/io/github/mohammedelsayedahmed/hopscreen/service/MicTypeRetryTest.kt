package io.github.mohammedelsayedahmed.hopscreen.service

import android.content.pm.ServiceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicTypeRetryTest {
    // The case from the issue: Android 17 (SDK 37), microphone permission granted, the service runs with connectedDevice only.
    private val connectedOnly = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    private val unlockedInFront = MicTypeRetry.State(
        sdkInt = 37, micGranted = true, currentTypes = connectedOnly, activityInFront = true, keyguardLocked = false,
        appOnTop = true,
    )
    private val lockedAtPlugIn = unlockedInFront.copy(activityInFront = false, keyguardLocked = true, appOnTop = false)
    private val resumedBehindTheLockScreen = lockedAtPlugIn.copy(activityInFront = true)
    private val shownOverTheLockScreen = resumedBehindTheLockScreen.copy(appOnTop = true)

    private fun refused() = MicTypeRetry().apply { refusedAtStart() }

    @Test
    fun asksOnceWhenTheUserUnlocksWithTheAppInFront() {
        val retry = refused()
        assertFalse(retry.take(lockedAtPlugIn))
        assertTrue(retry.take(unlockedInFront))
        // A refusal of that call must not lead to another call: the next resume does nothing.
        assertFalse(retry.take(unlockedInFront))
    }

    @Test
    fun anActivityResumedBehindTheLockScreenDoesNotUseTheOneCall() {
        val retry = refused()
        // The log of the issue: MainActivity resumed 13 ms before "phone unlocked".
        assertFalse(retry.take(resumedBehindTheLockScreen))
        assertTrue(retry.take(unlockedInFront))
    }

    @Test
    fun anActivityOverTheLockScreenAsksWithNoUnlock() {
        // Without the type, Android Auto's assistant hears silence for the whole drive on a locked phone.
        val retry = refused()
        assertTrue(retry.take(shownOverTheLockScreen))
        assertFalse(retry.take(unlockedInFront))
    }

    @Test
    fun aPhoneThatIgnoresTheScreenOverTheLockScreenKeepsTheCallForTheUnlock() {
        // Xiaomi's "Show on Lock screen" switch is off: the activity stays behind the lock screen.
        val retry = refused()
        assertFalse(retry.take(resumedBehindTheLockScreen))
        assertTrue(retry.take(unlockedInFront))
    }

    @Test
    fun aServiceOnTopWithNoAppScreenDoesNotAsk() {
        assertFalse(MicTypeRetry.canAsk(shownOverTheLockScreen.copy(activityInFront = false)))
    }

    @Test
    fun unlockingToAnotherAppWaitsForAnAppScreen() {
        val retry = refused()
        assertFalse(retry.take(unlockedInFront.copy(activityInFront = false)))
        assertTrue(retry.take(unlockedInFront))
    }

    @Test
    fun asksOnlyAfterARefusedStart() {
        assertFalse(MicTypeRetry().take(unlockedInFront))
    }

    @Test
    fun aLaterStartWithTheMicrophoneCancelsTheCall() {
        val retry = refused()
        retry.startedWithMic()
        assertFalse(retry.take(unlockedInFront))
    }

    @Test
    fun aStoppingServiceNeverAsks() {
        val retry = refused()
        retry.clear()
        assertFalse(retry.take(unlockedInFront))
    }

    @Test
    fun eachRefusedStartGetsItsOwnCall() {
        val retry = refused()
        assertTrue(retry.take(unlockedInFront))
        retry.refusedAtStart()
        assertTrue(retry.take(unlockedInFront))
    }

    @Test
    fun asksOnlyWhenTheMicrophoneTypeIsMissingAndAllowed() {
        assertTrue(MicTypeRetry.canAsk(unlockedInFront))
        // A wireless start on Android 12 keeps its location type; the call adds the microphone to it.
        assertTrue(MicTypeRetry.canAsk(unlockedInFront.copy(sdkInt = 31,
            currentTypes = connectedOnly or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)))
        assertFalse(MicTypeRetry.canAsk(unlockedInFront.copy(
            currentTypes = connectedOnly or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)))
        assertFalse(MicTypeRetry.canAsk(unlockedInFront.copy(micGranted = false)))
        // Android 10 has no microphone type.
        assertFalse(MicTypeRetry.canAsk(unlockedInFront.copy(sdkInt = 29)))
        assertTrue(MicTypeRetry.canAsk(unlockedInFront.copy(sdkInt = 30)))
        // A service out of the foreground reports no type at all; it is never put back.
        assertFalse(MicTypeRetry.canAsk(unlockedInFront.copy(currentTypes = 0)))
    }
}
