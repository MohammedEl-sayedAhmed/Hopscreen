package io.github.mohammedelsayedahmed.hopscreen.aa

/**
 * Keys toward Android Auto, and the log lines of the messages around a voice question (#141).
 *
 * Shapes, from aasdk's `aap_protobuf` protos:
 * - `InputReport` (input channel, message 32769): timestamp = 1 (required), key_event = 4.
 *   `KeyEvent`: keys = 1 (repeated `Key`). `Key`: keycode = 1, down = 2, metastate = 3 (all three
 *   required), longpress = 4.
 * - `InputSourceService.keycodes_supported` = 1, packed. The phone drops a key that is not in it.
 * - `KeyBindingRequest` (input channel, message 32770): keycodes = 1, packed.
 * - `VoiceSessionNotification` (control channel, message 17): status = 1 (START 1, END 2).
 * - `MicrophoneRequest` (microphone channel, message 32773): open = 1, anc_enabled = 2,
 *   ec_enabled = 3, max_unacked = 4.
 *
 * Key code 84 (`KEYCODE_SEARCH`) is the voice key: openauto sends it for its voice button, and
 * headunit-revived changes 231 (`KEYCODE_VOICE_ASSIST`) to 84 before it sends.
 *
 * No line here holds personal data: only numbers and flags.
 */
internal object AaKeys {

    /** `KEYCODE_SEARCH`: Android Auto starts its assistant on this key. */
    const val KEYCODE_SEARCH = 84

    /** `KEYCODE_VOICE_ASSIST`: not declared to the phone; only the debug trigger sends it, to compare. */
    const val KEYCODE_VOICE_ASSIST = 231

    // Android Auto's own pages (#253), and a call. From aasdk's `KeyCode.proto`. The test buttons of #239 have them all.
    const val KEYCODE_HOME = 3
    const val KEYCODE_CALL = 5
    const val KEYCODE_ENDCALL = 6
    const val KEYCODE_MEDIA = 65537
    const val KEYCODE_NAVIGATION = 65538
    const val KEYCODE_TEL = 65540

    /** The key codes in the service discovery reply. */
    val SUPPORTED = listOf(KEYCODE_SEARCH)

    /** The key codes in the reply while the new car screen is on: the voice key, one for each [AaPage], and the two of a call (#257). */
    val SUPPORTED_WITH_NEW_SCREEN = listOf(
        KEYCODE_HOME, KEYCODE_CALL, KEYCODE_ENDCALL, KEYCODE_SEARCH, KEYCODE_MEDIA, KEYCODE_NAVIGATION, KEYCODE_TEL,
    )

    /** The key codes in the reply while the test buttons are on. */
    val SUPPORTED_WITH_TEST_BUTTONS = listOf(
        KEYCODE_HOME, KEYCODE_CALL, KEYCODE_ENDCALL, KEYCODE_SEARCH, KEYCODE_MEDIA, KEYCODE_NAVIGATION, KEYCODE_TEL,
    )

    /**
     * Sends one press and one release of [keycode], and says what became of them. [send] sends one key event and returns
     * true when it went out. It is null when no session that takes the key runs.
     */
    fun press(keycode: Int, send: ((keycode: Int, down: Boolean) -> Boolean)?): KeyResult = when {
        send == null -> KeyResult.NO_SESSION
        send(keycode, true) && send(keycode, false) -> KeyResult.SENT
        else -> KeyResult.FAILED
    }

    /** The `InputReport` of one key event; metastate is always 0 and longpress always false. */
    fun keyReport(keycode: Int, down: Boolean, timestampUs: Long): ByteArray {
        val key = AaProtobuf.Writer()
            .int(1, keycode)      // keycode
            .bool(2, down)        // down
            .int(3, 0)            // metastate (required)
            .bool(4, false)       // longpress
            .build()
        val keyEvent = AaProtobuf.Writer().message(1, key).build() // keys (repeated)
        return AaProtobuf.Writer()
            .varint(1, timestampUs) // timestamp (us)
            .message(4, keyEvent)   // key_event
            .build()
    }

    /** A key code with its name, when it has one here. */
    fun keyName(keycode: Long): String = when (keycode) {
        KEYCODE_SEARCH.toLong() -> "$keycode (SEARCH)"
        KEYCODE_VOICE_ASSIST.toLong() -> "$keycode (VOICE_ASSIST)"
        else -> "$keycode"
    }

