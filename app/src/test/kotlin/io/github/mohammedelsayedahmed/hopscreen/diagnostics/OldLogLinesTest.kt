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
    fun `an old device name with any line-end character is matched whole`() {
        // readLine() splits only at \n and \r; regex line ends also include these.
        for (c in listOf('\u0085', '\u2028', '\u2029', '\u000B', '\u000C')) {
            val old = line("  device_name='Made${c}Upname'")
            val out = OldLogLines.rewrite(old)
            assertEquals("U+%04X".format(c.code), line("  device_name: 11 chars"), out)
            assertFalse(out, "Made" in out || "Upname" in out)
        }
    }

    /** The file lines of one logged [message] (a line break gives indented lines), then [after]. */
    private fun fileLines(message: String, vararg after: String) = (line(message) + after.joinToString("") { "\n" + it }).split("\n")

    private fun rewriteAll(lines: List<String>) = OldLogLines.Rewriter().let { r -> lines.map(r::rewrite) }

    @Test
    fun `the rest of an old device name with line breaks is hidden`() {
        val next = line("MESSAGE on SENSOR CHANNEL_OPEN_REQUEST (4B) [08 01 10 02]")
        val two = fileLines("  device_name='Made Up\nOwner Phone'", next)
        assertEquals(listOf(line("  device_name: 7 chars"), OldLogLines.NAME_CONTINUED, next), rewriteAll(two))
        val three = fileLines("  device_name='Made\nUp\nOwner Phone'", next)
        assertEquals(listOf(line("  device_name: 4 chars"), OldLogLines.NAME_CONTINUED, OldLogLines.NAME_CONTINUED, next), rewriteAll(three))
    }

    @Test
    fun `a device name without a closing quote at the end of the file hides every line after it`() {
        val lines = fileLines("  device_name='Made Up\nOwner\nPhone")
        assertEquals(listOf(line("  device_name: 7 chars"), OldLogLines.NAME_CONTINUED, OldLogLines.NAME_CONTINUED), rewriteAll(lines))
    }

    @Test
    fun `a missing closing quote stops at the next timeline line`() {
        val next = line("QD RX type=13 format=9 size=80", "qd")
        val trace = "    at io.example.Made.up(Made.kt:1)"
        val lines = listOf(line("  device_name='Made"), "    Up Owner", next, trace)
        assertEquals(listOf(line("  device_name: 4 chars"), OldLogLines.NAME_CONTINUED, next, trace), rewriteAll(lines))
    }

    @Test
    fun `a quote before the line break does not end the name`() {
        val next = line("MESSAGE on SENSOR CHANNEL_OPEN_REQUEST (4B) [08 01 10 02]")
        val lines = fileLines("  device_name='Bob'\ns madeup phone'", next)
        assertEquals("    s madeup phone'", lines[1])
        assertEquals(listOf(line("  device_name: 3 chars"), OldLogLines.NAME_CONTINUED, next), rewriteAll(lines))
        val quotes = fileLines("  device_name='Bob'\n'\nmadeup'", next)
        assertEquals(listOf(line("  device_name: 3 chars"), OldLogLines.NAME_CONTINUED, OldLogLines.NAME_CONTINUED, next), rewriteAll(quotes))
    }

    @Test
    fun `a one-line device name leaves the next log line alone`() {
        val next = line("  phone_info (7B)")
        val after = line("QD RX type=13 format=9 size=80", "qd")
        val lines = listOf(line("  device_name='Made'"), next, after)
        assertEquals(listOf(line("  device_name: 4 chars"), next, after), rewriteAll(lines))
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
                    line("  device_name='Second Made'\nUp Phone Name'"),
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

        assertFalse(text, (deviceName.split(" ") + listOf("Second", "Name")).any { it in text })
        assertTrue(text, OldLogLines.NAME_CONTINUED in text)
        assertFalse(text, hex(number.take(4)) in text)
        assertFalse(text, (0..address.length - 3).any { address.substring(it, it + 3) in text || hex(address.substring(it, it + 3)) in text })
        assertTrue(text, "device_name: ${deviceName.length} chars" in text)
        assertTrue(text, "[08 01 10 02]" in text)
    }
}
