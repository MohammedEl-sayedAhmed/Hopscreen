package io.github.mohammedelsayedahmed.hopscreen.aa

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The voice key toward Android Auto (#141). All bytes are made up in the shapes of aasdk's protos. */
class AaKeysTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun inputService(): ByteArray {
        val services = AaProtobuf.parse(AaServiceDiscovery.build()).filter { it.number == 1 }.mapNotNull { it.bytes }
        return services.single { s ->
            AaProtobuf.parse(s).any { it.number == 1 && it.varint == AaServiceDiscovery.CHANNEL_INPUT_SOURCE.toLong() }
        }
    }

    @Test
    fun `the input service declares key 84 as one packed field before the touchscreen`() {
        // Service{id=8, input_source_service=4 {keycodes_supported=1 [84], touchscreen=2 {1920, 720}}}
        val expected = bytes(
            0x08, 0x08, 0x22, 0x0B,
            0x0A, 0x01, 0x54,
            0x12, 0x06, 0x08, 0x80, 0x0F, 0x10, 0xD0, 0x05,
        )
        assertArrayEquals(expected, inputService())
    }

    @Test
    fun `a key report has the timestamp and one key with metastate 0`() {
        // InputReport{timestamp=1000, key_event=4 {keys=1 {keycode=84, down=true, metastate=0, longpress=false}}}
        val expected = bytes(
            0x08, 0xE8, 0x07,
            0x22, 0x0A,
            0x0A, 0x08, 0x08, 0x54, 0x10, 0x01, 0x18, 0x00, 0x20, 0x00,
        )
        assertArrayEquals(expected, AaKeys.keyReport(AaKeys.KEYCODE_SEARCH, down = true, timestampUs = 1000))
    }

    @Test
    fun `a key-up report differs only in the down flag`() {
        val down = AaKeys.keyReport(231, down = true, timestampUs = 5)
        val up = AaKeys.keyReport(231, down = false, timestampUs = 5)
        // keycode 231 is a two-byte varint: E7 01.
        assertArrayEquals(bytes(0x08, 0x05, 0x22, 0x0B, 0x0A, 0x09, 0x08, 0xE7, 0x01, 0x10, 0x00, 0x18, 0x00, 0x20, 0x00), up)
        assertEquals(down.size, up.size)
        assertEquals(1, down.indices.count { down[it] != up[it] })
    }

    private class FakeSession(private val ok: Boolean = true) {
        val sent = mutableListOf<Pair<Int, Boolean>>()
        val send: (Int, Boolean) -> Boolean = { code, down -> sent += code to down; ok }
    }

    @Test
    fun `a request sends key-down and then key-up`() {
        val session = FakeSession()
        val lines = mutableListOf<String>()
        assertEquals(AssistantResult.SENT, AssistantKey(now = { 0L }).request("test", 84, session.send, lines::add))
        assertEquals(listOf(84 to true, 84 to false), session.sent)
        assertEquals(listOf("assistant request from test: key 84 (SEARCH) down+up sent"), lines)
    }

    @Test
    fun `without a session no key goes out and one line is logged`() {
        val lines = mutableListOf<String>()
        assertEquals(AssistantResult.NO_SESSION, AssistantKey(now = { 0L }).request("bluetooth", 84, null, lines::add))
        assertEquals(listOf("assistant request from bluetooth: no Android Auto session, key 84 (SEARCH) not sent"), lines)
    }

    @Test
    fun `a second request within 1 second is ignored`() {
        var clock = 10_000L
        val key = AssistantKey(now = { clock })
        val session = FakeSession()
        val lines = mutableListOf<String>()
        assertEquals(AssistantResult.SENT, key.request("a", 84, session.send, lines::add))
        clock += 999
        assertEquals(AssistantResult.IGNORED, key.request("b", 84, session.send, lines::add))
        assertEquals("assistant request from b: ignored, 999 ms after the last key", lines.last())
        clock += 1
        assertEquals(AssistantResult.SENT, key.request("c", 84, session.send, lines::add))
        assertEquals(4, session.sent.size)
    }

    @Test
    fun `the age of the last key counts only a key that went out`() {
        var clock = 10_000L
        val key = AssistantKey(now = { clock })
        assertNull(key.msSinceLastKey())
        key.request("a", 84, null) {}
        key.request("a", 84, FakeSession(ok = false).send) {}
        assertNull(key.msSinceLastKey())
        key.request("a", 84, FakeSession().send) {}
        assertEquals(0L, key.msSinceLastKey())
        clock += 700
        // Ignored, so it does not start the time again.
        key.request("b", 84, FakeSession().send) {}
        assertEquals(700L, key.msSinceLastKey())
    }

    @Test
    fun `a request without a session does not start the 1 second guard`() {
        val key = AssistantKey(now = { 0L })
        val session = FakeSession()
        assertEquals(AssistantResult.NO_SESSION, key.request("a", 84, null) {})
        assertEquals(AssistantResult.SENT, key.request("b", 84, session.send) {})
    }

    @Test
    fun `a failed send is logged and is reported`() {
        val session = FakeSession(ok = false)
        val lines = mutableListOf<String>()
        assertEquals(AssistantResult.FAILED, AssistantKey(now = { 0L }).request("debug", 231, session.send, lines::add))
        assertEquals(listOf(231 to true), session.sent)
        assertEquals("assistant request from debug: key 231 (VOICE_ASSIST) down+up send failed", lines.single())
    }

    @Test
    fun `the key binding request line lists packed key codes`() {
        // KeyBindingRequest{keycodes=1 packed [3, 84, 231]}
        assertEquals(
            "RX INPUT_BINDING_REQUEST keycodes=[3, 84 (SEARCH), 231 (VOICE_ASSIST)] -> OK",
            AaKeys.bindingRequestLine(bytes(0x0A, 0x04, 0x03, 0x54, 0xE7, 0x01)),
        )
    }

    @Test
    fun `the key binding request line also reads key codes that are not packed`() {
        assertEquals("RX INPUT_BINDING_REQUEST keycodes=[4, 84 (SEARCH)] -> OK", AaKeys.bindingRequestLine(bytes(0x08, 0x04, 0x08, 0x54)))
        assertEquals("RX INPUT_BINDING_REQUEST keycodes=[] -> OK", AaKeys.bindingRequestLine(ByteArray(0)))
    }

    @Test
    fun `an unreadable key binding request still gets a line`() {
        assertEquals("RX INPUT_BINDING_REQUEST unreadable (2B) -> OK", AaKeys.bindingRequestLine(bytes(0x0A, 0x7F)))
    }

    @Test
    fun `the voice session notification reads start and end`() {
        assertEquals("RX VOICE_SESSION_NOTIFICATION start", AaKeys.voiceSessionLine(bytes(0x08, 0x01)))
        assertEquals("RX VOICE_SESSION_NOTIFICATION end", AaKeys.voiceSessionLine(bytes(0x08, 0x02)))
        assertEquals("RX VOICE_SESSION_NOTIFICATION status=7", AaKeys.voiceSessionLine(bytes(0x08, 0x07)))
        assertEquals("RX VOICE_SESSION_NOTIFICATION no status", AaKeys.voiceSessionLine(ByteArray(0)))
        assertEquals("RX VOICE_SESSION_NOTIFICATION unreadable (2B)", AaKeys.voiceSessionLine(bytes(0x0A, 0x7F)))
    }

    @Test
    fun `the microphone request line lists the fields that are present`() {
        assertEquals("RX MICROPHONE_REQUEST open=true", AaKeys.microphoneRequestLine(bytes(0x08, 0x01)))
        assertEquals("RX MICROPHONE_REQUEST open=false", AaKeys.microphoneRequestLine(bytes(0x08, 0x00)))
        assertEquals(
            "RX MICROPHONE_REQUEST open=true anc_enabled=true ec_enabled=false max_unacked=2",
            AaKeys.microphoneRequestLine(bytes(0x08, 0x01, 0x10, 0x01, 0x18, 0x00, 0x20, 0x02)),
        )
        assertEquals("RX MICROPHONE_REQUEST unreadable (2B)", AaKeys.microphoneRequestLine(bytes(0x0A, 0x7F)))
    }

    @Test
    fun `packed varints round-trip`() {
        val written = AaProtobuf.Writer().packed(1, listOf(3L, 84L, 231L)).build()
        assertArrayEquals(bytes(0x0A, 0x04, 0x03, 0x54, 0xE7, 0x01), written)
        assertEquals(listOf(3L, 84L, 231L), AaProtobuf.varints(AaProtobuf.parse(written), 1))
    }
}
