package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog.Music
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #233: when the app says that the car stops the music because its Bluetooth connected after the cable. The events come in the orders of the
 * real sessions of December 2026, with made-up times. The time is in milliseconds after the link opened.
 */
class LateBluetoothTest {
    private var busy = false
    private var pageOpen = true
    private val stoppedAt = mutableListOf<Long>()
    private val lines = mutableListOf<String>()
    private var now = OPENED

    private val rules = LateBluetooth(
        openedAt = OPENED,
        busy = { busy },
        pageOpen = { pageOpen },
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

    private fun lateBluetooth() {
        btAddr(8_500, 0)
        a2dpUp(8_800)
    }

    // --- the sign of a late connection ---

    private fun lateLines() = lines.filter { it.startsWith("late bluetooth: the car's Bluetooth connected late") }

    @Test
    fun `0 before A2DP is a late connection, sure 1 s after A2DP`() {
        btAddr(8_500, 0)
        a2dpUp(8_800)
        at(9_799)
        assertEquals(emptyList<String>(), lines)
        at(9_800)
        assertEquals(
            listOf("late bluetooth: the car's Bluetooth connected late: A2DP came up at 8.8 s and NeedAutoConnect 0 came at 8.5 s"),
            lines,
        )
        at(60_000)
        assertEquals(1, lines.size)
    }

    @Test
    fun `0 after A2DP, and a 1 before both, is a late connection too`() {
        btAddr(300, 1)
        a2dpUp(12_000)
        btAddr(13_200, 0)
        at(14_199)
        assertEquals(0, lateLines().size)
        at(14_200)
        assertEquals(1, lateLines().size)
    }

    @Test
    fun `a 1 from the opened page after both changes nothing`() {
        lateBluetooth()
        btAddr(9_300, 1)
        btAddr(17_100, 1)
        at(300_000)
        assertEquals(1, lateLines().size)
    }

    @Test
    fun `a link with only 1, with no late output, or with no number has no late connection`() {
        btAddr(300, 1)
        btAddr(8_500, 0) // The output was there before the link opened.
        a2dpDown(10_000)
        btAddr(11_000, null)
        a2dpUp(11_500)
        btAddr(20_000, 1)
        at(300_000)
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `each new rise of A2DP needs its own 0, and one 0 counts one time`() {
        lateBluetooth()
        a2dpUp(50_000) // A second output beside the first.
        at(60_000)
        assertEquals("no new 0", 1, lateLines().size)
        a2dpDown(100_000)
        a2dpUp(110_000)
        btAddr(110_500, 0)
        btAddr(112_000, 0)
        at(200_000)
        assertEquals("a new rise with its own 0", 2, lateLines().size)
        a2dpDown(300_000)
        a2dpUp(310_000)
        at(400_000)
        assertEquals("a new rise does not count the old 0", 2, lateLines().size)
    }

    @Test
    fun `A2DP that goes away inside the second is no late connection`() {
        lateBluetooth()
        a2dpDown(9_200)
        at(60_000)
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `during a call the judging waits for its end`() {
        busy = true
        lateBluetooth()
        at(65_300)
        assertEquals(0, lateLines().size)
        busy = false
        at(66_300)
        assertEquals(1, lateLines().size)
    }

    // --- the music ---

    @Test
    fun `music that stops by itself asks for the notice`() {
        lateBluetooth()
        play(38_700)
        pause(39_400)
        at(41_399)
        assertEquals(emptyList<Long>(), stoppedAt)
        at(60_000)

        assertEquals(listOf(41_400L), stoppedAt)
        assertEquals("late bluetooth: music stopped by itself after 0.7 s", lines.last())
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
        assertEquals(1, lines.size) // The late connection.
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
    fun `a run that starts right after the late connection asks nothing`() {
        lateBluetooth()
        play(14_799)
        pause(16_000)
        at(60_000)

        assertEquals(emptyList<Long>(), stoppedAt)
        assertEquals("late bluetooth: music stopped after 1.2 s, not counted: it started less than 5 s after the late connection was sure", lines.last())
    }

    @Test
    fun `music that stopped before the late connection was sure does not count`() {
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
    fun `music that ran through the late connection counts its 15 s from there, one line only`() {
        play(4_100)
        lateBluetooth()
        at(24_799)
        assertEquals(1, lines.size)
        at(24_800)
        assertEquals("late bluetooth: music played for 15 s", lines.last())
        pause(30_000)
        play(31_000)
        at(90_000)

        assertEquals(2, lines.size)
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
        play(30_000)
        pause(31_000)
        at(60_000)

        assertTrue(lines.toString(), lines.size == 2 && lines.all { it.startsWith("late bluetooth: ") })
    }

    private companion object {
        const val OPENED = 5_000_000L
    }
}
