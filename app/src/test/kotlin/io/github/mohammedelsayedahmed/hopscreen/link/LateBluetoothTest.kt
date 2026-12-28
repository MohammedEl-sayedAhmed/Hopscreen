package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog.Music
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #233: what the app does when the car's Bluetooth connects after the cable. The events come in the orders of the
 * real sessions of December 2026, with made-up times. The time is in milliseconds after the link opened.
 */
class LateBluetoothTest {
    private var switchOn = true
    private var busy = false
    private var pageOpen = true
    private val sentAt = mutableListOf<Long>()
    private val stoppedAt = mutableListOf<Long>()
    private val lines = mutableListOf<String>()
    private var now = OPENED

    private val rules = LateBluetooth(
        openedAt = OPENED,
        repairOn = { switchOn },
        busy = { busy },
        pageOpen = { pageOpen },
        sendAppStatus = { sentAt += now - OPENED },
        musicStopped = { stoppedAt += now - OPENED },
        log = { lines += it },
    )

    /** Lets the time run to [ms] with every tick on its time, as the watch does, then plays [event]. */
    private fun at(ms: Long, event: (Long) -> Unit = {}) {
        while (true) {
            val due = rules.nextDue() ?: break
            if (due > OPENED + ms) break
            now = maxOf(now, due)
            rules.tick(now)
        }
        now = OPENED + ms
        event(now)
    }

    private fun a2dpUp(ms: Long) = at(ms) { rules.a2dpUp(it) }
    private fun a2dpDown(ms: Long) = at(ms) { rules.a2dpDown() }
    private fun btAddr(ms: Long, needAutoConnect: Int?) = at(ms) { rules.carBluetooth(needAutoConnect, it) }
    private fun play(ms: Long) = at(ms) { rules.music(Music.PLAYING, it) }
    private fun pause(ms: Long) = at(ms) { rules.music(Music.PAUSED, it) }
    private fun stopped(ms: Long) = at(ms) { rules.music(Music.STOPPED, it) }
    private fun touch(ms: Long) = at(ms) { rules.carTouch() }

    /** The car's answer to an AppStatus, as at a normal start. */
    private fun carStartsAgain(ms: Long) {
        at(ms) { rules.carInfo() }
        at(ms + 200) { rules.videoStart(it) }
    }

    private fun lateBluetooth() {
        btAddr(8_500, 0)
        a2dpUp(8_800)
    }

    // --- the second AppStatus ---

    @Test
    fun `late Bluetooth at the start - 0 before A2DP - sends AppStatus 1 s after A2DP`() {
        btAddr(8_500, 0)
        a2dpUp(8_800)
        at(9_799)
        assertEquals(emptyList<Long>(), sentAt)
        at(60_000)

        assertEquals(listOf(9_800L), sentAt)
        assertTrue(
            lines.first(),
            lines.first() == "late bluetooth: AppStatus goes out again 9.8 s after the link opened: " +
                "A2DP came up at 8.8 s and NeedAutoConnect 0 came at 8.5 s",
        )
    }

    @Test
    fun `0 after A2DP, and a 1 before both - sends AppStatus 1 s after the 0`() {
        btAddr(300, 1)
        a2dpUp(12_000)
        btAddr(13_200, 0)
        at(60_000)

        assertEquals(listOf(14_200L), sentAt)
    }

    @Test
    fun `a 1 from the opened page after both does not stop it and does not send again`() {
        lateBluetooth()
        btAddr(9_300, 1)
        carStartsAgain(9_900)
        btAddr(17_100, 1)
        at(300_000)

        assertEquals(listOf(9_800L), sentAt)
    }

