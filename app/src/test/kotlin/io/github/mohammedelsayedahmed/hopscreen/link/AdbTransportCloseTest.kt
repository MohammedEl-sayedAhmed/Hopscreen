package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/** #106: stop() closes every stream on its own thread, so one handler that throws must not stop the others. */
class AdbTransportCloseTest {
    private val transport = AdbTransport(
        mock(UsbAccessoryConnection::class.java), mock(DiagnosticLogger::class.java), { null }, {},
    )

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
}
