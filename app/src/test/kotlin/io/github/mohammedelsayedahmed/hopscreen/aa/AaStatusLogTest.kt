package io.github.mohammedelsayedahmed.hopscreen.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * #131: the playback state and the call state as one line per change. The messages have the shapes
 * and sizes of real sessions; every value in them is made up.
 */
class AaStatusLogTest {

    private val lines = mutableListOf<String>()
    private val status = AaStatusLog { lines += it }

    private val media = AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS
    private val phone = AaServiceDiscovery.CHANNEL_PHONE_STATUS

    // Made-up personal values. None of them may reach a log line.
    private val number = "+10000000000000"
    private val callerId = "Made Up Name1"
    private val numberType = "Other"
    private val thumbnail = Random(131).nextBytes(132_000)
    private val song = "Imaginary Song Title"
    private val artist = "Nobody In Particular"

    private fun playback(state: Int, app: String = "Tunebox", seconds: Long = 30) = AaProtobuf.Writer()
        .int(1, state).string(2, app).varint(3, seconds).bool(4, false).bool(5, false).bool(6, false).build()

    private fun call(state: Int, picture: Boolean = false): ByteArray = AaProtobuf.Writer()
        .int(1, state).int(2, 0).string(3, number).string(4, callerId).string(5, numberType)
        .apply { if (picture) bytes(6, thumbnail) }
        .build()

    private fun phoneStatus(vararg calls: ByteArray): ByteArray =
        AaProtobuf.Writer().apply { calls.forEach { message(1, it) } }.build()

    /** The message the phone sends when no call is on: only signal_strength = 0. */
    private val noCall = AaProtobuf.Writer().int(2, 0).build()

    private fun metadata() = AaProtobuf.Writer()
        .string(1, song).string(2, artist).string(3, "Some Album").bytes(4, thumbnail).build()

    // --- the shapes match the sizes seen in real logs ---

    @Test
    fun `fixtures have the sizes of real messages`() {
        // A 7-letter app name: 19 B under 128 s, 20 B from 128 s (the position needs a second byte).
        assertEquals(19, playback(2, seconds = 100).size)
        assertEquals(20, playback(2, seconds = 1988).size)
        assertEquals("no call", 2, noCall.size)
        assertEquals("a call without a picture", 45, phoneStatus(call(4)).size)
        assertTrue("a call with a picture", phoneStatus(call(1, picture = true)).size > 132_000)
    }

    // --- media playback status ---

    @Test
    fun `decodes state, app and position`() {
        val s = AaStatusLog.mediaStatus(playback(3, app = "Tunebox", seconds = 1988))

        assertEquals(AaStatusLog.MediaStatus(3, "Tunebox", 1988), s)
    }

