package io.github.mohammedelsayedahmed.hopscreen.service

import io.github.mohammedelsayedahmed.hopscreen.link.QdTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplugNoticeTest {
    /** The reason in the notice that shows now; null when none shows. */
    private var showing: String? = null
    private var shown = 0
    private val notice = ReplugNotice(show = { showing = it; shown++ }, takeAway = { showing = null })

    // The reasons that the service got in the drive logs.
    private val stuckWrite = "watchdog: a write has been stuck for 10s"
    private val unplugWhileReading = "read failed: read failed: EIO (I/O error)"
    private val unplugWhileWriting = "write failed: write failed: ENODEV (No such device)"

    @Test
    fun theDriveOfTheIssueAsksForANewPlugIn() {
        // The drive log of the issue: the kept start came 19.5 s after the plug-in, the car answered the first messages
        // and then went silent, and the write watchdog closed the session before the car showed the picture.
        notice.cableStarted(19_514)
        notice.sessionEnded(stuckWrite)
        assertEquals(stuckWrite, showing)
    }

    @Test
    fun eachReasonOfTheWatchdogAsksForANewPlugIn() {
        val silentCar = QdTransport.watchdog(60_000, startedAt = 0, lastReadAt = 45_000, carSpoke = true, carInfo = true, writeSince = 0)
        val stuckCar = QdTransport.watchdog(60_000, startedAt = 0, lastReadAt = 54_000, carSpoke = true, carInfo = true, writeSince = 49_000)
        val noAnswer = QdTransport.watchdog(12_000, startedAt = 0, lastReadAt = 0, carSpoke = false, carInfo = false, writeSince = 0)
        for (reason in listOf(silentCar, stuckCar, noAnswer)) {
            notice.cableStarted(19_514)
            notice.sessionEnded(reason!!)
            assertEquals(reason, showing)
        }
    }

    @Test
    fun aLateStartThatTheCarTakesAsksNothing() {
        // A drive log of 2026-12-22: the kept start came 5.5 s late, and the car showed the picture 0.4 s later.
        notice.cableStarted(5_566)
        notice.carShowsPicture()
        // A link that showed the picture and failed later is a different fault: the restarts can bring it back.
        notice.sessionEnded(stuckWrite)
        assertEquals(0, shown)
    }

    @Test
    fun aStartAtThePlugInIsNotLate() {
        // The drive logs: the accessory opened 0.01 to 0.63 s after the plug-in event when Android took the start at once.
        assertFalse(ReplugNotice.isLateStart(0))
        assertFalse(ReplugNotice.isLateStart(630))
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
        notice.cableStarted(40)
        notice.sessionEnded(stuckWrite)
        assertEquals(0, shown)
    }

    @Test
    fun aCleanEndAsksNothing() {
        // The driver tapped Stop. An unplug is not a clean end: it fails a read or a write, as in the tests below.
        notice.cableStarted(19_514)
        notice.sessionEnded("stopped by user")
        assertEquals(0, shown)
    }

    @Test
    fun anUnplugIsNotACarThatStopped() {
        // The link works, but Android Auto never opened, so the car showed no picture. The driver pulls the cable.
        for (reason in listOf(unplugWhileReading, unplugWhileWriting)) {
            notice.cableStarted(19_514)
            notice.sessionEnded(reason)
            assertEquals(reason, 0, shown)
            notice.plugInOver()
            assertEquals(reason, 0, shown)
        }
    }

    @Test
    fun theUnplugEventBeforeTheSessionEndAsksNothing() {
        // The phone of the drives reports most unplugs in this order.
        for (reason in listOf(unplugWhileReading, unplugWhileWriting, stuckWrite)) {
            notice.cableStarted(19_514)
            notice.plugInOver()
            notice.sessionEnded(reason)
            assertEquals(reason, 0, shown)
        }
    }

    @Test
    fun theUnplugThatTheNoticeAsksForTakesItAwayInBothOrders() {
        for (detachFirst in listOf(true, false)) {
            shown = 0
            notice.cableStarted(19_514)
            notice.sessionEnded(stuckWrite)
            assertEquals(stuckWrite, showing)
            // The restarted session is open when the driver pulls the cable.
            if (detachFirst) notice.plugInOver()
            notice.sessionEnded(unplugWhileReading)
            if (!detachFirst) notice.plugInOver()
            assertNull("detach first: $detachFirst", showing)
            assertEquals("detach first: $detachFirst", 1, shown)
        }
    }

    @Test
    fun theNoticeShowsOnceForEachPlugIn() {
        // The restarts on the same plug-in end with the same watchdog: one notice is enough.
        notice.cableStarted(19_514)
        repeat(3) { notice.sessionEnded(stuckWrite) }
        assertEquals(1, shown)
        // The next plug-in can ask again.
        notice.cableStarted(19_514)
        assertNull(showing)
        notice.sessionEnded(stuckWrite)
        assertEquals(2, shown)
    }

    @Test
    fun thePictureTakesTheNoticeAway() {
        notice.cableStarted(19_514)
        notice.sessionEnded(stuckWrite)
        notice.carShowsPicture()
        assertNull(showing)
    }
}
