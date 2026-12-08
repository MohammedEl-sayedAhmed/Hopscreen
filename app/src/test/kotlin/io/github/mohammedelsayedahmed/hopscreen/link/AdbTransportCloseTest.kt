package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** #106: stop() closes every stream on its own thread, so one handler that throws must not stop the others. */
class AdbTransportCloseTest {
    private val conn = mock(UsbAccessoryConnection::class.java)
    private val closedReasons = mutableListOf<String>()
    private val transport = AdbTransport(conn, mock(DiagnosticLogger::class.java), { null }) { closedReasons += it }

    @Suppress("UNCHECKED_CAST")
    private fun streamsOf(t: AdbTransport) = AdbTransport::class.java.getDeclaredField("streams")
        .apply { isAccessible = true }.get(t) as ConcurrentHashMap<Int, AdbTransport.Stream>

    /** Puts the transport in the running state without a read thread. */
    private fun markRunning(t: AdbTransport) = (AdbTransport::class.java.getDeclaredField("running")
        .apply { isAccessible = true }.get(t) as AtomicBoolean).set(true)

    private class Handler(private val fail: Boolean) : AdbTransport.StreamHandler {
        var closes = 0
        override fun onData(stream: MirrorStream, data: ByteArray) {}
        override fun onClose(stream: MirrorStream) {
            closes++
            if (fail) throw IllegalStateException("made-up onClose fault")
        }
    }

    @Test
    fun `a handler that throws in onClose does not escape closedByRemote`() {
        val handler = Handler(fail = true)
        val stream = transport.Stream(1, 9, "tcp:10921", handler)

        stream.closedByRemote()

        assertEquals(1, handler.closes)
        assertTrue(stream.closed)
    }

    @Test
    fun `a handler that throws in onClose does not escape close`() {
        `when`(conn.output).thenReturn(mock(FileOutputStream::class.java))
        val handler = Handler(fail = true)
        val stream = transport.Stream(1, 9, "tcp:10921", handler)

        stream.close()

        assertEquals(1, handler.closes)
        assertTrue(stream.closed)
    }

    @Test
    fun `stop closes every stream and ends the transport when the first handler throws`() {
        val first = Handler(fail = true)
        val second = Handler(fail = false)
        val a = transport.Stream(1, 9, "tcp:10921", first)
        val b = transport.Stream(2, 10, "tcp:10922", second)
        streamsOf(transport).apply { put(1, a); put(2, b) }
        markRunning(transport)

        transport.stop("made-up stop")

        assertEquals(1, first.closes)
        assertEquals(1, second.closes)
        assertTrue(a.closed && b.closed)
        verify(conn).close()
        assertEquals(listOf("made-up stop"), closedReasons)
    }
}
