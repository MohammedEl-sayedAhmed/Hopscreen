package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.WriteMasker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a car request body becomes in the log: masked by default, raw only with Verbose logging. */
class PxcLogTextTest {

    // The shapes of the CarbitLink request bodies in docs/protocol.md, with made-up values.
    private val clientInfo = """{"HUID":"HU-7F3A9C21D4E5","HUName":"Android_0000","btAddress":"AA:BB:CC:00:11:22","btName":"Ali's car","btPin":"4821","carBrand":"Geely"}"""
    private val ftp = """{"port":11021,"pwd":"ftp-secret-77","userName":"carbit_ec_ftp_user9"}"""
    private val secrets = listOf("HU-7F3A9C21D4E5", "AA:BB:CC:00:11:22", "Ali's car", "4821", "ftp-secret-77", "carbit_ec_ftp_user9")

    private fun masker() = WriteMasker("a1b2c3")

    @Test
    fun `the default log keeps the body text with ids and secrets masked`() {
        val m = masker()
        val text = listOf(clientInfo, ftp).joinToString("\n") { PxcLogText.preview(it.toByteArray(), verbose = false, mask = m::mask) }
        secrets.forEach { assertFalse(it, text.contains(it)) }
        assertTrue(text, text.contains("\"HUName\":\"Android_0000\""))
        assertTrue(text, text.contains("\"carBrand\":\"Geely\""))
        assertTrue(text, text.contains("\"port\":11021"))
        assertTrue(text, text.contains("\"HUID\":\"<pxc-a1b2c3-1>\""))
    }

    @Test
    fun `the same value gets the same placeholder in every body of the session`() {
        val m = masker()
        val a = PxcLogText.preview("""{"HUID":"HU-7F3A9C21D4E5"}""".toByteArray(), false, m::mask)
        val b = PxcLogText.preview("""{"info":"x","HUID":"HU-7F3A9C21D4E5","sn":"SN0099887766"}""".toByteArray(), false, m::mask)
        assertEquals(""" {"HUID":"<pxc-a1b2c3-1>"}""", a)
        assertTrue(b, b.contains("\"HUID\":\"<pxc-a1b2c3-1>\""))
        assertTrue(b, b.contains("\"sn\":\"<pxc-a1b2c3-2>\""))
    }

    @Test
    fun `verbose logging shows the raw body`() {
        val text = PxcLogText.preview(clientInfo.toByteArray(), verbose = true, mask = { error("verbose must not mask") })
        assertEquals(" $clientInfo", text)
    }

    @Test
    fun `the default log never holds a body in hex, verbose does`() {
        val body = byteArrayOf(0x01, 0x02, 0x7F, 0x00, 0x55)
        assertEquals(" (binary body not logged)", PxcLogText.preview(body, verbose = false, mask = { it }))
        assertEquals(" hex=01027F0055", PxcLogText.preview(body, verbose = true, mask = { it }))
    }

    @Test
    fun `an empty body adds nothing`() {
        assertEquals("", PxcLogText.preview(ByteArray(0), verbose = false, mask = { it }))
        assertEquals("", PxcLogText.preview(ByteArray(0), verbose = true, mask = { it }))
    }

    @Test
    fun `a long body is masked first and cut after, so a cut never leaves half of a value`() {
        // A cut at 300 characters of the raw body would land inside the value of HUID.
        val body = """{"filler":"${"ab ".repeat(85)}","HUID":"HU-7F3A9C21D4E5-LONG-VALUE-0001"}"""
        assertTrue(body.indexOf("HU-7F3A") in 270..290)
        val text = PxcLogText.preview(body.toByteArray(), verbose = false, mask = masker()::mask)
        assertFalse(text, text.contains("HU-7F"))
        assertTrue(text, text.contains("<pxc-a1b2c3-1>"))
    }

    @Test
    fun `the session masker is the one the channel uses by default`() {
        val text = PxcLogText.preview(ftp.toByteArray(), verbose = false)
        assertFalse(text, text.contains("ftp-secret-77"))
        assertTrue(text, Regex("<pxc-[0-9a-f]{6}-\\d+>").containsMatchIn(text))
    }

    @Test
    fun `numbers, booleans and nested values under a sensitive key are masked in a body`() {
        val body = """{"btPin":4821,"pwd":false,"extra":{"token":["tok-5566778899"]},"HUName":"Android_0000"}"""
        val text = PxcLogText.preview(body.toByteArray(), verbose = false, mask = masker()::mask)
        listOf("4821", "false", "tok-5566778899").forEach { assertFalse(it, text.contains(it)) }
        assertTrue(text, text.contains("\"HUName\":\"Android_0000\""))
    }

    @Test
    fun `a text body with non-ASCII letters is text, masked and kept`() {
        val body = """{"carBrand":"Citroën","btName":"Zoë's car","pin":"5555"}"""
        val text = PxcLogText.preview(body.toByteArray(Charsets.UTF_8), verbose = false, mask = masker()::mask)
        assertTrue(text, text.contains("\"carBrand\":\"Citroën\""))
        assertFalse(text, text.contains("Zoë"))
        assertFalse(text, text.contains("5555"))
        assertEquals(" $body", PxcLogText.preview(body.toByteArray(Charsets.UTF_8), verbose = true, mask = { error("no") }))
    }

    @Test
    fun `invalid UTF-8 or a control character is binary`() {
        assertEquals(" (binary body not logged)", PxcLogText.preview(byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D), false, { it }))
        assertEquals(" (binary body not logged)", PxcLogText.preview("ab\u0001cd".toByteArray(), false, { it }))
    }

    @Test
    fun `a fault in the mask logs a fixed text, never the body, and does not throw`() {
        val text = PxcLogText.preview(ftp.toByteArray(), verbose = false, mask = { throw IllegalStateException("boom") })
        assertEquals(" (body not logged)", text)
    }

    @Test
    fun `a Bluetooth info body with values is masked`() {
        val body = """{"address":"A1B2C3D4E5F6","name":"Sara's car","pin":"1234"}"""
        val text = PxcLogText.preview(body.toByteArray(), verbose = false, mask = masker()::mask)
        listOf("A1B2C3D4E5F6", "Sara's car", "1234").forEach { assertFalse(it, text.contains(it)) }
    }
}

