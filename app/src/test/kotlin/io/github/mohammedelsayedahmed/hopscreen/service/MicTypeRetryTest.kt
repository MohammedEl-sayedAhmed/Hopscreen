package io.github.mohammedelsayedahmed.hopscreen.service

import android.content.pm.ServiceInfo
import org.junit.Assert.assertEquals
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

    // --- The location type (#267) ---

    private val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    private val location = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
    private val wantsLocation = unlockedInFront.copy(locationWanted = true)

    @Test
    fun aDriverWhoDoesNotSendTheLocationGetsTheOneCallOfBefore() {
        assertEquals(mic, MicTypeRetry.missing(unlockedInFront))
        assertEquals(LinkServiceTypes.Plan(listOf(connectedOnly or mic), added = 0), MicTypeRetry.plan(unlockedInFront))
        // Also when the service has no location type: nobody wants it.
        assertFalse(MicTypeRetry.canAsk(unlockedInFront.copy(currentTypes = connectedOnly or mic)))
    }

    @Test
    fun theCallAddsTheLocationTogetherWithTheMicrophone() {
        assertEquals(mic or location, MicTypeRetry.missing(wantsLocation))
        // Both first. Then the microphone alone, so that it is not lost because of the location.
        assertEquals(
            LinkServiceTypes.Plan(listOf(connectedOnly or mic or location, connectedOnly or mic), added = location),
            MicTypeRetry.plan(wantsLocation),
        )
    }

    @Test
    fun theCallAddsTheLocationAloneWhenTheMicrophoneIsThereOrNotAllowed() {
        val hasMic = wantsLocation.copy(currentTypes = connectedOnly or mic)
        assertTrue(MicTypeRetry.canAsk(hasMic))
        // A refusal of the location is followed by a call that holds what the service has.
        assertEquals(LinkServiceTypes.Plan(listOf(connectedOnly or mic or location, connectedOnly or mic), added = location), MicTypeRetry.plan(hasMic))
        val noMic = wantsLocation.copy(micGranted = false)
        assertTrue(MicTypeRetry.canAsk(noMic))
        assertEquals(LinkServiceTypes.Plan(listOf(connectedOnly or location, connectedOnly), added = location), MicTypeRetry.plan(noMic))
    }

    @Test
    fun nothingIsMissingWhenTheServiceHoldsBoth() {
        assertFalse(MicTypeRetry.canAsk(wantsLocation.copy(currentTypes = connectedOnly or mic or location)))
    }

    @Test
    fun theLocationWaitsForAnAppScreenInFrontLikeTheMicrophone() {
        val retry = refused()
        assertFalse(retry.take(lockedAtPlugIn.copy(locationWanted = true)))
        assertFalse(retry.take(resumedBehindTheLockScreen.copy(locationWanted = true)))
        assertTrue(retry.take(shownOverTheLockScreen.copy(locationWanted = true)))
        assertFalse(retry.take(wantsLocation))
    }
}
