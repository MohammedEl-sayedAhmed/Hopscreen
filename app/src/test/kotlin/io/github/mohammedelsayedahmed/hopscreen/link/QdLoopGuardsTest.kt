package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * #106: a fault in a message handler must close the QDLink session. It must not end the app on the read or
 * write thread. Frames have the shapes of the logs of 2026-12-04 to 2026-12-06; the values are made up.
 */
class QdLoopGuardsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val closedReasons = CopyOnWriteArrayList<String>()
    private val conn = mock(UsbAccessoryConnection::class.java)
    private val logger = mock(DiagnosticLogger::class.java)

    /** A host whose touch callback fails, as a fault in the touch path of the app would. */
    private val host = object : MirrorHost by FakeMirrorHost() {
        override fun onTouch(touch: CarTouch) = throw IllegalStateException("made-up touch fault")
    }
    private lateinit var qd: QdTransport

    @Before
    fun setUp() {
        qd = QdTransport(conn, logger, host) { closedReasons += it }
    }

    private fun touchFrame5A5A(): ByteArray {
        val payload = ByteBuffer.allocate(15).putInt(0).put(1).put(0).put(1).putFloat(219.8f).putFloat(170.76f).array()
        return QdFrames.frame(QdFrames.TYPE_TOUCH, 0, payload)
    }

    private fun touchBlockBin(): ByteArray =
        QdBin.block(QdBin.TYPE_TOUCH, 1).putShort(66, 0x8000.toShort()).putShort(68, 10).putShort(70, 20).array()

    /** Runs [body] on its own thread and returns what reached the uncaught-exception handler. */
    private fun uncaughtFrom(body: () -> Unit): List<Throwable> {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val t = Thread(body, "test-qd-loop")
        t.setUncaughtExceptionHandler { _, e -> uncaught += e }
        t.start()
        t.join(TimeUnit.SECONDS.toMillis(10))
        assertFalse("the loop did not end", t.isAlive)
        return uncaught
    }

    private fun readLoopOver(frame: ByteArray) {
        val file = tmp.newFile().apply { writeBytes(frame) }
        `when`(conn.input).thenReturn(FileInputStream(file))
        val uncaught = uncaughtFrom { qd.readLoop() }

        assertEquals(emptyList<Throwable>(), uncaught)
        assertEquals(1, closedReasons.size)
        assertTrue(closedReasons[0], closedReasons[0].startsWith("read loop threw: java.lang.IllegalStateException"))
        verify(logger).error(org.mockito.ArgumentMatchers.contains("QD read loop threw"))
    }

    @Test
    fun `a 5A5A touch frame whose handler throws closes the session`() = readLoopOver(touchFrame5A5A())

    @Test
    fun `a !BIN touch block whose handler throws closes the session`() = readLoopOver(touchBlockBin())

    @Test
    fun `a write loop that throws closes the session`() {
        val out = mock(FileOutputStream::class.java)
        doThrow(IllegalStateException("made-up write fault")).`when`(out).write(any(ByteArray::class.java))
        `when`(conn.output).thenReturn(out)
        // The car asks for the video formats: the reply goes into the write queue.
        val request = QdFrames.json(QdFrames.TYPE_CMD, """{"CMD":"VIDEO_SUP_REQ","PARA":null}""")
        qd.feed(request, request.size)

        val uncaught = uncaughtFrom { qd.writeLoop() }

        assertEquals(emptyList<Throwable>(), uncaught)
        assertEquals(1, closedReasons.size)
        assertTrue(closedReasons[0], closedReasons[0].startsWith("write loop threw: java.lang.IllegalStateException"))
        verify(logger).error(org.mockito.ArgumentMatchers.contains("QD write loop threw"))
    }

    @Test
    fun `a timer loop that throws closes the session`() {
        // The first heartbeat logs through the logger; make that one call fail.
        doThrow(IllegalStateException("made-up timer fault")).doNothing().`when`(logger).log(anyString())

        val uncaught = uncaughtFrom { qd.timerLoop() }

        assertEquals(emptyList<Throwable>(), uncaught)
        assertEquals(1, closedReasons.size)
        assertTrue(closedReasons[0], closedReasons[0].startsWith("timer loop threw: java.lang.IllegalStateException"))
        verify(logger).error(org.mockito.ArgumentMatchers.contains("QD timer loop threw"))
    }

    @Test
    fun `an interrupted timer loop ends quietly`() {
        val t = Thread({ qd.timerLoop() }, "test-qd-timer")
        t.start()
        t.interrupt()
        t.join(TimeUnit.SECONDS.toMillis(10))

        assertFalse("the loop did not end", t.isAlive)
        assertEquals(emptyList<String>(), closedReasons)
        verify(logger, never()).error(anyString())
    }

    @Test
    fun `a consent thread that throws closes the session`() {
        val uncaught = uncaughtFrom { qd.consentLoop(delayMs = 0) { throw IllegalStateException("made-up consent fault") } }

        assertEquals(emptyList<Throwable>(), uncaught)
        assertEquals(1, closedReasons.size)
        assertTrue(closedReasons[0], closedReasons[0].startsWith("consent thread threw: java.lang.IllegalStateException"))
        verify(logger).error(org.mockito.ArgumentMatchers.contains("QD consent thread threw"))
    }
}
