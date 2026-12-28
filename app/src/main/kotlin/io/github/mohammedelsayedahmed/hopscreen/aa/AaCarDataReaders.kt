package io.github.mohammedelsayedahmed.hopscreen.aa

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.abs

/** A message as it came, and when. Not a data class: that would print the bytes. */
internal class RawMessage(val body: ByteArray, val atMs: Long)

/** The last song data and the last playback state of one session. Each session has its own [covers]. */
internal class RawSong(val covers: CoverCache, val metadata: RawMessage? = null, val status: RawMessage? = null)

/** The last phone status, and the [reader] that knows the calls before it. */
internal class RawCalls(val reader: CallReader, val message: RawMessage)

/** The last cover of one session, so the same picture is decoded once, also when it cannot be decoded. */
internal class CoverCache(private val decode: (data: ByteArray, offset: Int, length: Int) -> ImageBitmap?) {
    private var bytes: ByteArray? = null
    private var cover: ImageBitmap? = null

    /** The picture in [data] from [start] to [end], or null if it is empty, too large or not a picture. Never throws. */
    @Synchronized
    fun get(data: ByteArray, start: Int, end: Int): ImageBitmap? {
        val length = end - start
        if (length !in 1..MAX_BYTES) return null
        val known = bytes
        if (known != null && known.size == length && known.indices.all { known[it] == data[start + it] }) return cover
        bytes = data.copyOfRange(start, end)
        // Also an OutOfMemoryError: a missing cover is better than a closed app.
        cover = runCatching { decode(data, start, length) }.getOrNull()
        return cover
    }

    companion object {
        /** The largest song message in 60 recorded drives had 151 KB. */
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}

/**
 * Makes one [CarSong] of the song data and the playback state.
 *
 * `MediaPlaybackMetadata` (channel 13, message 0x8003), from aasdk's
 * `aap_protobuf/service/mediaplayback/message/MediaPlaybackMetadata.proto`: song = 1, artist = 2, album = 3,
 * album_art = 4, playlist = 5, duration_seconds = 6, rating = 7. The notes of open-android-auto
 * (`oaa/media/MediaPlaybackMetadataMessage.proto`) have the same fields 1 to 4, and a uint32 6 that
 * "could be duration, track number, etc.". [AaStatusLog] names the source of the playback state.
 *
 * One thread at a time.
 */
internal class SongReader {
    private class Song(val title: String?, val artist: String?, val album: String?, val cover: ImageBitmap?, val durationMs: Long?)

    /** Names the session of the values below. */
    private var covers: CoverCache? = null
    private var readMetadata: RawMessage? = null
    private var song: Song? = null
    private var last: CarSong? = null

    /** True when [raw] can be the start of a song change: new song data, a stop, or a jump of the position. */
    fun mayBeSongChange(raw: RawSong): Boolean {
        val last = last ?: return false
        if (raw.covers !== covers) return false
        if (raw.metadata !== readMetadata) return true
        val status = raw.status ?: return false
        val now = AaStatusLog.mediaStatus(status.body) ?: return false
        if (AaStatusLog.music(now.state) == AaStatusLog.Music.STOPPED) return last.state != AaStatusLog.Music.STOPPED
        return !continues(last, milliseconds(now.seconds), status.atMs, TOLERANCE_MS)
    }

    /** The song in [raw]. A message that cannot be read changes nothing. Never throws. */
    fun read(raw: RawSong?): CarSong? {
        // A slow reader can miss the end of a session, so it also looks for a new one.
        if (raw == null || raw.covers !== covers) {
            covers = raw?.covers
            readMetadata = null
            song = null
            last = null
        }
        if (raw == null || raw.metadata == null && raw.status == null) return null
        if (raw.metadata != null && raw.metadata !== readMetadata) {
            song = runCatching { metadata(raw.metadata.body, raw.covers) }.getOrNull() ?: song
            readMetadata = raw.metadata
        }
        val before = last
        val status = raw.status?.let { AaStatusLog.mediaStatus(it.body) }
        val statusAtMs = raw.status?.atMs ?: 0
        val state = if (status != null) AaStatusLog.music(status.state) else before?.state ?: AaStatusLog.Music.PAUSED
        val position = milliseconds(status?.seconds)
        // The phone sends the position about once a second. While it is where the last value says, that value stays.
        val tolerance = if (state == AaStatusLog.Music.PLAYING) TOLERANCE_MS else 0
        val stays = before != null &&
            (status == null || state == before.state && continues(before, position, statusAtMs, tolerance))
        return CarSong(
            song?.title, song?.artist, song?.album, song?.cover, state, song?.durationMs,
            positionMs = if (stays) before.positionMs else position,
            positionAtMs = if (stays) before.positionAtMs else if (position == null) 0 else statusAtMs,
        ).also { last = it }
    }

    /** True when [position] at [atMs] is where [before] expects it. The phone sends whole seconds, and not at exact times. */
    private fun continues(before: CarSong, position: Long?, atMs: Long, toleranceMs: Long): Boolean {
        val expected = before.runningPosition(atMs)
        if (expected == null || position == null) return expected == position
        return abs(expected - position) <= toleranceMs
    }

