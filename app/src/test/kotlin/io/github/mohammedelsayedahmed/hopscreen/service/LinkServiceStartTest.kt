package io.github.mohammedelsayedahmed.hopscreen.service

import android.app.ForegroundServiceStartNotAllowedException
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStart.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

class LinkServiceStartTest {
    // The case from the issue: Android 17 (SDK 37) refuses the start that the attach event asks for on a locked phone.
    private val sdkInt = 37
    private var androidAllows = false
    private var cableIn = true
    private var clock = 1_000L
    private val launched = mutableListOf<String>()
    private val lines = mutableListOf<String>()

    /** Stands for startForegroundService(): it throws the error of the crash while Android refuses. */
    private fun launch(request: String) {
        if (!androidAllows) throw ForegroundServiceStartNotAllowedException("not allowed")
        launched += request
    }

    private val starts = LinkServiceStart(
        launch = ::launch,
        isRefusal = { LinkServiceStart.isRefusedStart(sdkInt, it) },
        log = { lines += it },
        phoneState = { "appInFront=false locked=true screenOn=false importance=325" },
        now = { clock },
        cableAttached = { cableIn },
    )

    private val needed: (Kind) -> Boolean = { true }

    /**
     * A refusal that leaves a test is the crash of the issue, so it fails the test. The rule turns it into a
     * plain failure, because Gradle's test report cannot print the Android stub of the error.
     */
    @get:Rule
    val refusalMustNotEscape = TestRule { test, _ ->
        object : Statement() {
            override fun evaluate() {
                try {
                    test.evaluate()
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    throw AssertionError("a refused start reached the caller: the app would crash")
                }
            }
        }
    }

    @Test
    fun aRefusedCableStartDoesNotCrashAndIsKept() {
        assertFalse(starts.start(Kind.CABLE, "cable-1"))
        assertEquals(Kind.CABLE, starts.pendingKind)
        assertTrue(launched.isEmpty())
    }

