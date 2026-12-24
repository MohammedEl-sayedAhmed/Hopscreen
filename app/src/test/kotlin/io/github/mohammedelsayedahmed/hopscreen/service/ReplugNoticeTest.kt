package io.github.mohammedelsayedahmed.hopscreen.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplugNoticeTest {

    @Test
    fun theDriveOfTheIssueAsksForANewPlugIn() {
        // The drive log of the issue: the kept start came 19.5 s after the plug-in, the car answered the first messages
        // and then went silent, and the write watchdog closed the session before the car showed the picture.
        assertTrue(ReplugNotice.isLateStart(19_514))
        assertTrue(ReplugNotice.shouldAsk(lateStart = true, transportFailure = true, carShowedPicture = false, alreadyAsked = false))
    }

    @Test
    fun aLateStartThatTheCarTakesAsksNothing() {
        // A drive log of 2026-12-22: the kept start came 5.5 s late, and the car showed the picture 0.4 s later.
        assertTrue(ReplugNotice.isLateStart(5_566))
        assertFalse(ReplugNotice.shouldAsk(lateStart = true, transportFailure = false, carShowedPicture = true, alreadyAsked = false))
        // A link that showed the picture and failed later is a different fault: the restarts can bring it back.
        assertFalse(ReplugNotice.shouldAsk(lateStart = true, transportFailure = true, carShowedPicture = true, alreadyAsked = false))
    }

    @Test
    fun aStartAtThePlugInIsNotLate() {
        // The drive logs: the accessory opened 0.03 to 0.78 s after the plug-in when Android took the start at once.
        assertFalse(ReplugNotice.isLateStart(0))
        assertFalse(ReplugNotice.isLateStart(780))
        assertFalse(ReplugNotice.isLateStart(ReplugNotice.LATE_START_MS - 1))
        assertTrue(ReplugNotice.isLateStart(ReplugNotice.LATE_START_MS))
    }

    @Test
    fun aStartWithNoPlugInTimeIsNotLate() {
        // A restart inside the service or a start from an older intent has no plug-in time.
        assertFalse(ReplugNotice.isLateStart(-1))
    }

    @Test
    fun aFailureAfterAStartOnTimeAsksNothing() {
        // The car can end a session that started on time, for example when it turns off; the restarts handle it.
        assertFalse(ReplugNotice.shouldAsk(lateStart = false, transportFailure = true, carShowedPicture = false, alreadyAsked = false))
    }

    @Test
    fun aCleanEndAsksNothing() {
        // The driver tapped Stop, or the cable came out.
        assertFalse(ReplugNotice.shouldAsk(lateStart = true, transportFailure = false, carShowedPicture = false, alreadyAsked = false))
    }

    @Test
    fun theNoticeShowsOnceForEachPlugIn() {
        // The restarts on the same plug-in end with the same watchdog: one notice is enough.
        assertFalse(ReplugNotice.shouldAsk(lateStart = true, transportFailure = true, carShowedPicture = false, alreadyAsked = true))
    }
}
