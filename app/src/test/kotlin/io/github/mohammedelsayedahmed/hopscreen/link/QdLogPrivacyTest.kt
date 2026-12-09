package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.WriteMasker
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import java.io.FileInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`

/**
 * #134: the log file on the phone holds no Bluetooth address of the car, neither in the line of a
 * car command nor in the raw dumps of the first reads. The messages have the shape of the QDLink
 * logs; the address and the IDs are made up.
 */
class QdLogPrivacyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val conn = mock(UsbAccessoryConnection::class.java)
    private val logger = mock(DiagnosticLogger::class.java)
    private val closed = mutableListOf<String>()

    private val address = "C0:FF:EE:12:34:56"
    private val uuid = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"

    private val btAddr =
        """{"CMD":"BT_ADDR","PARA":{"BluetoothStatus":0,"BluetoothAddr":"$address","NeedAutoConnect":1}}"""
    /** A command the transport does not act on, with the fields of a CAR_INFO (a real CAR_INFO needs the phone's screen). */
    private val carInfo =
        """{"CMD":"MADE_UP_INFO","PARA":{"CarWidth":1280,"CarHeight":720,"CarFactory":"MadeUp","CarUUID":"$uuid"}}"""

    private fun qd(mask: (String) -> String = WriteMasker("a1b2c3")::mask) = QdTransport(conn, logger, FakeMirrorHost(), mask) { closed += it }

    private fun logged(): List<String> = mockingDetails(logger).invocations
        .filter { it.method.name == "log" }
        .map { it.arguments[0] as String }

    private fun hex(text: String) = text.toByteArray().joinToString(" ") { "%02X".format(it) }

    /** True when [line] holds the address in any spelling, or its first bytes as hex. */
    private fun holdsAddress(line: String) =
        address in line || "C0FFEE" in line.replace(":", "").uppercase() || hex(address.take(8)) in line

    private fun feed(vararg json: String) = qd().apply {
        json.forEach { val frame = QdFrames.json(QdFrames.TYPE_CMD, it); feed(frame, frame.size) }
    }

    @Test
    fun `the BT_ADDR line holds no address and keeps the rest`() {
        feed(btAddr)
        val raw = logged().single { it.startsWith("QD RX type=0:") }
        assertFalse(raw, holdsAddress(raw))
        assertTrue(raw, "\"CMD\":\"BT_ADDR\"" in raw)
        assertTrue(raw, "\"BluetoothStatus\":0" in raw)
        assertTrue(raw, "\"NeedAutoConnect\":1" in raw)
        assertTrue(raw, Regex("\"BluetoothAddr\":\"<pxc-a1b2c3-\\d+>\"").containsMatchIn(raw))
        assertTrue(logged().none(::holdsAddress))
    }

    @Test
    fun `without the mask the BT_ADDR line would hold the address`() {
        // Proves the fixture: this is what the log file got before the fix.
        qd(mask = { it }).apply { val frame = QdFrames.json(QdFrames.TYPE_CMD, btAddr); feed(frame, frame.size) }
        assertTrue(logged().any(::holdsAddress))
    }

    @Test
    fun `other car commands stay readable and IDs are masked`() {
        feed(carInfo)
        val raw = logged().single { it.startsWith("QD RX type=0:") }
        assertTrue(raw, "\"CMD\":\"MADE_UP_INFO\"" in raw)
        assertTrue(raw, "\"CarWidth\":1280" in raw)
        assertTrue(raw, "\"CarFactory\":\"MadeUp\"" in raw)
        assertFalse(raw, uuid in raw)
    }

    @Test
    fun `the raw dumps of the first reads hold no address as text or hex`() {
        val bytes = QdFrames.json(QdFrames.TYPE_CMD, carInfo) + QdFrames.json(QdFrames.TYPE_CMD, btAddr)
        `when`(conn.input).thenReturn(FileInputStream(tmp.newFile().apply { writeBytes(bytes) }))
        qd().readLoop()

        val dumps = logged().filter { it.startsWith("QD RX raw #") }
        assertEquals(bytes.size / QdFrames.CHUNK, dumps.size)
        dumps.forEach { assertFalse(it, holdsAddress(it)) }
        dumps.forEach { assertFalse(it, uuid in it) }
        assertTrue("the dump still shows the command", dumps.any { "BT_ADDR" in it })
        assertTrue(logged().none(::holdsAddress))
        assertEquals(listOf("read failed: end of stream"), closed)
    }

    @Test
    fun `junk bytes before a frame are masked too`() {
        val junk = """xx"BluetoothAddr":"$address"yy""".toByteArray()
        val frame = QdFrames.json(QdFrames.TYPE_CMD, """{"CMD":"HEARTBEAT"}""")
        qd().apply { val all = junk + frame; feed(all, all.size) }
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.startsWith("QD RX junk") })
        assertTrue(lines.none(::holdsAddress))
    }

    @Test
    fun `bytesText is the classic hex and ASCII dump`() {
        assertEquals(
            "RX (3 bytes): 41 00 7E  | A.~",
            DiagnosticLogger.bytesText("RX", byteArrayOf(0x41, 0x00, 0x7E, 0x42), 3),
        )
    }
}
