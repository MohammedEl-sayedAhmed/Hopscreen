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
        """{"CMD":"MADE_UP_INFO","PARA":{"CarWidth":1920,"CarHeight":720,"CarFactory":"MadeUp","CarUUID":"$uuid"}}"""

    private fun qd(mask: (String) -> String = WriteMasker("a1b2c3")::mask) = QdTransport(conn, logger, FakeMirrorHost(), mask) { closed += it }

    private fun logged(): List<String> = mockingDetails(logger).invocations
        .filter { it.method.name == "log" }
        .map { it.arguments[0] as String }

    private fun hex(text: String) = text.toByteArray().joinToString(" ") { "%02X".format(it) }

    /** True when [line] holds the address or any 3 characters of it, as text or as hex, or the address without colons. */
    private fun holdsAddress(line: String): Boolean {
        if ("C0FFEE" in line.replace(":", "").uppercase()) return true
        return (0..address.length - 3).any { val part = address.substring(it, it + 3); part in line || hex(part) in line }
    }

    /** A car link that returns [bytes] in reads that end at each of the [cuts] and are never longer than the buffer. */
    private fun readsOf(bytes: ByteArray, cuts: List<Int>): FileInputStream {
        val empty = tmp.newFile()
        return object : FileInputStream(empty) {
            var at = 0
            override fun read(b: ByteArray): Int {
                if (at >= bytes.size) return -1
                val end = cuts.firstOrNull { it > at } ?: bytes.size
                val size = minOf(end - at, b.size)
                bytes.copyInto(b, 0, at, at + size)
                at += size
                return size
            }
        }
    }

    /** Runs the read loop over [bytes], cut at [cuts], and returns every logged line. */
    private fun readLoopOver(bytes: ByteArray, cuts: List<Int>): List<String> {
        org.mockito.Mockito.clearInvocations(logger)
        `when`(conn.input).thenReturn(readsOf(bytes, cuts))
        qd().readLoop()
        return logged()
    }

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
        assertTrue(raw, "\"CarWidth\":1920" in raw)
        assertTrue(raw, "\"CarFactory\":\"MadeUp\"" in raw)
        assertFalse(raw, uuid in raw)
    }

    @Test
    fun `whole-frame raw reads log the length and the header only`() {
        val bytes = QdFrames.json(QdFrames.TYPE_CMD, carInfo) + QdFrames.json(QdFrames.TYPE_CMD, btAddr)
        val lines = readLoopOver(bytes, emptyList())

        val dumps = lines.filter { it.startsWith("QD RX raw #") }
        assertEquals(bytes.size / QdFrames.CHUNK, dumps.size)
        dumps.forEach { assertTrue(it, it.contains("of 512 bytes, header (16 bytes): 35 41 35 41 ")) }
        dumps.forEach { assertFalse(it, uuid in it) }
        assertTrue(lines.toString(), lines.none(::holdsAddress))
        assertEquals(listOf("read failed: end of stream"), closed)
    }

    @Test
    fun `raw reads split anywhere hold no part of the address`() {
        val before = QdFrames.json(QdFrames.TYPE_CMD, carInfo)
        val frame = QdFrames.json(QdFrames.TYPE_CMD, btAddr)
        val bytes = before + frame
        val at = before.size + QdFrames.HEADER + btAddr.indexOf(address)
        assertEquals(address, String(bytes, at, address.length))
        val splits = listOf(
            listOf(at), // a read starts with the address
            listOf(at + 3), // mid-address
            listOf(at + 8, at + 13), // mid-address, then a short read inside it
            listOf(at - 1, at + 1, at + 3, at + 5), // the address over several short reads
            listOf(at - 20), // a read starts in the JSON before the address
            listOf(before.size + 7), // a read ends inside the header
            listOf(1, 16, 33, 133, 433), // odd sizes from the start
        )
        for (cuts in splits) {
            val lines = readLoopOver(bytes, cuts)
            val dumps = lines.filter { it.startsWith("QD RX raw #") }
            assertTrue("$cuts: ${dumps.size} dumps", dumps.size > 2)
            assertTrue("$cuts: $lines", lines.none(::holdsAddress))
            dumps.filter { "header" !in it }.forEach { assertTrue(it, it.endsWith("bytes): no frame start")) }
        }
    }

    @Test
    fun `junk with an address logs its length only`() {
        val junk = """xx"BluetoothAddr":"$address"yy""".toByteArray()
        val frame = QdFrames.json(QdFrames.TYPE_CMD, """{"CMD":"HEARTBEAT"}""")
        qd().apply { val all = junk + frame; feed(all, all.size) }
        val lines = logged()
        assertEquals(listOf("QD RX junk (${junk.size} bytes): no frame start"), lines.filter { it.startsWith("QD RX junk") })
        assertTrue(lines.none(::holdsAddress))
    }

    @Test
    fun `junk that starts like a frame but is JSON text logs no bytes`() {
        // Text after a magic reads as a size far above the largest frame.
        val junk = "5A5A\"BluetoothAddr\":\"$address\"".toByteArray()
        assertFalse(QdReader.isFrameHeader(junk, junk.size))
        val bin = "!BIN\"BluetoothAddr\":\"$address\"".toByteArray()
        assertFalse(QdReader.isFrameHeader(bin, bin.size))
    }

    @Test
    fun `isFrameHeader accepts real headers only`() {
        val frame = QdFrames.json(QdFrames.TYPE_CMD, btAddr)
        assertTrue(QdReader.isFrameHeader(frame, frame.size))
        assertFalse(QdReader.isFrameHeader(frame, QdFrames.HEADER - 1))
        val block = QdBin.block(QdBin.TYPE_TOUCH, 1).array()
        assertTrue(QdReader.isFrameHeader(block, block.size))
        assertFalse(QdReader.isFrameHeader(frame.copyOfRange(QdFrames.HEADER, frame.size), frame.size - QdFrames.HEADER))
    }

    /** A car HuMsg as the car sends it: the block, then the A6A6 text in the next 512 bytes. */
    private fun carHuMsg(text: ByteArray) =
        QdBin.block(QdBin.TYPE_HU, 1, 0, 0).putInt(8, 1024).putInt(64, text.size).array() + text.copyOf(512)

    @Test
    fun `the A6A6 line of a car message holds no address or ID`() {
        val bt = QdBin.a6a6("CARBTADDRESS", """{"D":0,"T":"s","V":"$address"}""")
        val info = QdBin.a6a6("HUINFO", """{"CarUUID":"$uuid","legal_app_watch":0}""")
        qd().apply { for (t in listOf(bt, info)) { val b = carHuMsg(t); feed(b, b.size) } }
        val lines = logged().filter { it.startsWith("QD RX A6A6:") }
        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines[0], "CARBTADDRESS" in lines[0])
        assertTrue(lines[1], "HUINFO" in lines[1] && "legal_app_watch" in lines[1])
        assertTrue(logged().none(::holdsAddress))
        assertTrue(logged().none { uuid in it })
    }

    @Test
    fun `without the mask the A6A6 line would hold the address`() {
        val b = carHuMsg(QdBin.a6a6("CARBTADDRESS", """{"D":0,"T":"s","V":"$address"}"""))
        qd(mask = { it }).apply { feed(b, b.size) }
        assertTrue(logged().any(::holdsAddress))
    }

    @Test
    fun `a command that is not valid JSON logs the error class only`() {
        // Cut before the end: the JSON error message would hold the whole text.
        feed(btAddr.dropLast(3))
        val failed = logged().filter { it.startsWith("QD command failed") }
        assertEquals(listOf("QD command failed: org.json.JSONException"), failed)
        assertTrue(logged().none(::holdsAddress))
    }

    @Test
    fun `a payload of an unknown format logs its size only`() {
        val payload = btAddr.toByteArray()
        val frame = QdFrames.frame(QdFrames.TYPE_APP, 9, payload)
        qd().apply { feed(frame, frame.size) }
        val lines = logged()
        assertTrue(lines.toString(), "QD RX type=${QdFrames.TYPE_APP} format=9 size=${payload.size}" in lines)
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
