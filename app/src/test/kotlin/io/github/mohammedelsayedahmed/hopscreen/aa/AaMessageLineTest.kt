package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ProtocolSniffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #134: with the protocol sniffer on, no log line holds a caller's number or name, or song data, as
 * text or as hex. The messages have the shapes of real sessions; every value in them is made up.
 */
class AaMessageLineTest {

    private val media = AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS
    private val phone = AaServiceDiscovery.CHANNEL_PHONE_STATUS

    // Made-up personal values. None of them may reach a log line.
    private val number = "+10000000000000"
    private val callerId = "Made Up Name1"
    private val song = "Imaginary Song Title"
    private val artist = "Nobody In Particular"
    private val personal = listOf(number, callerId, song, artist)

    private fun call(state: Int) = AaProtobuf.Writer()
        .int(1, state).int(2, 0).string(3, number).string(4, callerId).string(5, "Other").build()

    private fun phoneStatus() = AaProtobuf.Writer().message(1, call(4)).int(2, 3).build()

    /** `MediaPlaybackMetadata`: song = 1, artist = 2, album = 3, duration_seconds = 6. */
    private fun songData() = AaProtobuf.Writer()
        .string(1, song).string(2, artist).string(3, "Made Up Album").int(6, 215).build()

    private fun playback() = AaProtobuf.Writer().int(1, 2).string(2, "Tunebox").varint(3, 30).build()

    /** The payload as it comes off the wire: a two-byte message id, then the body. */
    private fun payload(id: Int, body: ByteArray) = byteArrayOf((id shr 8).toByte(), id.toByte()) + body

    /** The lines the receive loop writes for one message with the sniffer on: its own line and the status line. */
    private fun sniffed(channelId: Int, payload: ByteArray): List<String> {
        val lines = mutableListOf<String>()
        val id = AaFraming.controlMessageId(payload)
        val body = payload.copyOfRange(2, payload.size)
        lines += AaMessageLine.text(channelId, id, body, sniffing = true)
        AaStatusLog { lines += it }.onMessage(channelId, id, body)
        return lines
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02X".format(it) }

    /** True when [line] holds [value] as text, or any four bytes of it as hex. */
    private fun leaks(line: String, value: String): Boolean {
        if (value in line) return true
        val bytes = value.toByteArray()
        return (0..bytes.size - 4).any { hex(bytes.copyOfRange(it, it + 4)) in line }
    }

    private fun assertNoLeak(lines: List<String>) {
        for (line in lines) for (value in personal) assertFalse("'$value' in: $line", leaks(line, value))
    }

    @Test
    fun `the plain hex preview of the made-up messages would show the values`() {
        // Proves the fixtures: without the fix, these previews are what the log got.
        val call = ProtocolSniffer.hexPreview(phoneStatus())
        assertTrue(leaks(call, number))
        assertTrue(leaks(call, callerId))
        val track = ProtocolSniffer.hexPreview(songData())
        assertTrue(leaks(track, song))
    }

    @Test
    fun `a phone status gets no hex`() {
        val lines = sniffed(phone, payload(AaStatusLog.MSG_PHONE_STATUS, phoneStatus()))
        assertNoLeak(lines)
        assertTrue(lines[0], lines[0].endsWith(" " + AaMessageLine.OMITTED))
        assertEquals("call status: INCOMING", lines[1])
    }

    @Test
    fun `every message on the phone-status channel gets no hex`() {
        for (id in listOf(0x8000, 0x8002, 0x8003, 0x0007)) {
            val lines = sniffed(phone, payload(id, phoneStatus()))
            assertNoLeak(lines)
            assertTrue(lines[0], AaMessageLine.OMITTED in lines[0])
        }
    }

    @Test
    fun `the song data gets no hex`() {
        val lines = sniffed(media, payload(AaStatusLog.MSG_PLAYBACK_METADATA, songData()))
        assertEquals(1, lines.size)
        assertNoLeak(lines)
        assertTrue(lines[0], lines[0].endsWith("(${songData().size}B) " + AaMessageLine.OMITTED))
    }

    @Test
    fun `the media browser and notification channels get no hex`() {
        for (channel in listOf(AaServiceDiscovery.CHANNEL_MEDIA_BROWSER, AaServiceDiscovery.CHANNEL_GENERIC_NOTIFICATION)) {
            val lines = sniffed(channel, payload(0x8001, songData()))
            assertNoLeak(lines)
            assertTrue(lines[0], AaMessageLine.OMITTED in lines[0])
        }
    }

    @Test
    fun `a message on the phone-status channel too short for an id gets no hex`() {
        assertEquals(
            "MESSAGE on ch14 msg#-1 (1B) " + AaMessageLine.OMITTED,
            AaMessageLine.text(phone, null, byteArrayOf(0x41), sniffing = true),
        )
    }

    @Test
    fun `the playback status keeps its preview`() {
        val body = playback()
        val lines = sniffed(media, payload(AaStatusLog.MSG_PLAYBACK_STATUS, body))
        assertTrue(lines[0], lines[0].endsWith("(${body.size}B) " + ProtocolSniffer.hexPreview(body)))
        assertFalse(AaMessageLine.OMITTED in lines[0])
        assertEquals("media status: PLAYING (app=Tunebox, at 30 s)", lines[1])
    }

    @Test
    fun `other channels keep their preview`() {
        val body = ByteArray(40) { it.toByte() }
        for (channel in listOf(AaServiceDiscovery.CHANNEL_SENSOR, AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO, AaServiceDiscovery.CHANNEL_INPUT_SOURCE)) {
            val line = AaMessageLine.text(channel, AaFraming.MSG_MEDIA_DATA, body, sniffing = true)
            assertTrue(line, line.endsWith(" " + ProtocolSniffer.hexPreview(body)))
        }
        assertEquals(
            "MESSAGE on SENSOR CHANNEL_OPEN_REQUEST (40B) " + ProtocolSniffer.hexPreview(body),
            AaMessageLine.text(AaServiceDiscovery.CHANNEL_SENSOR, AaFraming.MSG_CHANNEL_OPEN_REQUEST, body, sniffing = true),
        )
    }

    @Test
    fun `without the sniffer no line has a preview or the note`() {
        val body = phoneStatus()
        assertEquals(
            "MESSAGE on ch14 ${AaFraming.controlMessageName(AaStatusLog.MSG_PHONE_STATUS)} (${body.size}B)",
            AaMessageLine.text(phone, AaStatusLog.MSG_PHONE_STATUS, body, sniffing = false),
        )
        val other = AaMessageLine.text(AaServiceDiscovery.CHANNEL_SENSOR, AaFraming.MSG_CHANNEL_OPEN_REQUEST, body, sniffing = false)
        assertEquals("MESSAGE on SENSOR CHANNEL_OPEN_REQUEST (${body.size}B)", other)
    }

    @Test
    fun `holdsPersonalData covers only the personal messages`() {
        assertTrue(AaMessageLine.holdsPersonalData(phone, null))
        assertTrue(AaMessageLine.holdsPersonalData(media, AaStatusLog.MSG_PLAYBACK_METADATA))
        assertFalse(AaMessageLine.holdsPersonalData(media, AaStatusLog.MSG_PLAYBACK_STATUS))
        assertFalse(AaMessageLine.holdsPersonalData(media, null))
        assertFalse(AaMessageLine.holdsPersonalData(AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO, AaStatusLog.MSG_PLAYBACK_METADATA))
    }
}
