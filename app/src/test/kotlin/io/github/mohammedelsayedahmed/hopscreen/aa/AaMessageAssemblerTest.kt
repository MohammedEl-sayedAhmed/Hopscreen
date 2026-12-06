package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.AaFraming.FRAME_BULK
import io.github.mohammedelsayedahmed.hopscreen.aa.AaFraming.FRAME_FIRST
import io.github.mohammedelsayedahmed.hopscreen.aa.AaFraming.FRAME_LAST
import io.github.mohammedelsayedahmed.hopscreen.aa.AaFraming.FRAME_MIDDLE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaMessageAssembler.DropReason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up frames in the real shapes of the car log in #83: video on channel 3, playback status on channel 13. */
class AaMessageAssemblerTest {

    private val video = AaFraming.CHANNEL_MEDIA_SINK_VIDEO
    private val status = 13

    private fun bytes(fill: Int, size: Int) = ByteArray(size) { fill.toByte() }

    private fun AaMessageAssembler.feed(channel: Int, type: Int, payload: ByteArray) =
        accept(channel, type, AaFraming.MESSAGE_SPECIFIC, payload)

    @Test
    fun `a bulk frame of another channel inside a video message leaves both messages whole`() {
        val a = AaMessageAssembler()
        val first = bytes(1, 100)
        val middle = bytes(2, 100)
        val last = bytes(3, 40)
        val nowPlaying = bytes(9, 22)

        assertNull(a.feed(video, FRAME_FIRST, first).message)
        assertNull(a.feed(video, FRAME_MIDDLE, middle).message)

        val other = a.feed(status, FRAME_BULK, nowPlaying)
        assertEquals(emptyList<AaMessageAssembler.Drop>(), other.drops)
        val statusMessage = other.message
        assertNotNull(statusMessage)
        assertEquals(status, statusMessage!!.channelId)
        assertArrayEquals(nowPlaying, statusMessage.payload)

        val done = a.feed(video, FRAME_LAST, last)
        assertEquals(emptyList<AaMessageAssembler.Drop>(), done.drops)
        val videoMessage = done.message
        assertNotNull(videoMessage)
        assertEquals(video, videoMessage!!.channelId)
        assertEquals(3, videoMessage.frames)
        assertArrayEquals(first + middle + last, videoMessage.payload)
    }

    @Test
    fun `two long messages on two channels interleave both ways`() {
        val a = AaMessageAssembler()
        assertNull(a.feed(video, FRAME_FIRST, bytes(1, 10)).message)
        assertNull(a.feed(status, FRAME_FIRST, bytes(5, 10)).message)
        assertNull(a.feed(video, FRAME_MIDDLE, bytes(2, 10)).message)
        assertNull(a.feed(status, FRAME_MIDDLE, bytes(6, 10)).message)
        val statusDone = a.feed(status, FRAME_LAST, bytes(7, 10)).message
        val videoDone = a.feed(video, FRAME_LAST, bytes(3, 10)).message

        assertEquals(status, statusDone!!.channelId)
        assertArrayEquals(bytes(5, 10) + bytes(6, 10) + bytes(7, 10), statusDone.payload)
        assertEquals(video, videoDone!!.channelId)
        assertArrayEquals(bytes(1, 10) + bytes(2, 10) + bytes(3, 10), videoDone.payload)
    }

    @Test
    fun `the message type comes from the first frame of its own channel`() {
        val a = AaMessageAssembler()
        a.accept(video, FRAME_FIRST, AaFraming.MESSAGE_SPECIFIC, bytes(1, 4))
        a.accept(2, FRAME_BULK, AaFraming.MESSAGE_CONTROL, bytes(4, 4))
        val done = a.accept(video, FRAME_LAST, AaFraming.MESSAGE_CONTROL, bytes(2, 4)).message
        assertEquals(AaFraming.MESSAGE_SPECIFIC, done!!.messageType)
    }

    @Test
    fun `a bulk frame is a message of one frame`() {
        val message = AaMessageAssembler().feed(status, FRAME_BULK, bytes(9, 22)).message
        assertEquals(1, message!!.frames)
        assertEquals(22, message.payload.size)
    }

    @Test
    fun `a LAST frame with no FIRST before it is dropped and never becomes a message`() {
        val result = AaMessageAssembler().feed(video, FRAME_LAST, bytes(3, 30))
        assertNull(result.message)
        assertEquals(1, result.drops.size)
        assertEquals(DropReason.ORPHAN_CONTINUATION, result.drops[0].reason)
        assertEquals(video, result.drops[0].channelId)
        assertEquals(30, result.drops[0].bytes)
    }

