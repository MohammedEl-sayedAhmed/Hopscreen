package io.github.mohammedelsayedahmed.hopscreen.aa

/**
 * Reads the two status channels that Android Auto fills for the head unit, and logs one line when
 * the music's playback state or the call state changes (#131). The size of each message is logged
 * elsewhere, as before; this adds what the size cannot show.
 *
 * Shapes, from aasdk's `aap_protobuf` protos, checked against the hex previews of real sessions
 * (the "Protocol sniffer" developer setting):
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
 * Not thread-safe: call it from the session's receive thread only. [callInProgress] can be read from any thread.
 */
class AaStatusLog(
    /** Called with each change of the playback state; null when it is not known. */
    private val onMusic: (state: Music?) -> Unit = {},
    private val log: (String) -> Unit,
) {

    /** The playback state. [PAUSED] also stands for a state that the protos do not name. */
    enum class Music { PLAYING, PAUSED, STOPPED }

    internal data class MediaStatus(val state: Long, val app: String?, val seconds: Long?)

    private var lastMedia: String? = null
    private var lastCalls: String? = null

    /** True while the last phone status had a call that rings, runs or is on hold. */
    @Volatile
    var callInProgress = false
        private set

    /** Forgets the last states, so the first status of a new connection is logged. */
    fun reset() {
        lastMedia = null
        lastCalls = null
        callInProgress = false
        onMusic(null)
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
        onMusic(status?.let { music(it.state) })
    }

    private fun onPhoneStatus(body: ByteArray) {
        // The capped line is the key, so calls past the cap that change give no new line.
        val states = callStates(body)
        if (states != null) callInProgress = states.any { it != CALL_INACTIVE }
        val line = states?.let(::callLine)
        val key = line ?: UNREADABLE
        if (key == lastCalls) return
        lastCalls = key
        log(line ?: "call status: unreadable (${body.size}B)")
    }

    companion object {
        /** `MediaPlaybackStatusMessageId.MEDIA_PLAYBACK_STATUS` on channel 13. */
        const val MSG_PLAYBACK_STATUS = 0x8001

        /** `MediaPlaybackStatusMessageId.MEDIA_PLAYBACK_METADATA`: song, artist, album and art. Never decoded. */
        const val MSG_PLAYBACK_METADATA = 0x8003

        /** `PhoneStatusMessageId.PHONE_STATUS` on channel 14. */
        const val MSG_PHONE_STATUS = 0x8001

        private const val UNREADABLE = "unreadable"
        private const val CALL_INACTIVE = 3L
        private const val MAX_APP_NAME = 40

        /** At most this many call states in one line; the rest as `+N more`. */
        internal const val MAX_CALLS_SHOWN = 8

        private fun music(state: Long) = when (state) {
            1L -> Music.STOPPED
            2L -> Music.PLAYING
            else -> Music.PAUSED
        }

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
         * [body] is not one. Reads field 1 of each call and stops there: the number, the name and the
         * picture are skipped by their length and never copied.
         */
        internal fun callStates(body: ByteArray): List<Long>? = runCatching {
            val states = ArrayList<Long>()
            walk(body, 0, body.size) { number, wireType, _, start, end ->
                if (number == 1 && wireType == AaProtobuf.WIRE_LENGTH) {
                    states += callState(body, start, end) ?: throw IllegalArgumentException("a call without a state")
                }
                true
            }
            states
        }.getOrNull()

        /** Field 1 of the call in [data] from [from] to [to], or null; stops reading once it is found. */
        private fun callState(data: ByteArray, from: Int, to: Int): Long? {
            var state: Long? = null
            walk(data, from, to) { number, wireType, value, _, _ ->
                if (number == 1 && wireType == AaProtobuf.WIRE_VARINT) state = value
                state == null
            }
            return state
        }

        /**
         * Visits each field of [data] from [from] to [to] without copying: the field number, the wire
         * type, the value of a varint, and the range of a length-delimited value. [visit] returns false
         * to stop. Throws on malformed input, as [AaProtobuf.parse] does.
         */
        private inline fun walk(data: ByteArray, from: Int, to: Int, visit: (Int, Int, Long, Int, Int) -> Boolean) {
            var i = from
            while (i < to) {
                val (tag, afterTag) = varintBefore(data, i, to)
                i = afterTag
                val number = (tag ushr 3).toInt()
                val wireType = (tag and 0x7).toInt()
                var value = 0L
                var start = i
                when (wireType) {
                    AaProtobuf.WIRE_VARINT -> varintBefore(data, i, to).let { (v, next) -> value = v; i = next }
                    AaProtobuf.WIRE_LENGTH -> {
                        val (length, next) = varintBefore(data, i, to)
                        require(length in 0..(to - next).toLong()) { "length $length overruns the field at $next" }
                        start = next
                        i = next + length.toInt()
                    }
                    AaProtobuf.WIRE_FIXED64 -> i += 8
                    AaProtobuf.WIRE_FIXED32 -> i += 4
                    else -> throw IllegalArgumentException("unsupported wire type $wireType (field $number)")
                }
                require(i <= to) { "field $number overruns the message" }
                if (!visit(number, wireType, value, start, i)) return
            }
        }

        /** [AaProtobuf.readVarint] that must end before [to]. */
        private fun varintBefore(data: ByteArray, offset: Int, to: Int): Pair<Long, Int> =
            AaProtobuf.readVarint(data, offset).also { (_, next) -> require(next <= to) { "varint overruns the field at $offset" } }

        /**
         * The app name as one short line, at most [MAX_APP_NAME] characters. Drops control characters
         * (so no line break), format characters (bidi controls, zero-width characters) and the line and
         * paragraph separators, so the name cannot break or reorder a log line.
         */
        internal fun appName(raw: String): String {
            val clean = raw.filterNot {
                it.isISOControl() || it.category == CharCategory.FORMAT ||
                    it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR
            }.trim().take(MAX_APP_NAME)
            // The cut must not leave half of a character outside the Basic Multilingual Plane.
            return if (clean.isNotEmpty() && clean.last().isHighSurrogate()) clean.dropLast(1) else clean
        }

        internal fun mediaLine(status: MediaStatus): String =
            "media status: ${mediaStateName(status.state)} (app=${status.app ?: "?"}" +
                (status.seconds?.let { ", at $it s" } ?: "") + ")"

        internal fun callLine(states: List<Long>): String {
            if (states.isEmpty()) return "call status: none"
            val shown = states.take(MAX_CALLS_SHOWN).joinToString(", ") { callStateName(it) }
            val more = states.size - MAX_CALLS_SHOWN
            return "call status: $shown" + if (more > 0) ", +$more more" else ""
        }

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
