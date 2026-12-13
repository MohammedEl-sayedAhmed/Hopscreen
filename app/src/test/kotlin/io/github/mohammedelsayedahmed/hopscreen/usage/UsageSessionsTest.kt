package io.github.mohammedelsayedahmed.hopscreen.usage

import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import io.github.mohammedelsayedahmed.hopscreen.link.QdTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageSessionsTest {

    private val sessions = UsageSessions()
    private var state = ConnectionSnapshot()
    private val counted = linkedMapOf<WeekCount, Int>()
    private var started = 0

    /** Changes the state as the service and the session do, at [atMs], and keeps what it counts. */
    private fun change(atMs: Long, transform: (ConnectionSnapshot) -> ConnectionSnapshot) {
        state = transform(state)
        val step = sessions.update(state, atMs)
        if (step.linkStarted) started++
        step.counts.forEach { (c, n) -> counted[c] = (counted[c] ?: 0) + n }
    }

    private fun cableQdStart(atMs: Long) = change(atMs) {
        it.copy(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED, accessoryManufacturer = QdTransport.MANUFACTURER)
    }

    private fun stream(atMs: Long) = change(atMs) { it.copy(phase = ConnectionPhase.STREAMING) }
    private fun error(atMs: Long) = change(atMs) { it.copy(phase = ConnectionPhase.ERROR) }
    private fun end(atMs: Long) = change(atMs) { it.copy(link = CarLink.NONE, carShowsPicture = false) }

    @Test
    fun `a QDLink cable session counts the session, its link, its protocol and its time to stream`() {
        cableQdStart(0)
        stream(12_000)
        change(13_000) { it.copy(carShowsPicture = true) }
        error(12_000 + 25 * 60_000L)
        end(12_000 + 25 * 60_000L)
        assertEquals(
            mapOf(
                WeekCount.SESSIONS to 1, WeekCount.SESSIONS_CABLE to 1, WeekCount.SESSIONS_QDLINK to 1,
                WeekCount.TO_STREAM_10_29 to 1, WeekCount.SESSIONS_PICTURE to 1, WeekCount.MINUTES to 25,
            ),
            counted,
        )
        assertEquals(1, started)
    }

    @Test
    fun `a wireless session is a CarbitLink session`() {
        change(0) { it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING, accessoryManufacturer = QdTransport.MANUFACTURER) }
        change(8_000) { it.copy(wireless = WirelessPhase.CONNECTING) }
        stream(45_000)
        end(45_000 + 90_000)
        assertEquals(
            mapOf(
                WeekCount.SESSIONS to 1, WeekCount.SESSIONS_WIRELESS to 1, WeekCount.SESSIONS_CARBITLINK to 1,
                WeekCount.TO_STREAM_30_59 to 1, WeekCount.MINUTES to 2,
            ),
            counted,
        )
    }

    @Test
    fun `a CarbitLink cable session counts as CarbitLink`() {
        change(0) { it.copy(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED, accessoryManufacturer = "Carbit") }
        stream(3_000)
        end(4_000)
        assertEquals(1, counted[WeekCount.SESSIONS_CARBITLINK])
        assertEquals(1, counted[WeekCount.TO_STREAM_0_9])
        assertEquals(null, counted[WeekCount.SESSIONS_QDLINK])
    }

    @Test
    fun `the time to stream falls into one of four ranges`() {
        assertEquals(WeekCount.TO_STREAM_0_9, UsageSessions.toStream(0))
        assertEquals(WeekCount.TO_STREAM_0_9, UsageSessions.toStream(9_999))
        assertEquals(WeekCount.TO_STREAM_10_29, UsageSessions.toStream(10_000))
        assertEquals(WeekCount.TO_STREAM_10_29, UsageSessions.toStream(29_999))
        assertEquals(WeekCount.TO_STREAM_30_59, UsageSessions.toStream(30_000))
        assertEquals(WeekCount.TO_STREAM_30_59, UsageSessions.toStream(59_999))
        assertEquals(WeekCount.TO_STREAM_60_PLUS, UsageSessions.toStream(60_000))
        assertEquals(WeekCount.TO_STREAM_60_PLUS, UsageSessions.toStream(3_600_000))
        assertEquals(WeekCount.TO_STREAM_0_9, UsageSessions.toStream(-5))
    }

    @Test
    fun `streaming again in the same session is a reconnect, not a new session`() {
        cableQdStart(0)
        stream(5_000)
        error(5_000 + 10 * 60_000L)
        change(5_000 + 10 * 60_000L + 6_000) { it.copy(phase = ConnectionPhase.ATTACHED) }
        stream(5_000 + 10 * 60_000L + 9_000)
        change(5_000 + 10 * 60_000L + 9_000) { it.copy(carShowsPicture = true) }
        change(5_000 + 10 * 60_000L + 10_000) { it.copy(carShowsPicture = false) }
        change(5_000 + 10 * 60_000L + 11_000) { it.copy(carShowsPicture = true) }
        end(5_000 + 20 * 60_000L + 9_000)
        assertEquals(1, counted[WeekCount.SESSIONS])
        assertEquals(1, counted[WeekCount.RECONNECTS])
        assertEquals(1, counted[WeekCount.TO_STREAM_0_9])
        assertEquals("the picture counts once a session", 1, counted[WeekCount.SESSIONS_PICTURE])
        assertEquals(20, counted[WeekCount.MINUTES])
    }

    @Test
    fun `the minutes of a session are rounded at its end, also over a reconnect`() {
        cableQdStart(0)
        stream(0)
        error(90_000) // 1.5 minutes: 1 now
        stream(100_000)
        end(160_000) // 1 minute more: 2.5 in all, rounded to 3
        assertEquals(3, counted[WeekCount.MINUTES])
    }

    @Test
    fun `a short session counts no minutes`() {
        cableQdStart(0)
        stream(1_000)
        end(20_000)
        assertEquals(null, counted[WeekCount.MINUTES])
        assertEquals(1, counted[WeekCount.SESSIONS])
    }

    @Test
    fun `a session that never streams is a link failure`() {
        cableQdStart(0)
        error(30_000)
        end(36_000)
        assertEquals(mapOf(WeekCount.LINK_FAILURES to 1), counted)
    }

    @Test
    fun `a wireless search that finds no car counts not found, and no link failure`() {
        change(0) { it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING) }
        change(30_000) { it.copy(wireless = WirelessPhase.NOT_FOUND) }
        end(30_000)
        assertEquals(mapOf(WeekCount.WIRELESS_NOT_FOUND to 1), counted)
    }

    @Test
    fun `Wi-Fi off is neither a link failure nor not found`() {
        change(0) { it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING) }
        change(1_000) { it.copy(wireless = WirelessPhase.WIFI_OFF) }
        end(1_000)
        assertTrue(counted.isEmpty())
    }

    @Test
    fun `a wireless connect that fails is a link failure`() {
        change(0) { it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING) }
        change(10_000) { it.copy(wireless = WirelessPhase.CONNECTING) }
        change(40_000) { it.copy(wireless = WirelessPhase.FAILED) }
        end(40_000)
        assertEquals(mapOf(WeekCount.LINK_FAILURES to 1), counted)
    }

    @Test
    fun `a cable session that the user stops before streaming is not a link failure`() {
        cableQdStart(0)
        sessions.userStopped()
        error(20_000)
        end(20_000)
        assertTrue(counted.isEmpty())
    }

    @Test
    fun `a wireless search that the user stops is not a link failure`() {
        change(0) { it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING) }
        sessions.userStopped()
        end(5_000)
        assertTrue(counted.isEmpty())
    }

    @Test
    fun `a stop counts only for its own session`() {
        sessions.userStopped() // no session yet: does nothing
        cableQdStart(0)
        end(10_000)
        cableQdStart(20_000)
        sessions.userStopped()
        end(30_000)
        cableQdStart(40_000)
        end(50_000)
        assertEquals(mapOf(WeekCount.LINK_FAILURES to 2), counted)
    }

    @Test
    fun `the not responding page counts once in each session`() {
        cableQdStart(0)
        assertTrue(sessions.aaNotResponding())
        assertFalse("a later retry cycle of the same stall", sessions.aaNotResponding())
        stream(60_000)
        assertFalse(sessions.aaNotResponding())
        end(120_000)
        assertFalse(sessions.aaNotResponding())
        cableQdStart(200_000)
        assertTrue("a new session counts again", sessions.aaNotResponding())
    }

    @Test
    fun `changes without a link count nothing`() {
        change(0) { it.copy(phase = ConnectionPhase.STREAMING) }
        change(1_000) { it.copy(carShowsPicture = true, bytesRead = 5) }
        change(2_000) { it.copy(phase = ConnectionPhase.ERROR) }
        assertTrue(counted.isEmpty())
        assertEquals(0, started)
    }

    @Test
    fun `two sessions count twice and start twice`() {
        repeat(2) { i ->
            val t = i * 1_000_000L
            cableQdStart(t)
            stream(t + 65_000)
            end(t + 65_000 + 60_000)
        }
        assertEquals(2, counted[WeekCount.SESSIONS])
        assertEquals(2, counted[WeekCount.TO_STREAM_60_PLUS])
        assertEquals(2, counted[WeekCount.MINUTES])
        assertEquals(2, started)
    }

    @Test
    fun `a counter that starts during a session does not take it for a new one`() {
        val running = ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED)
        val s = UsageSessions(running)
        val step = s.update(running.copy(bytesRead = 10), 0)
        assertFalse(step.linkStarted)
        assertTrue(step.counts.isEmpty())
    }
}