    @Test
    fun `a MIDDLE frame with no FIRST before it is dropped`() {
        val result = AaMessageAssembler().feed(video, FRAME_MIDDLE, bytes(2, 30))
        assertNull(result.message)
        assertEquals(DropReason.ORPHAN_CONTINUATION, result.drops.single().reason)
    }

    @Test
    fun `an orphan on one channel does not touch the open message of another`() {
        val a = AaMessageAssembler()
        a.feed(video, FRAME_FIRST, bytes(1, 10))
        val orphan = a.feed(status, FRAME_LAST, bytes(7, 5))
        assertEquals(DropReason.ORPHAN_CONTINUATION, orphan.drops.single().reason)
        val done = a.feed(video, FRAME_LAST, bytes(3, 10)).message
        assertArrayEquals(bytes(1, 10) + bytes(3, 10), done!!.payload)
    }

    @Test
    fun `a FIRST frame over an open message drops the open one and starts the new one`() {
        val a = AaMessageAssembler()
        a.feed(video, FRAME_FIRST, bytes(1, 10))
        a.feed(video, FRAME_MIDDLE, bytes(2, 10))
        val second = a.feed(video, FRAME_FIRST, bytes(4, 10))
        val drop = second.drops.single()
        assertEquals(DropReason.REPLACED_OPEN_MESSAGE, drop.reason)
        assertEquals(2, drop.frames)
        assertEquals(20, drop.bytes)
        val done = a.feed(video, FRAME_LAST, bytes(5, 10)).message
        assertArrayEquals(bytes(4, 10) + bytes(5, 10), done!!.payload)
    }

    @Test
    fun `a BULK frame over an open message drops the open one and still delivers the bulk message`() {
        val a = AaMessageAssembler()
        a.feed(video, FRAME_FIRST, bytes(1, 10))
        val result = a.feed(video, FRAME_BULK, bytes(8, 6))
        assertEquals(DropReason.REPLACED_OPEN_MESSAGE, result.drops.single().reason)
        assertArrayEquals(bytes(8, 6), result.message!!.payload)
        // The dropped message left nothing behind: its tail is an orphan.
        assertEquals(DropReason.ORPHAN_CONTINUATION, a.feed(video, FRAME_LAST, bytes(3, 10)).drops.single().reason)
    }

    @Test
    fun `a message over the byte limit is dropped and its tail is dropped as orphans`() {
        val a = AaMessageAssembler(maxBytes = 25)
        a.feed(video, FRAME_FIRST, bytes(1, 10))
        a.feed(video, FRAME_MIDDLE, bytes(2, 10))
        val over = a.feed(video, FRAME_MIDDLE, bytes(2, 10))
        assertNull(over.message)
        assertEquals(DropReason.TOO_MANY_BYTES, over.drops.single().reason)
        assertEquals(DropReason.ORPHAN_CONTINUATION, a.feed(video, FRAME_LAST, bytes(3, 10)).drops.single().reason)
        // The channel works again at the next message.
        assertArrayEquals(bytes(9, 3), a.feed(video, FRAME_BULK, bytes(9, 3)).message!!.payload)
    }

    @Test
    fun `a message over the frame limit is dropped`() {
        val a = AaMessageAssembler(maxFrames = 3)
        a.feed(video, FRAME_FIRST, bytes(1, 1))
        a.feed(video, FRAME_MIDDLE, bytes(2, 1))
        a.feed(video, FRAME_MIDDLE, bytes(2, 1))
        val over = a.feed(video, FRAME_MIDDLE, bytes(2, 1))
        assertEquals(DropReason.TOO_MANY_FRAMES, over.drops.single().reason)
        assertNull(over.message)
    }

    @Test
    fun `a message of exactly the limit is delivered`() {
        val a = AaMessageAssembler(maxFrames = 3, maxBytes = 3)
        a.feed(video, FRAME_FIRST, bytes(1, 1))
        a.feed(video, FRAME_MIDDLE, bytes(2, 1))
        val done = a.feed(video, FRAME_LAST, bytes(3, 1))
        assertEquals(emptyList<AaMessageAssembler.Drop>(), done.drops)
        assertEquals(3, done.message!!.frames)
    }

    private fun orphan(channel: Int = video) = AaMessageAssembler.Drop(channel, DropReason.ORPHAN_CONTINUATION, 1, 10)