    @Test
    fun aStartThatAndroidTakesKeepsNothing() {
        androidAllows = true
        assertTrue(starts.start(Kind.CABLE, "cable-1"))
        assertNull(starts.pendingKind)
        assertEquals(listOf("cable-1"), launched)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun theKeptStartIsMadeOnceWhenAndroidAllowsIt() {
        starts.start(Kind.CABLE, "cable-1")
        androidAllows = true
        assertTrue(starts.retry("app screen in front", needed))
        assertNull(starts.pendingKind)
        // The unlock comes right after the resume: it must not start the session a second time.
        assertFalse(starts.retry("phone unlocked", needed))
        assertEquals(listOf("cable-1"), launched)
    }

    @Test
    fun aRetryThatAndroidRefusesAgainKeepsTheStart() {
        starts.start(Kind.CABLE, "cable-1")
        // The activity resumed behind the lock screen: still refused, and still no crash.
        assertFalse(starts.retry("app screen in front", needed))
        assertEquals(Kind.CABLE, starts.pendingKind)
        androidAllows = true
        assertTrue(starts.retry("phone unlocked", needed))
        assertEquals(listOf("cable-1"), launched)
    }

    @Test
    fun pullingTheCableDropsTheKeptStart() {
        starts.start(Kind.CABLE, "cable-1")
        cableIn = false
        starts.cableRemoved()
        assertNull(starts.pendingKind)
        androidAllows = true
        assertFalse(starts.retry("app screen in front", needed))
        assertTrue(launched.isEmpty())
    }

    @Test
    fun aLateDetachOfAnEarlierPlugInKeepsTheStart() {
        starts.start(Kind.CABLE, "cable-2")
        // Android delivers the detach of the first plug-in after the attach of the second: the cable is in.
        starts.cableRemoved()
        assertEquals(Kind.CABLE, starts.pendingKind)
    }

    @Test
    fun aRetryDropsAKeptCableStartWhenNoCableIsIn() {
        starts.start(Kind.CABLE, "cable-1")
        // The detach event did not drop the start, and the cable is out when the app comes to the front.
        cableIn = false
        androidAllows = true
        assertFalse(starts.retry("app screen in front", needed))
        assertNull(starts.pendingKind)
        assertTrue(launched.isEmpty())
        assertEquals("kept car service start dropped: kind=cable reason=no cable attached trigger=app screen in front", lines.last())
    }

    @Test
    fun aRetryMakesAKeptWirelessStartWithNoCableIn() {
        starts.start(Kind.WIRELESS, "wireless-1")
        cableIn = false
        androidAllows = true
        assertTrue(starts.retry("app screen in front", needed))
        assertEquals(listOf("wireless-1"), launched)
    }

    @Test
    fun aRefusedWirelessStartDoesNotCrashAndIsMadeOnce() {
        assertFalse(starts.start(Kind.WIRELESS, "wireless-1"))
        assertEquals(Kind.WIRELESS, starts.pendingKind)
        androidAllows = true
        assertTrue(starts.retry("app screen in front", needed))
        assertFalse(starts.retry("phone unlocked", needed))
        assertEquals(listOf("wireless-1"), launched)
    }

    @Test
    fun pullingTheCableDoesNotDropAWirelessStart() {
        starts.start(Kind.WIRELESS, "wireless-1")
        cableIn = false
        starts.cableRemoved()
        assertEquals(Kind.WIRELESS, starts.pendingKind)
    }

    @Test
    fun aWirelessStartDoesNotReplaceAKeptCableStart() {
        starts.start(Kind.CABLE, "cable-1")
        // MainActivity.onStart asks for the wireless search right after the attach screen opens it.
        androidAllows = true
        assertFalse(starts.start(Kind.WIRELESS, "wireless-1"))
        assertEquals(Kind.CABLE, starts.pendingKind)
        // The drive log must show why the wireless search did not start.
        assertEquals("wireless start skipped: a cable start is kept", lines.last())
        assertTrue(starts.retry("app screen in front", needed))
        assertEquals(listOf("cable-1"), launched)
    }

    @Test
    fun aCableStartReplacesAKeptWirelessStart() {
        starts.start(Kind.WIRELESS, "wireless-1")
        starts.start(Kind.CABLE, "cable-1")
        assertEquals(Kind.CABLE, starts.pendingKind)
        androidAllows = true
        starts.retry("app screen in front", needed)
        assertEquals(listOf("cable-1"), launched)
    }

    @Test
    fun aNewPlugInThatStartsClearsTheKeptStart() {
        starts.start(Kind.CABLE, "cable-1")
        androidAllows = true
        clock += 30_000
        assertTrue(starts.start(Kind.CABLE, "cable-2"))
        // The session of the new plug-in runs: the kept start of the first one must not start a second session.
        assertFalse(starts.retry("app screen in front", needed))
        assertEquals(listOf("cable-2"), launched)
        assertEquals("kept car service start replaced by a new start: kept=cable new=cable refusals=1 after=30000ms", lines.last())
    }

    @Test
    fun aNewWirelessStartThatAndroidTakesClosesTheKeptOneInTheLog() {
        starts.start(Kind.WIRELESS, "wireless-1")
        clock += 400
        starts.retry("app screen in front", needed)
        // After the unlock, MainActivity.onStart asks for the wireless search before any retry runs.
        androidAllows = true
        clock += 8_000
        assertTrue(starts.start(Kind.WIRELESS, "wireless-2"))
        assertNull(starts.pendingKind)
        assertEquals(listOf("wireless-2"), launched)
        assertEquals(3, lines.size)
        assertEquals("kept car service start replaced by a new start: kept=wireless new=wireless refusals=2 after=8400ms", lines.last())
        assertTrue(lines.none { "wireless-1" in it || "wireless-2" in it })
    }

    @Test
    fun aKeptStartThatIsNotNeededAnyMoreIsDropped() {
        starts.start(Kind.CABLE, "cable-1")
        androidAllows = true
        assertFalse(starts.retry("app screen in front") { false })
        assertNull(starts.pendingKind)
        assertTrue(launched.isEmpty())
    }

    @Test
    fun anotherErrorIsNotCaught() {
        val faulty = LinkServiceStart<String>(
            launch = { throw IllegalStateException("another fault") },
            isRefusal = { LinkServiceStart.isRefusedStart(sdkInt, it) },
            log = { lines += it },
        )
        assertThrows(IllegalStateException::class.java) { faulty.start(Kind.CABLE, "cable-1") }
        assertNull(faulty.pendingKind)
        val insecure = LinkServiceStart<String>(launch = { throw SecurityException("no grant") }, isRefusal = { true }, log = { lines += it })
        assertThrows(SecurityException::class.java) { insecure.start(Kind.WIRELESS, "wireless-1") }
        assertTrue(lines.isEmpty())
    }

    @Test
    fun onlyTheRefusalOfAndroid12AndLaterCounts() {
        val refusal = ForegroundServiceStartNotAllowedException("not allowed")
        assertTrue(LinkServiceStart.isRefusedStart(31, refusal))
        assertTrue(LinkServiceStart.isRefusedStart(37, refusal))
        // Android 10 and 11 do not have the rule.
        assertFalse(LinkServiceStart.isRefusedStart(30, refusal))
        assertFalse(LinkServiceStart.isRefusedStart(37, IllegalStateException("another fault")))
        assertFalse(LinkServiceStart.isRefusedStart(37, SecurityException("no grant")))
    }

    @Test
    fun theLogNamesTheRefusalAndEachRetryOutcomeInOneLine() {
        starts.start(Kind.CABLE, "serial-0123")
        clock += 250
        starts.retry("app screen in front", needed)
        androidAllows = true
        clock += 5_000
        starts.retry("phone unlocked", needed)
        assertEquals(
            listOf(
                "car service start refused by Android: kind=cable appInFront=false locked=true screenOn=false importance=325 -- kept until a screen of the app is in front",
                "kept car service start refused again: kind=cable trigger=app screen in front refusals=2 appInFront=false locked=true screenOn=false importance=325",
                "kept car service start made: kind=cable trigger=phone unlocked after=5250ms refusals=2",
            ),
            lines,
        )
        // The request holds the car's accessory or address: no line may carry it.
        assertTrue(lines.none { "serial-0123" in it })
    }

    @Test
    fun theLogNamesADroppedStartInOneLine() {
        starts.start(Kind.CABLE, "cable-1")
        cableIn = false
        starts.cableRemoved()
        starts.start(Kind.WIRELESS, "wireless-1")
        starts.retry("app screen in front") { false }
        assertEquals(
            listOf(
                "kept car service start dropped: kind=cable reason=cable removed",
                "kept car service start dropped: kind=wireless reason=not needed any more",
            ),
            lines.filter { "dropped" in it },
        )
        assertEquals(4, lines.size)
    }

    @Test
    fun aKeptCableStartIsNeededUntilACableSessionRuns() {
        assertTrue(LinkServiceStart.stillNeeded(Kind.CABLE, ConnectionSnapshot()))
        // The cable wins over a wireless link that came up meanwhile.
        assertTrue(LinkServiceStart.stillNeeded(Kind.CABLE, ConnectionSnapshot(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING)))
        assertFalse(LinkServiceStart.stillNeeded(Kind.CABLE, ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED)))
    }

    @Test
    fun aKeptWirelessStartIsNeededOnlyWhileNoLinkAndNoSearchRuns() {
        assertTrue(LinkServiceStart.stillNeeded(Kind.WIRELESS, ConnectionSnapshot()))
        assertTrue(LinkServiceStart.stillNeeded(Kind.WIRELESS, ConnectionSnapshot(wireless = WirelessPhase.NOT_FOUND)))
        assertFalse(LinkServiceStart.stillNeeded(Kind.WIRELESS, ConnectionSnapshot(link = CarLink.CABLE)))
        assertFalse(LinkServiceStart.stillNeeded(Kind.WIRELESS, ConnectionSnapshot(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING)))
    }
}
