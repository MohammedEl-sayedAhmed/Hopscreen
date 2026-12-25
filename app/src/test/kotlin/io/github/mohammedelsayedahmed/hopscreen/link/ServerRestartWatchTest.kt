package io.github.mohammedelsayedahmed.hopscreen.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class ServerRestartWatchTest {

    private val watch = ServerRestartWatch(startedAt = 1_000, retryMs = ServerRestartWatch.retryMs(silentServer = true))

    @Test
    fun `a silent server that keeps the port gets a try only after 30 s`() {
        for (s in 1..29) assertFalse("after $s s", watch.shouldOpen(portTaken = true, now = 1_000 + s * 1_000L))
        assertTrue(watch.shouldOpen(portTaken = true, now = 31_000))
    }

    @Test
    fun `after another failure a port that stays taken gets a try after 5 s`() {
        val other = ServerRestartWatch(startedAt = 1_000, retryMs = ServerRestartWatch.retryMs(silentServer = false))
        val tries = (1..5).filter { other.shouldOpen(portTaken = true, now = 1_000 + it * 1_000L) }
        assertEquals("seconds with a try", listOf(5), tries)
    }

    @Test
    fun `a port that was free and is taken again gets a try at once`() {
        assertFalse(watch.shouldOpen(portTaken = true, now = 2_000))
        assertFalse(watch.shouldOpen(portTaken = false, now = 3_000))
        assertTrue(watch.shouldOpen(portTaken = true, now = 4_000))
    }

    @Test
    fun `a free port gets no try, however long it lasts`() {
        assertFalse(watch.shouldOpen(portTaken = false, now = 2_000))
        assertFalse(watch.shouldOpen(portTaken = false, now = 600_000))
        assertTrue(watch.shouldOpen(portTaken = true, now = 601_000))
    }

    @Test
    fun `the bind check sees the restart of a real server`() {
        val local = InetAddress.getByName("127.0.0.1")
        val first = ServerSocket(0, 1, local)
        val port = first.localPort
        assertFalse(watch.shouldOpen(CarSession.isListening(port), now = 2_000))
        first.close()
        assertFalse(watch.shouldOpen(CarSession.isListening(port), now = 3_000))
        ServerSocket(port, 1, local).use {
            assertTrue(watch.shouldOpen(CarSession.isListening(port), now = 4_000))
        }
    }
}