    @Test
    fun `a burst of 3 drops gives one line at once and one summary with the other 2 when the second ends`() {
        val limiter = DropLogLimiter(intervalMs = 1_000)
        assertTrue(limiter.offer(0, orphan()))
        assertFalse(limiter.offer(5, orphan()))
        assertFalse(limiter.offer(12, orphan(status)))
        assertNull(limiter.flushIfDue(999))

        val summary = limiter.flushIfDue(1_000)!!
        assertEquals(2, summary.count)
        assertEquals(1, summary.byKind[video to DropReason.ORPHAN_CONTINUATION])
        assertEquals(1, summary.byKind[status to DropReason.ORPHAN_CONTINUATION])
        assertEquals(7, summary.spanMs)
        assertEquals(995, summary.firstAgoMs)
        assertNull(limiter.flushIfDue(5_000))
    }

    @Test
    fun `nothing is lost at session end`() {
        val limiter = DropLogLimiter(intervalMs = 1_000)
        assertTrue(limiter.offer(0, orphan()))
        assertFalse(limiter.offer(50, orphan()))
        val summary = limiter.flushAll(60)!!
        assertEquals(1, summary.count)
        assertEquals(10, summary.firstAgoMs)
        assertNull(limiter.flushAll(70))
    }

    @Test
    fun `a drop after a quiet second gets its own line again and the counted drops stay for the flush`() {
        val limiter = DropLogLimiter(intervalMs = 1_000)
        assertTrue(limiter.offer(0, orphan()))
        assertFalse(limiter.offer(100, orphan()))
        assertTrue(limiter.offer(2_000, orphan()))
        assertEquals(1, limiter.flushIfDue(2_000 + 1_000)!!.count)
    }

    @Test
    fun `a frame that would pass the byte limit is not written`() {
        val a = AaMessageAssembler(maxBytes = 25)
        a.feed(video, FRAME_FIRST, bytes(1, 20))
        val over = a.feed(video, FRAME_MIDDLE, bytes(2, 6))
        assertEquals(DropReason.TOO_MANY_BYTES, over.drops.single().reason)
        assertEquals(26, over.drops.single().bytes)
        assertEquals(0, a.openByteCount)
    }

    @Test
    fun `the largest open message is dropped when all open messages pass the total budget`() {
        val a = AaMessageAssembler(maxBytes = 100, maxTotalBytes = 30)
        a.feed(video, FRAME_FIRST, bytes(1, 12))
        a.feed(status, FRAME_FIRST, bytes(5, 8))
        a.feed(5, FRAME_FIRST, bytes(6, 8))
        assertEquals(28, a.openByteCount)

        val result = a.feed(status, FRAME_MIDDLE, bytes(7, 5))
        val drop = result.drops.single()
        assertEquals(DropReason.TOTAL_BYTE_BUDGET, drop.reason)
        assertEquals(video, drop.channelId)
        assertEquals(12, drop.bytes)
        assertEquals(21, a.openByteCount)

        // The other two messages are whole. The dropped video message leaves an orphan tail.
        val done = a.feed(status, FRAME_LAST, bytes(8, 2)).message
        assertArrayEquals(bytes(5, 8) + bytes(7, 5) + bytes(8, 2), done!!.payload)
        assertEquals(DropReason.ORPHAN_CONTINUATION, a.feed(video, FRAME_LAST, bytes(3, 4)).drops.single().reason)
        assertArrayEquals(bytes(6, 8) + bytes(9, 1), a.feed(5, FRAME_LAST, bytes(9, 1)).message!!.payload)
    }

    @Test
    fun `the message of the current frame is dropped when it is the largest`() {
        val a = AaMessageAssembler(maxBytes = 100, maxTotalBytes = 30)
        a.feed(status, FRAME_FIRST, bytes(5, 8))
        a.feed(video, FRAME_FIRST, bytes(1, 15))
        val result = a.feed(video, FRAME_MIDDLE, bytes(2, 10))
        assertEquals(DropReason.TOTAL_BYTE_BUDGET, result.drops.single().reason)
        assertEquals(video, result.drops.single().channelId)
        assertNull(result.message)
        assertEquals(8, a.openByteCount)
    }

    @Test
    fun `256 channels with open messages never hold more than the total budget`() {
        val a = AaMessageAssembler(maxBytes = 1_000, maxTotalBytes = 5_000)
        var drops = 0
        for (round in 0 until 3) {
            for (channel in 0 until 256) {
                val type = if (round == 0) FRAME_FIRST else FRAME_MIDDLE
                drops += a.feed(channel, type, bytes(channel, 400)).drops.size
                assertTrue("open bytes ${a.openByteCount}", a.openByteCount <= 5_000)
            }
        }
        assertTrue(drops > 0)
    }
}
