package io.github.mohammedelsayedahmed.hopscreen.aa

/**
 * Reads the two status channels that Android Auto fills for the head unit, and logs one line when
 * the music's playback state or the call state changes (#131). The size of each message is logged
 * elsewhere, as before; this adds what the size cannot show.
 *
 * Shapes, from aasdk's `aap_protobuf` protos, checked against the hex previews of real sessions
 * (verbose protocol logging):
 * - `MediaPlaybackStatus` (channel 13, message 0x8001): state = 1 (STOPPED 1, PLAYING 2, PAUSED 3),
 *   media_source = 2 (the music app's name), playback_seconds = 3, shuffle = 4, repeat = 5,
 *   repeat_one = 6.
 * - `PhoneStatus` (channel 14, message 0x8001): calls = 1 (repeated `Call`), signal_strength = 2.
 *   `Call`: phone_state = 1 (IN_CALL 1, ON_HOLD 2, INACTIVE 3, INCOMING 4, CONFERENCED 5, MUTED 6),
 *   call_duration_seconds = 2, caller_number = 3, caller_id = 4, caller_number_type = 5,
 *   caller_thumbnail = 6.
 *
 * Only the state fields, the position and the app name are read. The song data (message 0x8003 on
 * channel 13) and the caller's number, name, number type and picture never reach a log line.
 *
 * Not thread-safe: call it from the session's receive thread only.
 */
class AaStatusLog(private val log: (String) -> Unit) {

    internal data class MediaStatus(val state: Long, val app: String?, val seconds: Long?)

    private var lastMedia: String? = null
    private var lastCalls: String? = null

    /** Forgets the last states, so the first status of a new connection is logged. */
    fun reset() {
        lastMedia = null
        lastCalls = null
    }

    /** Logs a line if [body] changes a state. Never throws: a log line must not end the session. */
    fun onMessage(channelId: Int, messageId: Int?, body: ByteArray) {
        runCatching {
            when {
                channelId == AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS && messageId == MSG_PLAYBACK_STATUS ->
                    onPlaybackStatus(body)
                channelId == AaServiceDiscovery.CHANNEL_PHONE_STATUS && messageId == MSG_PHONE_STATUS ->
                    onPhoneStatus(body)
            }
        }
    }

    private fun onPlaybackStatus(body: ByteArray) {
        val status = mediaStatus(body)
        // The position changes on every message (about one a second), so it is not part of the key.
        val key = if (status == null) UNREADABLE else "${status.state}|${status.app}"
        if (key == lastMedia) return
        lastMedia = key
        log(if (status == null) "media status: unreadable (${body.size}B)" else mediaLine(status))
    }

    private fun onPhoneStatus(body: ByteArray) {
        val states = callStates(body)
        val key = states?.joinToString(",") ?: UNREADABLE
        if (key == lastCalls) return
        lastCalls = key
        log(if (states == null) "call status: unreadable (${body.size}B)" else callLine(states))
    }

    companion object {
        /** `MediaPlaybackStatusMessageId.MEDIA_PLAYBACK_STATUS` on channel 13. */
        const val MSG_PLAYBACK_STATUS = 0x8001

        /** `MediaPlaybackStatusMessageId.MEDIA_PLAYBACK_METADATA`: song, artist, album and art. Never decoded. */
        const val MSG_PLAYBACK_METADATA = 0x8003

        /** `PhoneStatusMessageId.PHONE_STATUS` on channel 14. */
        const val MSG_PHONE_STATUS = 0x8001

        private const val UNREADABLE = "unreadable"
        private const val MAX_APP_NAME = 40

        /** The state, the app name and the position of a playback status, or null if [body] is not one. */
        internal fun mediaStatus(body: ByteArray): MediaStatus? {
            val fields = runCatching { AaProtobuf.parse(body) }.getOrNull() ?: return null
            fun varint(n: Int) = fields.lastOrNull { it.number == n && it.wireType == AaProtobuf.WIRE_VARINT }?.varint
            val state = varint(1) ?: return null
            val app = fields.lastOrNull { it.number == 2 && it.wireType == AaProtobuf.WIRE_LENGTH }
                ?.let { appName(AaProtobuf.utf8(it)) }
                ?.ifEmpty { null }
            return MediaStatus(state, app, varint(3))
        }

        /**
         * The state of each call in a phone status, in order; empty when there is no call; null if
         * [body] is not one. Reads field 1 of each call and nothing else.
         */
        internal fun callStates(body: ByteArray): List<Long>? = runCatching {
            AaProtobuf.parse(body)
                .filter { it.number == 1 && it.wireType == AaProtobuf.WIRE_LENGTH }
                .map { call ->
                    AaProtobuf.parse(call.bytes ?: ByteArray(0))
                        .firstOrNull { it.number == 1 && it.wireType == AaProtobuf.WIRE_VARINT }
                        ?.varint
                        ?: return null
                }
        }.getOrNull()

        /** The app name as one short line: no control characters (so no line break), at most [MAX_APP_NAME] characters. */
        internal fun appName(raw: String): String = raw.filterNot { it.isISOControl() }.trim().take(MAX_APP_NAME)

        internal fun mediaLine(status: MediaStatus): String =
            "media status: ${mediaStateName(status.state)} (app=${status.app ?: "?"}" +
                (status.seconds?.let { ", at $it s" } ?: "") + ")"

        internal fun callLine(states: List<Long>): String =
            "call status: " + if (states.isEmpty()) "none" else states.joinToString(", ") { callStateName(it) }

        internal fun mediaStateName(state: Long): String = when (state) {
            1L -> "STOPPED"
            2L -> "PLAYING"
            3L -> "PAUSED"
            else -> "state$state"
        }

        internal fun callStateName(state: Long): String = when (state) {
            1L -> "IN_CALL"
            2L -> "ON_HOLD"
            3L -> "INACTIVE"
            4L -> "INCOMING"
            5L -> "CONFERENCED"
            6L -> "MUTED"
            else -> "state$state"
        }
    }
}
