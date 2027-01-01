package io.github.mohammedelsayedahmed.hopscreen.link

import android.hardware.usb.UsbAccessory
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * #282: the bytes that a real [QdTransport] writes at the start of a link, with and without a wait before the first
 * message. The threads and the clock are real, so each test takes a second or two.
 */
class QdFirstMessageTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val conn = mock(UsbAccessoryConnection::class.java)
    private val closed = CopyOnWriteArrayList<String>()
    private val fromCar = LinkedBlockingQueue<ByteArray>()
    private lateinit var wire: File
    private lateinit var qd: QdTransport

    @Before
    fun setUp() {
        wire = tmp.newFile()
        val input = mock(FileInputStream::class.java)
        `when`(input.read(any(ByteArray::class.java))).thenAnswer { call ->
            val frame = fromCar.take()
            frame.copyInto(call.arguments[0] as ByteArray)
            frame.size
        }
        `when`(conn.accessory).thenReturn(mock(UsbAccessory::class.java))
        `when`(conn.input).thenReturn(input)
        `when`(conn.output).thenReturn(FileOutputStream(wire))
        qd = QdTransport(conn, mock(DiagnosticLogger::class.java), FakeMirrorHost()) { closed += it }
    }

    @After
    fun tearDown() {
        qd.stop("the test is over")
        fromCar += ByteArray(0) // Lets the reader thread see the end.
    }

    private fun car(command: String) {
        fromCar += QdFrames.json(QdFrames.TYPE_CMD, """{"CMD":"$command","PARA":null}""")
    }

    /** What the phone wrote, in order. */
    private fun written(): List<String> {
        val out = mutableListOf<String>()
        val reader = QdReader(
            onFrame = { _, _, payload -> out += JSONObject(String(payload)).getString("CMD") },
            onBin = { block, _ -> out += if (block.contentEquals(QdFrames.appStatus(0))) "AppStatus" else "other block" },
            onJunk = { out += "junk" },
        )
        wire.readBytes().let { reader.feed(it, it.size) }
        return out
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!done()) {
            check(System.nanoTime() < end) { "waited 5 s for: $what; written: ${written()}" }
            Thread.sleep(10)
        }
    }

    private fun carSpeaks() {
        car("HEARTBEAT")
        car("VIDEO_SUP_REQ")
        waitFor("the reader takes the messages") { fromCar.isEmpty() }
    }

    /** As if the link had opened [ms] earlier. */
    private fun age(ms: Long) = listOf("startedAt", "lastReadAt", "appStatusAt").forEach { name ->
        QdTransport::class.java.getDeclaredField(name).apply { isAccessible = true }.setLong(qd, System.currentTimeMillis() - ms)
    }

    @Test
    fun `without a wait AppStatus goes first and at once, then the answers and the heartbeat`() {
        qd.start()
        waitFor("AppStatus") { written().isNotEmpty() }
        carSpeaks()
        waitFor("the heartbeat after 1 s") { "HEARTBEAT" in written() }

        assertEquals(listOf("AppStatus", "VIDEO_SUP_RSP", "HEARTBEAT"), written())
    }

    @Test
    fun `during a wait the car gets nothing, and after it AppStatus goes first`() {
        qd.start(hold = true)
        age(3_000) // Long enough for the app to send AppStatus again after a car heartbeat.
        carSpeaks()
        Thread.sleep(1_300) // The first heartbeat comes 1 s after a start with no wait.
        assertEquals(emptyList<String>(), written())

        qd.sendFirst()
        qd.sendFirst()
        waitFor("the heartbeat after 1 s") { "HEARTBEAT" in written() }
        assertEquals(listOf("AppStatus", "VIDEO_SUP_RSP", "HEARTBEAT"), written())
    }

    @Test
    fun `the watchdog counts from the first message, not from the open link`() {
        qd.start(hold = true)
        carSpeaks()
        // Longer than each of its limits: 12 s for CAR_INFO and 15 s of silence.
        age(16_000)
        qd.sendFirst()
        waitFor("the heartbeat after 1 s") { "HEARTBEAT" in written() }
        Thread.sleep(300) // The watchdog runs after the heartbeat in the same turn of the timer.

        assertEquals(emptyList<String>(), closed)
    }

    @Test
    fun `a link that closed during the wait sends nothing`() {
        qd.start(hold = true)
        qd.stop("made-up end")
        qd.sendFirst()
        Thread.sleep(200)

        assertEquals(emptyList<String>(), written())
    }
}