    private fun metadata(body: ByteArray, covers: CoverCache): Song {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var seconds: Long? = null
        var coverStart = 0
        var coverEnd = 0
        AaProtobuf.walk(body, 0, body.size) { number, wireType, value, start, end ->
            if (wireType == AaProtobuf.WIRE_LENGTH) {
                when (number) {
                    1 -> title = shortText(body, start, end)
                    2 -> artist = shortText(body, start, end)
                    3 -> album = shortText(body, start, end)
                    4 -> { coverStart = start; coverEnd = end }
                }
            }
            if (number == 6 && wireType == AaProtobuf.WIRE_VARINT) seconds = value
            true
        }
        // After the walk, so a broken message costs no decoding.
        return Song(title, artist, album, covers.get(body, coverStart, coverEnd), milliseconds(seconds)?.takeIf { it > 0 })
    }

    private companion object {
        const val TOLERANCE_MS = 2_000L
    }
}

/**
 * Makes the list of [CarCall]s of a phone status.
 *
 * `PhoneStatus` (channel 14, message 0x8001), from aasdk's
 * `aap_protobuf/service/phonestatus/message/PhoneStatus.proto`: calls = 1 (repeated). `Call`: phone_state = 1,
 * call_duration_seconds = 2, caller_number = 3, caller_id = 4. The notes of open-android-auto
 * (`oaa/phone/PhoneStatusMessage.proto`) have the same fields, with 2 as the "elapsed seconds since call connected".
 *
 * It belongs to the session, not to a screen: a screen that comes back gets the known start of each call.
 */
internal class CallReader {
    private var last = emptyList<CarCall>()

    /** The calls in [raw]. A message that cannot be read changes nothing. Never throws. */
    @Synchronized
    fun read(raw: RawMessage): List<CarCall> {
        last = runCatching { calls(raw) }.getOrDefault(last)
        return last
    }

    private fun calls(raw: RawMessage): List<CarCall> {
        val known = last.toMutableList()
        val calls = ArrayList<CarCall>()
        AaProtobuf.walk(raw.body, 0, raw.body.size) { number, wireType, _, start, end ->
            if (number == 1 && wireType == AaProtobuf.WIRE_LENGTH) call(raw, start, end, known)?.let { calls += it }
            calls.size < MAX_CALLS
        }
        return calls
    }

    /** The call in [raw] from [from] to [to], or null when it has ended. Takes the same call out of [known]. */
    private fun call(raw: RawMessage, from: Int, to: Int, known: MutableList<CarCall>): CarCall? {
        var phoneState: Long? = null
        var seconds: Long? = null
        var number: String? = null
        var name: String? = null
        AaProtobuf.walk(raw.body, from, to) { field, wireType, value, start, end ->
            when {
                field == 1 && wireType == AaProtobuf.WIRE_VARINT -> phoneState = value
                field == 2 && wireType == AaProtobuf.WIRE_VARINT -> seconds = value
                field == 3 && wireType == AaProtobuf.WIRE_LENGTH -> number = shortText(raw.body, start, end)
                field == 4 && wireType == AaProtobuf.WIRE_LENGTH -> name = shortText(raw.body, start, end)
            }
            true
        }
        val state = when (requireNotNull(phoneState) { "a call without a state" }) {
            1L -> CarCall.State.ACTIVE
            2L -> CarCall.State.ON_HOLD
            3L -> return null
            4L -> CarCall.State.RINGING
            5L -> CarCall.State.CONFERENCE
            6L -> CarCall.State.MUTED
            else -> CarCall.State.UNKNOWN
        }
        val before = known.firstOrNull { it.number == number && (number != null || it.name == name) }?.also { known.remove(it) }
        val runs = state != CarCall.State.RINGING && state != CarCall.State.UNKNOWN
        return CarCall(state, name, number, if (runs) startOf(milliseconds(seconds) ?: 0, raw.atMs, before?.startedAtMs) else null)
    }

    /**
     * The length that the phone sends gives the start, also for a call that began before the plug-in. A phone often
     * sends 0, and whole seconds move the result a little, so a start that is known stays unless it is clearly wrong.
     */
    private fun startOf(lengthMs: Long, atMs: Long, known: Long?): Long {
        val start = atMs - lengthMs
        return if (known != null && (lengthMs == 0L || abs(start - known) <= TOLERANCE_MS)) known else start
    }

    companion object {
        /** More than a phone can hold; the rest of an endless list is not read. */
        const val MAX_CALLS = 8
        private const val TOLERANCE_MS = 2_000L
    }
}

private const val MAX_TEXT = 200
private const val MAX_SECONDS = 7L * 24 * 60 * 60

/** Whole seconds of the phone in milliseconds; null when they are missing or make no sense. */
private fun milliseconds(seconds: Long?): Long? = seconds?.takeIf { it in 0..MAX_SECONDS }?.times(1_000)

/**
 * The text in [data] from [start] to [end] as one line of at most [MAX_TEXT] characters, or null when it is empty.
 * Only the needed bytes are read. A line break becomes a space; other control characters go.
 */
private fun shortText(data: ByteArray, start: Int, end: Int): String? {
    // A character takes at most 4 bytes, so the cut in the bytes is behind the cut in the text.
    val raw = String(data, start, minOf(end - start, MAX_TEXT * 4), Charsets.UTF_8)
    val line = raw.map { if (it in "\n\r\t\u2028\u2029") ' ' else it }.filterNot { it.isISOControl() }
        .joinToString("").trim().take(MAX_TEXT)
    // The cut must not leave half of a character of two units.
    return (if (line.isNotEmpty() && line.last().isHighSurrogate()) line.dropLast(1) else line).ifEmpty { null }
}