    /** The log line of a `KeyBindingRequest`: the key codes that Android Auto asks for. */
    fun bindingRequestLine(body: ByteArray): String {
        val codes = runCatching { AaProtobuf.varints(AaProtobuf.parse(body), 1) }.getOrNull()
            ?: return "RX INPUT_BINDING_REQUEST unreadable (${body.size}B) -> OK"
        return "RX INPUT_BINDING_REQUEST keycodes=${codes.joinToString(", ", "[", "]") { keyName(it) }} -> OK"
    }

    /** The log line of a `VoiceSessionNotification`. */
    fun voiceSessionLine(body: ByteArray): String {
        val fields = runCatching { AaProtobuf.parse(body) }.getOrNull()
            ?: return "RX VOICE_SESSION_NOTIFICATION unreadable (${body.size}B)"
        val status = fields.firstOrNull { it.number == 1 && it.wireType == AaProtobuf.WIRE_VARINT }?.varint
        val text = when (status) {
            1L -> "start"
            2L -> "end"
            null -> "no status"
            else -> "status=$status"
        }
        return "RX VOICE_SESSION_NOTIFICATION $text"
    }

    /** The log line of a `MicrophoneRequest`: `open`, then each other field that is present. */
    fun microphoneRequestLine(body: ByteArray): String {
        val fields = runCatching { AaProtobuf.parse(body) }.getOrNull()
            ?: return "RX MICROPHONE_REQUEST unreadable (${body.size}B)"
        fun value(number: Int) = fields.firstOrNull { it.number == number && it.wireType == AaProtobuf.WIRE_VARINT }?.varint
        val open = value(1) == 1L
        val extras = listOf(2 to "anc_enabled", 3 to "ec_enabled", 4 to "max_unacked").mapNotNull { (number, name) ->
            value(number)?.let { v -> if (number == 4) "$name=$v" else "$name=${v == 1L}" }
        }
        return (listOf("RX MICROPHONE_REQUEST open=$open") + extras).joinToString(" ")
    }
}

/** What became of one press of a key, with the words for the log. */
internal enum class KeyResult(val log: String) {
    SENT("down+up sent"),
    NO_SESSION("not sent, no Android Auto session that takes it"),
    FAILED("send failed"),
}

/**
 * The pages of Android Auto that the new car screen opens (#253). A key was tested for each of them with the real
 * Android Auto (#239). [log] goes into the log, so it never changes.
 */
internal enum class AaPage(val log: String, val keycode: Int) {
    MAPS("maps", AaKeys.KEYCODE_NAVIGATION),
    MUSIC("music", AaKeys.KEYCODE_MEDIA),
    PHONE("phone", AaKeys.KEYCODE_TEL),
    /** The list of all apps. */
    APPS("all apps", AaKeys.KEYCODE_HOME),
}

/** What became of one assistant request. */
enum class AssistantResult {
    /** The key went out. */
    SENT,
    /** Too soon after the last key, so nothing went out. */
    IGNORED,
    /** No Android Auto session with an open input channel. */
    NO_SESSION,
    /** The session ended while the key went out. */
    FAILED,
}

/**
 * Sends the voice key to Android Auto for one assistant request (#141): key-down, then key-up. A
 * request within [minGapMs] of the last sent key is ignored, so one button press that reaches the
 * app twice starts the assistant once. Each request writes one log line with its source and result.
 * Thread-safe.
 */
internal class AssistantKey(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val minGapMs: Long = MIN_GAP_MS,
) {
    private var lastSentAt: Long? = null

    /** The time since the last key that went out, or null when none did. */
    @Synchronized
    fun msSinceLastKey(): Long? = lastSentAt?.let { now() - it }

    /**
     * [send] sends one key event and returns true when it went out; it is null when no Android Auto
     * session with an open input channel runs.
     */
    @Synchronized
    fun request(source: String, keycode: Int, send: ((keycode: Int, down: Boolean) -> Boolean)?, log: (String) -> Unit): AssistantResult {
        val key = AaKeys.keyName(keycode.toLong())
        if (send == null) {
            log("assistant request from $source: no Android Auto session, key $key not sent")
            return AssistantResult.NO_SESSION
        }
        val age = msSinceLastKey()
        if (age != null && age < minGapMs) {
            log("assistant request from $source: ignored, $age ms after the last key")
            return AssistantResult.IGNORED
        }
        val at = now()
        val down = send(keycode, true)
        if (down) lastSentAt = at
        val sent = down && send(keycode, false)
        log("assistant request from $source: key $key down+up ${if (sent) "sent" else "send failed"}")
        return if (sent) AssistantResult.SENT else AssistantResult.FAILED
    }

    companion object {
        const val MIN_GAP_MS = 1_000L
    }
}
