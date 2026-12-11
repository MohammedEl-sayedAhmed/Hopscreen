package io.github.mohammedelsayedahmed.hopscreen.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #42: replays channel 13 and channel 14 messages in the shapes seen in recorded car drives (with the
 * Protocol sniffer on) through [AaStatusLog], and checks the lines against the states in those logs.
 *
 * The fixtures have the recorded field layout and size of each message:
 * - Playback status, 19 B or 20 B: state = 1, a 7-letter app name = 2, position = 3, then fields 4, 5
 *   and 6 as booleans. Never cut: the 32-byte preview holds all of it.
 * - Phone status, no call, 2 B: field 2 (signal strength) = 0 only.
 * - Phone status, one call, 44 B to 57 B: field 1 = the call (state 1, duration 2, number 3, name 4,
 *   number type 5), then field 2 = 0 after it. The preview is cut at 32 bytes, inside the name; the
 *   part after the cut is rebuilt from the recorded sizes.
 * - Phone status, a call with a picture, 1057 B, 117775 B, 132523 B: the same, with the picture as field 6.
 *
 * Every value in the fixtures is made up.
 */
class AaStatusRecordedReplayTest {

    private val lines = mutableListOf<String>()
    private val status = AaStatusLog { lines += it }
    private val media = AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS
    private val phone = AaServiceDiscovery.CHANNEL_PHONE_STATUS

    private val app = "Tunebox"
    private val numbers = mapOf(12 to "+99000000000", 15 to "+99000000000000")

    private fun name(length: Int) = "N".repeat(length)

    private fun playback(state: Int, seconds: Long) = AaProtobuf.Writer()
        .int(1, state).string(2, app).varint(3, seconds).bool(4, false).bool(5, false).bool(6, false).build()

    /** A call as the recorded ones: number, name, number type, an optional picture, then the signal field. */
    private fun phoneStatus(state: Int, numberLength: Int, nameLength: Int, typeLength: Int = 6, picture: Int? = null): ByteArray {
        val call = AaProtobuf.Writer()
            .int(1, state).int(2, 0).string(3, numbers.getValue(numberLength)).string(4, name(nameLength))
            .string(5, "T".repeat(typeLength))
            .apply { if (picture != null) bytes(6, ByteArray(picture) { (it * 7).toByte() }) }
            .build()
        return AaProtobuf.Writer().message(1, call).int(2, 0).build()
    }

    private val noCall = AaProtobuf.Writer().int(2, 0).build()

    private fun onMedia(state: Int, seconds: Long) = status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(state, seconds))
    private fun onPhone(body: ByteArray) = status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, body)

    @Test
    fun `fixtures have the recorded sizes and the recorded first 32 bytes layout`() {
        assertEquals(19, playback(2, seconds = 1).size)
        assertEquals(20, playback(2, seconds = 1380).size)
        assertEquals(2, noCall.size)
        assertEquals(44, phoneStatus(1, 12, 12).size)
        assertEquals(45, phoneStatus(4, 12, 13).size)
        assertEquals(48, phoneStatus(1, 15, 13).size)
        assertEquals(53, phoneStatus(1, 12, 21).size)
        assertEquals(57, phoneStatus(1, 15, 28, typeLength = 0).size)
        assertEquals(1057, phoneStatus(3, 12, 12, picture = 1009).size)
        assertEquals(117775, phoneStatus(1, 15, 13, picture = 117721).size)
        assertEquals(132523, phoneStatus(1, 12, 21, picture = 132464).size)
        // The recorded previews of a call start 0A <len> 08 <state> 10 00 1A <number length>.
        val head = phoneStatus(4, 12, 13)
        assertEquals(listOf(0x0A, 41, 0x08, 4, 0x10, 0, 0x1A, 12), head.take(8).map { it.toInt() and 0xFF })
    }

    @Test
    fun `a music session with a call`() {
        onPhone(noCall)
        onMedia(1, 0)
        onMedia(2, 1380)
        onMedia(3, 1369)
        for (s in 1370L..1374L) onMedia(2, s)
        onPhone(phoneStatus(4, 12, 13))
        onMedia(3, 1447)
        onPhone(phoneStatus(1, 12, 13))
        onPhone(phoneStatus(1, 12, 13))
        onPhone(noCall)
        for (s in 1448L..1450L) onMedia(2, s)

        assertEquals(
            listOf(
                "call status: none",
                "media status: STOPPED (app=Tunebox, at 0 s)",
                "media status: PLAYING (app=Tunebox, at 1380 s)",
                "media status: PAUSED (app=Tunebox, at 1369 s)",
                "media status: PLAYING (app=Tunebox, at 1370 s)",
                "call status: INCOMING",
                "media status: PAUSED (app=Tunebox, at 1447 s)",
                "call status: IN_CALL",
                "call status: none",
                "media status: PLAYING (app=Tunebox, at 1448 s)",
            ),
            lines,
        )
    }

    @Test
    fun `music that stops after a few seconds ends in PAUSED`() {
        onMedia(1, 0)
        onMedia(2, 1)
        onMedia(1, 778)
        onMedia(2, 779)
        onMedia(3, 778)

        assertEquals(
            listOf(
                "media status: STOPPED (app=Tunebox, at 0 s)",
                "media status: PLAYING (app=Tunebox, at 1 s)",
                "media status: STOPPED (app=Tunebox, at 778 s)",
                "media status: PLAYING (app=Tunebox, at 779 s)",
                "media status: PAUSED (app=Tunebox, at 778 s)",
            ),
            lines,
        )
    }

    @Test
    fun `a call that ends with a picture message`() {
        onPhone(noCall)
        onPhone(phoneStatus(1, 12, 12))
        onPhone(phoneStatus(3, 12, 12, picture = 1009))
        onPhone(noCall)

        assertEquals(listOf("call status: none", "call status: IN_CALL", "call status: INACTIVE", "call status: none"), lines)
    }

    @Test
    fun `every recorded call shape gives its state`() {
        val shapes = listOf(
            phoneStatus(1, 15, 13) to "IN_CALL",
            phoneStatus(1, 12, 21) to "IN_CALL",
            phoneStatus(1, 15, 28, typeLength = 0) to "IN_CALL",
            phoneStatus(1, 15, 13, picture = 117721) to "IN_CALL",
            phoneStatus(1, 12, 21, picture = 132464) to "IN_CALL",
        )
        for ((body, state) in shapes) {
            assertEquals("call status: $state", AaStatusLog.callStates(body)?.let(AaStatusLog::callLine))
        }
    }

    @Test
    fun `a body cut at 32 bytes, as in the log preview, is unreadable and leaks nothing`() {
        // The app decodes the whole message; only the log preview is cut. A cut body must not crash or leak.
        onPhone(phoneStatus(4, 12, 13).copyOf(32))

        assertEquals(listOf("call status: unreadable (32B)"), lines)
        assertFalse(lines.single().contains(numbers.getValue(12)))
    }

    @Test
    fun `no line holds the number, the name or the picture`() {
        onPhone(phoneStatus(4, 15, 28, typeLength = 0))
        onPhone(phoneStatus(1, 12, 21, picture = 132464))
        onPhone(noCall)

        assertEquals(3, lines.size)
        lines.forEach { line ->
            numbers.values.forEach { assertFalse(line, line.contains(it)) }
            assertFalse(line, line.contains("NNNN"))
            assertTrue(line, line.length < 40)
        }
    }
}
