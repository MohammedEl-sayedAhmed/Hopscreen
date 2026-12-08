package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import java.io.IOException
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class SocketTransportTest {
    private val closedReasons = CopyOnWriteArrayList<String>()
    private val sockets = mutableListOf<Socket>()
    private lateinit var listener: ServerSocket
    private lateinit var logDir: java.io.File
    private lateinit var logger: DiagnosticLogger
    private lateinit var transport: SocketTransport

    @Before
    fun setUp() {
        val context = mock(Context::class.java)
        logDir = createTempDirectory().toFile()
        `when`(context.getExternalFilesDir(null)).thenReturn(logDir)
        listener = ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        logger = DiagnosticLogger(context, "test")
        transport = SocketTransport(
            logger,
            handlerFor = { null },
            onClosed = { closedReasons += it },
            raisePriority = {},
        )
    }

    @After
    fun tearDown() {
        sockets.forEach { runCatching { it.close() } }
        listener.close()
        logger.latestLogFile() // waits until the logger's own thread has written its lines
        logDir.deleteRecursively()
    }

    /** A connected pair on loopback: the car's end and the phone's end. */
    private fun connectedPair(): Pair<Socket, Socket> {
        val car = Socket(listener.inetAddress, listener.localPort)
        val phone = listener.accept()
        sockets += car
        sockets += phone
        return car to phone
    }

    /** Runs [body] on its own thread and returns what reached the uncaught-exception handler. */
    private fun runCatchingUncaught(body: () -> Unit): List<Throwable> {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val t = Thread(body, "test-read")
        t.setUncaughtExceptionHandler { _, e -> uncaught += e }
        t.start()
        t.join(TimeUnit.SECONDS.toMillis(10))
        assertFalse("the read thread did not end", t.isAlive)
        return uncaught
    }

    @Test
    fun acceptsOnlyTheWifiDirectInterface() {
        assertTrue(SocketTransport.acceptsInterface("p2p-wlan0-0"))
        assertFalse(SocketTransport.acceptsInterface("wlan0"))
        assertFalse(SocketTransport.acceptsInterface("lo"))
        assertFalse(SocketTransport.acceptsInterface(null))
    }

    @Test
    fun `a short CONFIG_CAPTURE closes the link and does not reach the thread`() {
        transport.running.set(true)
        val (car, phone) = connectedPair()
        val host = FakeMirrorHost()
        val control = MirrorControlChannel(logger, host)
        val stream = transport.SocketStream(1, phone)
        // CONFIG_CAPTURE (0x10) with a 10-byte body: the real shape is 24 bytes or more.
        val body = ByteArray(10)
        val message = ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(MirrorControlChannel.REQ_CONFIG_CAPTURE.toShort()).putShort(body.size.toShort()).putInt(0)
            .put(body).array()
        car.getOutputStream().write(message)
        car.getOutputStream().flush()

        val uncaught = runCatchingUncaught { transport.readLoop(stream, control, SocketTransport.PXC_PORT) }

        assertEquals(emptyList<Throwable>(), uncaught)
        assertTrue("the stream is closed", stream.closed)
        assertTrue("the car's socket sees the close", car.getInputStream().read() == -1)
        assertEquals(1, closedReasons.size)
        assertTrue(closedReasons[0], closedReasons[0].startsWith("handler for tcp:${SocketTransport.PXC_PORT} threw"))
        assertTrue("the host never got the config", host.capturedConfigs.isEmpty())
    }

    @Test
    fun `close from the writer thread before the writer is stored does not throw`() {
        val (_, phone) = connectedPair()
        val failing = object : Socket() {
            override fun getOutputStream(): OutputStream = throw IOException("made-up write failure")
            override fun close() = phone.close()
        }
        val uncaught = CopyOnWriteArrayList<Throwable>()
        // The hook runs the writer to its end inside the constructor: the worst case for the order of events.
        val stream = transport.SocketStream(2, failing) { writer ->
            writer.setUncaughtExceptionHandler { _, e -> uncaught += e }
            writer.start()
            writer.join(TimeUnit.SECONDS.toMillis(10))
            assertFalse("the writer did not end", writer.isAlive)
        }

        assertEquals(emptyList<Throwable>(), uncaught)
        assertTrue(stream.closed)
    }
}