    @Test
    fun `one line per state change, not one per second`() {
        for (second in 1L..5L) status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2, seconds = second))
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(3, seconds = 5))
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(3, seconds = 5))
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2, seconds = 6))

        assertEquals(
            listOf(
                "media status: PLAYING (app=Tunebox, at 1 s)",
                "media status: PAUSED (app=Tunebox, at 5 s)",
                "media status: PLAYING (app=Tunebox, at 6 s)",
            ),
            lines,
        )
    }

    @Test
    fun `a new app is a change`() {
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2, app = "Tunebox"))
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2, app = "Radio Two"))

        assertEquals("media status: PLAYING (app=Radio Two, at 30 s)", lines.last())
        assertEquals(2, lines.size)
    }

    @Test
    fun `reset logs the state again on a new connection`() {
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(1))
        status.reset()
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(1))

        assertEquals(listOf("media status: STOPPED (app=Tunebox, at 30 s)", "media status: STOPPED (app=Tunebox, at 30 s)"), lines)
    }

    @Test
    fun `an unknown state is logged by number`() {
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(7))

        assertEquals("media status: state7 (app=Tunebox, at 30 s)", lines.single())
    }

    @Test
    fun `a status without app or position still logs the state`() {
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, AaProtobuf.Writer().int(1, 2).build())

        assertEquals("media status: PLAYING (app=?)", lines.single())
    }

    @Test
    fun `an unreadable status is logged once until it changes`() {
        val broken = byteArrayOf(0x08, 0x82.toByte()) // a varint that never ends
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, broken)
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, broken)
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, AaProtobuf.Writer().string(2, "Tunebox").build()) // no state
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2))

        assertEquals(listOf("media status: unreadable (2B)", "media status: PLAYING (app=Tunebox, at 30 s)"), lines)
    }

    @Test
    fun `the app name is one short line`() {
        assertEquals("Tunebox", AaStatusLog.appName(" Tune\nbox\u0000 "))
        assertEquals(40, AaStatusLog.appName("x".repeat(100)).length)
        assertNull(AaStatusLog.mediaStatus(AaProtobuf.Writer().int(1, 2).string(2, "\n\r").build())?.app)
    }

    @Test
    fun `the app name drops format characters and line separators`() {
        val bidi = "\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"
        val zeroWidth = "\u200B\u200C\u200D\uFEFF"
        assertEquals("Tunebox", AaStatusLog.appName("Tu${bidi}ne${zeroWidth}box"))
        assertEquals("Tunebox", AaStatusLog.appName("Tune\u2028box\u2029"))
        assertEquals("Radio \u0645\u0635\u0631", AaStatusLog.appName("Radio \u0645\u0635\u0631")) // Arabic letters stay
        // The 40-character cut never leaves half of a two-unit character.
        val name = "x".repeat(39) + "\uD83C\uDFB5"
        assertEquals("x".repeat(39), AaStatusLog.appName(name))
    }

    @Test
    fun `the song data message is never decoded`() {
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_METADATA, metadata())
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_METADATA, playback(2)) // even if it looked like a status

        assertTrue(lines.isEmpty())
    }

    @Test
    fun `other channels and messages are ignored`() {
        status.onMessage(AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2))
        status.onMessage(media, 7, playback(2))
        status.onMessage(media, null, playback(2))
        status.onMessage(phone, 0x8002, phoneStatus(call(4)))

        assertTrue(lines.isEmpty())
    }

    // --- phone status ---

    @Test
    fun `one line per call state change`() {
        val incoming = phoneStatus(call(4, picture = false))
        val incomingWithPicture = phoneStatus(call(4, picture = true))
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, noCall)
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, incoming)
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, incomingWithPicture)
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(1, picture = true)))
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, noCall)
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, noCall)

        assertEquals(
            listOf("call status: none", "call status: INCOMING", "call status: IN_CALL", "call status: none"),
            lines,
        )
    }

    @Test
    fun `every call state has a name`() {
        val names = (1..7).map { AaStatusLog.callStateName(it.toLong()) }

        assertEquals(listOf("IN_CALL", "ON_HOLD", "INACTIVE", "INCOMING", "CONFERENCED", "MUTED", "state7"), names)
    }

    @Test
    fun `two calls are both listed`() {
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(1), call(2)))

        assertEquals("call status: IN_CALL, ON_HOLD", lines.single())
    }

    @Test
    fun `a call that rings, runs or is on hold is in progress`() {
        fun after(vararg calls: ByteArray): Boolean {
            status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(*calls))
            return status.callInProgress
        }
        assertFalse("before the first status", status.callInProgress)
        listOf(1, 2, 4, 5, 6).forEach { assertTrue("state $it", after(call(it))) }
        assertFalse("an inactive call", after(call(3)))
        assertTrue("one inactive, one active", after(call(3), call(1)))
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, noCall)
        assertFalse("no call", status.callInProgress)

        after(call(1))
        status.reset()
        assertFalse("a new connection", status.callInProgress)
    }

    @Test
    fun `at most 8 call states in a line, and the capped line is the change key`() {
        val ten = Array(10) { call(if (it < 9) 1 else 2) }
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(*ten))
        // A change after the cap does not change the line, so it gives no new line.
        val tenOther = Array(10) { call(if (it < 9) 1 else 3) }
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(*tenOther))
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(*Array(8) { call(1) }))

        assertEquals(
            listOf(
                "call status: " + List(8) { "IN_CALL" }.joinToString(", ") + ", +2 more",
                "call status: " + List(8) { "IN_CALL" }.joinToString(", "),
            ),
            lines,
        )
    }

    @Test
    fun `reading a call stops at its state`() {
        // A call whose picture field claims 100,000 bytes but has 10: a full parse throws, the state is still read.
        val cut = AaProtobuf.Writer().int(1, 4).build() + byteArrayOf(0x32, 0xA0.toByte(), 0x8D.toByte(), 0x06) + ByteArray(10)
        assertEquals(listOf(4L), AaStatusLog.callStates(phoneStatus(cut)))

        // A state after the other fields is still found.
        val stateLast = AaProtobuf.Writer().string(3, number).bytes(6, thumbnail).int(1, 2).build()
        assertEquals(listOf(2L), AaStatusLog.callStates(phoneStatus(stateLast)))
    }

    @Test
    fun `a broken phone status is unreadable, never an exception`() {
        val outerTooLong = byteArrayOf(0x0A, 0x7F, 0x08, 0x01) // a call that claims 127 bytes
        val badWireType = byteArrayOf(0x0F) // wire type 7
        val cutFixed = byteArrayOf(0x09, 0x01) // a fixed64 with 1 of its 8 bytes
        val hugeLength = byteArrayOf(0x0A, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x0F)

        listOf(outerTooLong, badWireType, cutFixed, hugeLength).forEach { assertNull(AaStatusLog.callStates(it)) }
    }

    @Test
    fun `a call without a state is unreadable`() {
        val stateless = AaProtobuf.Writer().string(3, number).build()
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(stateless))

        assertEquals("call status: unreadable (${phoneStatus(stateless).size}B)", lines.single())
    }

    // --- privacy and safety ---

    @Test
    fun `no number, caller, number type, picture or song data in any line`() {
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(4, picture = true)))
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(1), call(2, picture = true)))
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_METADATA, metadata())
        status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2))
        val text = lines.joinToString("\n")

        val pictureHex = thumbnail.take(4).joinToString(" ") { "%02X".format(it) }
        val forbidden = listOf(number, "10000000000000", callerId, "Made Up", numberType, song, artist, "Some Album", pictureHex)
        forbidden.forEach { assertFalse("'$it' leaked into: $text", it in text) }
        assertEquals(3, lines.size)
    }

    @Test
    fun `random bytes never throw and give only status lines`() {
        val random = Random(2026_12_09)
        repeat(2_000) {
            val body = random.nextBytes(random.nextInt(0, 64))
            status.onMessage(if (it % 2 == 0) media else phone, 0x8001, body)
        }

        assertTrue(lines.all { it.startsWith("media status: ") || it.startsWith("call status: ") })
    }

    // --- the music for the rules of a late Bluetooth connection (#233) ---

    @Test
    fun `each change of the playback state is passed on, and a new connection makes it unknown`() {
        val music = mutableListOf<AaStatusLog.Music?>()
        val status = AaStatusLog(onMusic = { music += it }) {}
        // PLAYING, a new position only, PAUSED, STOPPED, PLAYING.
        listOf(playback(2, seconds = 1), playback(2, seconds = 2), playback(3), playback(1), playback(2))
            .forEach { status.onMessage(media, AaStatusLog.MSG_PLAYBACK_STATUS, it) }
        status.onMessage(phone, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(1)))
        status.reset()

        assertEquals(
            listOf(AaStatusLog.Music.PLAYING, AaStatusLog.Music.PAUSED, AaStatusLog.Music.STOPPED, AaStatusLog.Music.PLAYING, null),
            music,
        )
    }
}
