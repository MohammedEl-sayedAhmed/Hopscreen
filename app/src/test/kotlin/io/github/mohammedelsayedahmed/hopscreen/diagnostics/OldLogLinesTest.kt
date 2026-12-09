package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.aa.AaMessageLine
import io.github.mohammedelsayedahmed.hopscreen.aa.AaProtobuf
import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * #134: the export rewrites the lines that versions before #134 wrote with personal data. The lines
 * have the old shapes (the code before the fix); every value in them is made up.
 */
class OldLogLinesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val deviceName = "Made Up Owner's Phone"
    private val number = "+10000000000000"
    private val song = "Imaginary Song Title"
    private val address = "C0:FF:EE:12:34:56"

    /** A timeline line around [message], as the logger writes it. */
    private fun line(message: String, tag: String = "aa") =
        LogFormat.line("2026-12-05T10:00:00.000", 1234, "abcdef", LogFormat.categoryFor(tag), tag, message)

    /** The old hex preview (`ProtocolSniffer.hexPreview`) of [text] in a protobuf string field. */
    private fun preview(text: String) = ProtocolSniffer.hexPreview(AaProtobuf.Writer().string(3, text).build())

    /** The old dump (`DiagnosticLogger.logBytes`) of [text]. */
    private fun dump(label: String, text: String) = text.toByteArray().let { DiagnosticLogger.bytesText(label, it, it.size) }

    private fun hex(text: String) = text.toByteArray().joinToString(" ") { "%02X".format(it) }

    @Test
    fun `an old device name line becomes its length`() {
        assertEquals(line("  device_name: ${deviceName.length} chars"), OldLogLines.rewrite(line("  device_name='$deviceName'")))
        assertEquals(line("  device_name: empty"), OldLogLines.rewrite(line("  device_name=''")))
        // A name with a line break: the first line has no closing quote.
        assertEquals(line("  device_name: 4 chars"), OldLogLines.rewrite(line("  device_name='Made")))
    }

    @Test
    fun `old sniffer lines of the personal messages lose the hex`() {
        val p = preview(number)
        val old = listOf(
            "MESSAGE on ch14 MEDIA_START/SENSOR_REQUEST (19B) $p" to "MESSAGE on ch14 MEDIA_START/SENSOR_REQUEST (19B)",
            "MESSAGE on ch14 msg#7 (19B) $p" to "MESSAGE on ch14 msg#7 (19B)",
            "MESSAGE on ch15 MEDIA_START/SENSOR_REQUEST (22B) ${preview(song)}" to "MESSAGE on ch15 MEDIA_START/SENSOR_REQUEST (22B)",
            "MESSAGE on ch17 MEDIA_SETUP (22B) ${preview(song)}" to "MESSAGE on ch17 MEDIA_SETUP (22B)",
            "MESSAGE on ch13 MEDIA_CONFIG (80B) ${ProtocolSniffer.hexPreview(ByteArray(80) { song[it % song.length].code.toByte() })}" to
                "MESSAGE on ch13 MEDIA_CONFIG (80B)",
        )
        for ((before, after) in old) {
            val out = OldLogLines.rewrite(line(before))
            assertEquals(line("$after ${AaMessageLine.OMITTED}"), out)
            assertFalse(out, hex(number.take(4)) in out || hex(song.take(4)) in out)
        }
    }

    @Test
    fun `old raw, junk and unknown-format dumps lose their bytes`() {
        val cmd = """{"CMD":"BT_ADDR","PARA":{"BluetoothAddr":"$address"}}"""
        assertEquals(
            line("QD RX raw #3 (${cmd.length} bytes): ${OldLogLines.BYTES_OMITTED}", "qd"),
            OldLogLines.rewrite(line(dump("QD RX raw #3", cmd), "qd")),
        )
        assertEquals(
            line("QD RX junk (${cmd.length} bytes): ${OldLogLines.BYTES_OMITTED}", "qd"),
            OldLogLines.rewrite(line(dump("QD RX junk", cmd), "qd")),
        )
        assertEquals(
            line("QD RX type=13 format=9 size=${cmd.length}", "qd"),
            OldLogLines.rewrite(line(dump("QD RX type=13 format=9 size=${cmd.length}", cmd), "qd")),
        )
    }

    @Test
    fun `lines of other shapes stay the same`() {
        val p = ProtocolSniffer.hexPreview(ByteArray(40) { it.toByte() })
        val same = listOf(
            "  label_text='Android'",
            "  device_name: 7 chars",
            "MESSAGE on ch13 MEDIA_START/SENSOR_REQUEST (12B) $p",
            "MESSAGE on SENSOR CHANNEL_OPEN_REQUEST (40B) $p",
            "MESSAGE on MEDIA_SINK_VIDEO MEDIA_DATA (40B) $p",
            "MESSAGE on ch14 MEDIA_START/SENSOR_REQUEST (19B) ${AaMessageLine.OMITTED}",
            "QD RX raw #1 (512 bytes): no frame start",
            "QD RX raw #1 of 512 bytes, header (16 bytes): 35 41 35 41 00 00 00 96 00 00 00 00 00 01 00 00  | 5A5A............",
            "QD RX junk (39 bytes): no frame start",
            "QD RX type=13 format=9 size=80",
            """QD RX type=0: {"CMD":"VIDEO_SUP_REQ"}""",
            "QD RX !BIN in a 5A5A session (96 bytes): 21 42 49 4E  | !BIN",
            "RX (4 bytes): 00 01 02 03  | ....",
        )
        for (message in same) assertEquals(line(message), OldLogLines.rewrite(line(message)))
    }

    @Test
    fun `the export rewrites the old lines`() {
        val cmd = """{"CMD":"BT_ADDR","PARA":{"BluetoothAddr":"$address"}}"""
        val log = File(tmp.root, "hopscreen-old.log").apply {
            writeText(
                listOf(
                    line("  device_name='$deviceName'"),
                    line("MESSAGE on ch14 MEDIA_START/SENSOR_REQUEST (19B) ${preview(number)}"),
                    line(dump("QD RX raw #2", cmd.substring(0, 30)), "qd"),
                    line(dump("QD RX raw #3", cmd.substring(30)), "qd"),
                    line("MESSAGE on SENSOR CHANNEL_OPEN_REQUEST (4B) [08 01 10 02]"),
                ).joinToString("\n", postfix = "\n"),
            )
        }
        val zip = File(tmp.root, "out.zip")
        DiagnosticLogger.writeMaskedZip(listOf(log), zip)
        val text = ZipFile(zip).use { z -> z.getInputStream(z.getEntry(log.name)).reader().readText() }

        assertFalse(text, deviceName.split(" ").any { it in text })
        assertFalse(text, hex(number.take(4)) in text)
        assertFalse(text, (0..address.length - 3).any { address.substring(it, it + 3) in text || hex(address.substring(it, it + 3)) in text })
        assertTrue(text, "device_name: ${deviceName.length} chars" in text)
        assertTrue(text, "[08 01 10 02]" in text)
    }
}