    @Test
    fun `a session with only 1 sends nothing`() {
        btAddr(300, 1)
        a2dpUp(6_000)
        btAddr(20_000, 1)
        at(300_000)

        assertEquals(emptyList<Long>(), sentAt)
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `a 0 with the output there since before the link opened sends nothing`() {
        btAddr(8_500, 0)
        at(60_000)

        assertEquals(emptyList<Long>(), sentAt)
    }

    @Test
    fun `a value that is not a number counts as nothing`() {
        btAddr(8_500, null)
        a2dpUp(8_800)
        at(60_000)

        assertEquals(emptyList<Long>(), sentAt)
    }

    @Test
    fun `Bluetooth lost and back in the middle - two 0 - sends one time`() {
        btAddr(21_000, 1)
        a2dpDown(2_574_800)
        btAddr(2_592_800, 0)
        a2dpUp(2_599_900)
        btAddr(2_599_950, 0)
        btAddr(2_602_000, 0)
        at(2_700_000)

        assertEquals(listOf(2_600_900L), sentAt)
    }

    @Test
    fun `each new rise of A2DP with its own 0 sends one time`() {
        lateBluetooth()
        carStartsAgain(9_900)
        a2dpDown(100_000)
        a2dpUp(110_000)
        btAddr(110_500, 0)
        at(200_000)

        assertEquals(listOf(9_800L, 111_500L), sentAt)
    }

    @Test
    fun `a new rise of A2DP does not count the old 0`() {
        lateBluetooth()
        a2dpDown(100_000)
        a2dpUp(110_000)
        btAddr(111_200, 1)
        at(200_000)

        assertEquals(listOf(9_800L), sentAt)
    }

    @Test
    fun `one 0 counts for one time only, also when a second output comes up beside the first`() {
        lateBluetooth()
        a2dpUp(100_000)
        at(200_000)
        assertEquals(listOf(9_800L), sentAt)

        btAddr(200_500, 0)
        at(300_000)
        assertEquals(listOf(9_800L, 201_500L), sentAt)
    }

    @Test
    fun `A2DP that goes away inside the second sends nothing`() {
        lateBluetooth()
        a2dpDown(9_200)
        at(60_000)

        assertEquals(emptyList<Long>(), sentAt)
    }

    @Test
    fun `a call holds AppStatus back until it ends`() {
        busy = true
        lateBluetooth()
        at(65_300)
        assertEquals(emptyList<Long>(), sentAt)
        busy = false
        at(120_000)

        assertEquals(1, sentAt.size)
        assertTrue("at most 1 s after the call: $sentAt", sentAt.single() in 65_300L..66_300L)
        assertEquals("one line for the whole wait", 1, lines.count { it == "late bluetooth: AppStatus waits: a call or the assistant is on" })
    }

    @Test
    fun `with the switch off nothing is sent, and the log says what would have been`() {
        switchOn = false
        lateBluetooth()
        at(60_000)

        assertEquals(emptyList<Long>(), sentAt)
        assertEquals(
            listOf(
                "late bluetooth: the switch is off. AppStatus would go out again 9.8 s after the link opened: " +
                    "A2DP came up at 8.8 s and NeedAutoConnect 0 came at 8.5 s",
            ),
            lines,
        )
    }

    // --- the answer of the car ---

    @Test
    fun `the log says that the car repeated its start messages`() {
        lateBluetooth()
        carStartsAgain(9_900)
        at(60_000)

        assertEquals("late bluetooth: the car repeated its start messages, 0.3 s after AppStatus", lines[1])
        assertEquals(2, lines.size)
    }

    @Test
    fun `the log says that no answer came`() {
        lateBluetooth()
        at(12_799)
        assertEquals(1, lines.size)
        at(60_000)

        assertEquals("late bluetooth: no answer in 3 s", lines[1])
        assertEquals(2, lines.size)
    }

    @Test
    fun `the log says that only a part of the start messages came`() {
        lateBluetooth()
        at(9_900) { rules.carInfo() }
        at(60_000)

        assertEquals("late bluetooth: the car sent CAR_INFO again, but no VIDEO_CTRL in 3 s", lines[1])
    }

    @Test
    fun `the first start messages of the link are not an answer`() {
        at(20) { rules.carInfo() }
        at(200) { rules.videoStart(it) }
        at(60_000)

        assertEquals(emptyList<String>(), lines)
    }

    // --- the music ---

    @Test
    fun `music that stops by itself asks for the notice`() {
        lateBluetooth()
        carStartsAgain(9_900)
        play(38_700)
        pause(39_400)
        at(41_399)
        assertEquals(emptyList<Long>(), stoppedAt)
        at(60_000)

        assertEquals(listOf(41_400L), stoppedAt)
        assertEquals("late bluetooth: music stopped by itself after 0.7 s", lines.last())
    }

    @Test
    fun `it asks with the switch off too`() {
        switchOn = false
        lateBluetooth()
        play(38_700)
        pause(39_400)
        at(60_000)

        assertEquals(listOf(41_400L), stoppedAt)
    }

    @Test
    fun `music that stops in the 12th second still counts, later does not`() {
        lateBluetooth()
        play(30_000)
        pause(42_000)
        at(50_000)
        assertEquals(1, stoppedAt.size)
        play(60_000)
        pause(72_001)
        at(90_000)

        assertEquals(1, stoppedAt.size)
    }

    @Test
    fun `a tap that starts the music is no pause by the driver`() {
        lateBluetooth()
        touch(38_500)
        play(38_700)
        pause(38_900)
        at(60_000)

        assertEquals(1, stoppedAt.size)
    }

    @Test
    fun `a touch between the start and the stop is a pause by the driver`() {
        lateBluetooth()
        play(38_700)
        touch(41_000)
        pause(41_200)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music stopped after 2.5 s, not counted: the driver touched the car's screen", lines.last())
    }

    @Test
    fun `the touch of an earlier run does not count for the next one`() {
        lateBluetooth()
        play(30_000)
        touch(31_000)
        pause(31_100)
        play(40_000)
        pause(40_300)
        at(60_000)

        assertEquals(listOf(42_300L), stoppedAt)
    }

    @Test
    fun `a call that stops the music asks nothing`() {
        lateBluetooth()
        play(30_000)
        busy = true
        pause(34_000)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
    }

    @Test
    fun `a call that Android Auto reports just after the pause asks nothing`() {
        lateBluetooth()
        play(30_000)
        pause(34_000)
        at(34_500) { busy = true }
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music stopped after 4.0 s, not counted: a call or the assistant is on", lines.last())
    }

    @Test
    fun `the short stop between two songs is no stop`() {
        lateBluetooth()
        play(30_000)
        stopped(33_000)
        play(34_600)
        at(44_999)
        assertEquals(2, lines.size) // AppStatus and "no answer"
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music played for 15 s", lines.last())
    }

    @Test
    fun `a pause by the driver just after a new song began is no stop by the car`() {
        lateBluetooth()
        play(30_000)
        stopped(210_000)
        play(210_400)
        pause(215_400)
        at(300_000)

        assertEquals(emptyList<Long>(), stoppedAt)
    }

    @Test
    fun `two songs are one run, so a stop in the second one counts from the first start`() {
        lateBluetooth()
        play(30_000)
        stopped(30_500)
        play(31_000)
        pause(33_000)
        at(60_000)

        assertEquals(listOf(35_000L), stoppedAt)
        assertEquals("late bluetooth: music stopped by itself after 3.0 s", lines.last())
    }

    @Test
    fun `after PAUSED, or 2 s after STOPPED, a new run starts`() {
        lateBluetooth()
        play(30_000)
        pause(50_000)
        play(50_400)
        pause(51_000)
        at(60_000)
        assertEquals(listOf(53_000L), stoppedAt)

        play(70_000)
        stopped(90_000)
        play(92_000)
        pause(93_000)
        at(100_000)
        assertEquals(listOf(53_000L, 95_000L), stoppedAt)
    }

    @Test
    fun `a run between 12 and 15 s leaves a line in the log`() {
        lateBluetooth()
        play(30_000)
        pause(43_500)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music stopped after 13.5 s, not counted: it played longer than 12 s", lines.last())
    }

    @Test
    fun `the car's pause before its page is open asks nothing`() {
        pageOpen = false
        lateBluetooth()
        play(25_700)
        pause(26_800)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music stopped after 1.1 s, not counted: the car did not show the picture yet", lines.last())
    }

    @Test
    fun `a run that starts right after the repair asks nothing`() {
        lateBluetooth()
        play(14_799)
        pause(16_000)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music stopped after 1.2 s, not counted: it started less than 5 s after the repair time", lines.last())
    }

    @Test
    fun `music that stopped before the repair says nothing about it`() {
        play(4_100)
        a2dpUp(12_000)
        btAddr(13_200, 0)
        pause(13_300)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
    }

    @Test
    fun `no music, no notice`() {
        lateBluetooth()
        at(3_600_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertNull(rules.nextDue())
    }

    @Test
    fun `short music in a session with only 1 asks nothing and logs nothing`() {
        btAddr(300, 1)
        play(30_000)
        pause(31_000)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `each stop by itself is reported, the notice class keeps it to one notice`() {
        lateBluetooth()
        play(38_700)
        pause(38_800)
        play(51_000)
        pause(51_200)
        at(60_000)

        assertEquals(listOf(40_800L, 53_200L), stoppedAt)
    }

    @Test
    fun `music that ran through the repair counts its 15 s from the repair, one line only`() {
        play(4_100)
        lateBluetooth()
        carStartsAgain(9_900)
        at(24_799)
        assertEquals(2, lines.size)
        at(24_800)
        assertEquals("late bluetooth: music played for 15 s", lines.last())
        pause(30_000)
        play(31_000)
        at(90_000)

        assertEquals(3, lines.size)
    }

    @Test
    fun `a new Android Auto connection forgets the run`() {
        lateBluetooth()
        play(30_000)
        at(31_000) { rules.music(null, it) }
        pause(31_500)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
    }

    @Test
    fun `every line starts with the same words`() {
        lateBluetooth()
        carStartsAgain(9_900)
        play(30_000)
        pause(31_000)
        at(60_000)

        assertTrue(lines.toString(), lines.size == 3 && lines.all { it.startsWith("late bluetooth: ") })
    }

    private companion object {
        const val OPENED = 5_000_000L
    }
}
