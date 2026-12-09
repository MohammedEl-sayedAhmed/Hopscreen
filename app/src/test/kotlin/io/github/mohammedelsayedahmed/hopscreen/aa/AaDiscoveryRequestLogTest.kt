package io.github.mohammedelsayedahmed.hopscreen.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** #134: the phone's device name never reaches the log; only its length does. The name is made up. */
class AaDiscoveryRequestLogTest {

    private val name = "Made Up Owner's Phone"

    private fun request(deviceName: String) = AaProtobuf.Writer()
        .bytes(1, ByteArray(10)).string(4, "Android").string(5, deviceName).bytes(6, ByteArray(7)).build()

    @Test
    fun `the device name is written as its length only`() {
        val lines = AaSessionProbe.discoveryRequestLines(request(name))
        assertEquals(
            listOf("  icon field 1 (10B)", "  label_text='Android'", "  device_name: ${name.length} chars", "  phone_info (7B)"),
            lines,
        )
        lines.forEach { line -> name.split(" ").forEach { assertFalse(line, it in line) } }
    }

    @Test
    fun `an empty device name says so`() {
        assertEquals("  device_name: empty", AaSessionProbe.discoveryRequestLines(request(""))[2])
    }

    @Test
    fun `a request that does not parse gives one line`() {
        val lines = AaSessionProbe.discoveryRequestLines(byteArrayOf(0x0A, 0x7F))
        assertEquals(1, lines.size)
        assertEquals(true, lines[0].startsWith("  could not parse discovery request"))
    }
}
