package io.github.mohammedelsayedahmed.hopscreen.aa

import java.io.ByteArrayOutputStream

/**
 * Joins the frames of Android Auto messages, one open message for each channel (#83).
 *
 * The link carries the frames of different channels mixed. A large video message is a FIRST frame,
 * some MIDDLE frames and a LAST frame, and a small message of another channel (for example the
 * media playback status on channel 13) can arrive between them. One shared buffer joined the two
 * into one broken video message and lost the other message. A buffer for each channel keeps both
 * whole.
 *
 * The class takes frames that are already decrypted, in arrival order. It has no I/O and no
 * Android types, so a JVM test covers it. The caller keeps the TLS decryption in arrival order
 * because the records of all channels form one TLS sequence.
 *
 * Rules:
 * - FIRST starts a message on its channel. BULK is a message of one frame.
 * - MIDDLE and LAST add to the open message of their channel.
 * - A MIDDLE or LAST frame with no open message is dropped. It never becomes a message.
 * - A FIRST or BULK frame on a channel with an open message drops the open message.
 * - A message over [maxFrames] frames or [maxBytes] bytes is dropped. Its remaining frames are
 *   dropped as orphans.
 *
 * Not thread safe. One thread calls [accept].
 */
class AaMessageAssembler(
    private val maxFrames: Int = DEFAULT_MAX_FRAMES,
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
) {

    /** One whole message. [frames] counts the frames that made it. */
    data class Message(
        val channelId: Int,
        val messageType: Int,
        val payload: ByteArray,
        val frames: Int,
    )

    enum class DropReason(val text: String) {
        /** A MIDDLE or LAST frame came with no FIRST frame before it on its channel. */
        ORPHAN_CONTINUATION("orphan MIDDLE/LAST frame, no FIRST before it"),

        /** A new FIRST or BULK frame came while a message of the channel was still open. */
        REPLACED_OPEN_MESSAGE("new FIRST/BULK frame while a message was open"),

        /** The open message passed the frame limit. */
        TOO_MANY_FRAMES("message over the frame limit"),

        /** The open message passed the byte limit. */
        TOO_MANY_BYTES("message over the byte limit"),
    }

    /** Something the assembler threw away. [frames] and [bytes] describe what was lost. */
    data class Drop(
        val channelId: Int,
        val reason: DropReason,
        val frames: Int,
        val bytes: Int,
    )

    /** What one frame caused: a finished [message] and/or [drops]. Both can be present. */
    class Result(val message: Message?, val drops: List<Drop>)

    private class Open(val messageType: Int) {
        val bytes = ByteArrayOutputStream()
        var frames = 0
    }

    private val open = arrayOfNulls<Open>(CHANNEL_COUNT)

    /** Adds one decrypted frame. [frameType] is one of the `AaFraming.FRAME_*` values. */
    fun accept(channelId: Int, frameType: Int, messageType: Int, plain: ByteArray): Result {
        val channel = channelId and 0xFF
        val isFirst = frameType and AaFraming.FRAME_FIRST != 0
        val isLast = frameType and AaFraming.FRAME_LAST != 0
        val drops = ArrayList<Drop>(0)

        if (isFirst) {
            open[channel]?.let { drops.add(Drop(channel, DropReason.REPLACED_OPEN_MESSAGE, it.frames, it.bytes.size())) }
            open[channel] = null
            if (isLast) return Result(Message(channel, messageType, plain, 1), drops)
            open[channel] = Open(messageType)
        } else if (open[channel] == null) {
            drops.add(Drop(channel, DropReason.ORPHAN_CONTINUATION, 1, plain.size))
            return Result(null, drops)
        }

        val current = open[channel] ?: return Result(null, drops)
        current.frames++
        current.bytes.write(plain)
        val reason = when {
            current.frames > maxFrames -> DropReason.TOO_MANY_FRAMES
            current.bytes.size() > maxBytes -> DropReason.TOO_MANY_BYTES
            else -> null
        }
        if (reason != null) {
            open[channel] = null
            drops.add(Drop(channel, reason, current.frames, current.bytes.size()))
            return Result(null, drops)
        }
        if (!isLast) return Result(null, drops)
        open[channel] = null
        return Result(Message(channel, current.messageType, current.bytes.toByteArray(), current.frames), drops)
    }

    companion object {
        const val DEFAULT_MAX_FRAMES = 512
        const val DEFAULT_MAX_BYTES = 4 * 1024 * 1024
        private const val CHANNEL_COUNT = 256
    }
}

/**
 * Lets the first drop through at once, then one report each [intervalMs]. A report that follows
 * suppressed drops says how many were hidden. Video frames can arrive dozens of times a second,
 * so a fault must not write a line for each of them.
 */
class DropLogLimiter(private val intervalMs: Long = 1_000L) {
    private var lastReportAt = Long.MIN_VALUE
    private var suppressed = 0

    /** Returns the number of hidden drops to put in the line, or null when the line must stay out. */
    fun report(nowMs: Long): Int? {
        if (lastReportAt != Long.MIN_VALUE && nowMs - lastReportAt < intervalMs) {
            suppressed++
            return null
        }
        lastReportAt = nowMs
        return suppressed.also { suppressed = 0 }
    }
}
