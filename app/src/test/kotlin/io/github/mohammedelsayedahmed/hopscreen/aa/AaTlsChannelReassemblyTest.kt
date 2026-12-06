package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import javax.net.ssl.SSLContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails

/**
 * The shape of #83 on the wire: a video message (channel 3) cut by a media playback status frame
 * (channel 13). PLAIN frames need no TLS, so the real [AaTlsChannel.receiveMessage] runs.
 */
class AaTlsChannelReassemblyTest {

    private val video = AaFraming.CHANNEL_MEDIA_SINK_VIDEO
    private val status = 13

    private fun frame(channel: Int, type: Int, payload: ByteArray) =
        AaFraming.frame(channel, type, AaFraming.ENCRYPTION_PLAIN, AaFraming.MESSAGE_SPECIFIC, payload)

    private val logger = mock(DiagnosticLogger::class.java)

    private fun logLines(): List<String> =
        mockingDetails(logger).invocations.filter { it.method.name == "log" }.map { it.arguments[0] as String }

    private fun channelOver(vararg frames: ByteArray, drops: MutableList<AaMessageAssembler.Drop> = mutableListOf()): AaTlsChannel {
        val wire = ByteArrayOutputStream().also { out -> frames.forEach { out.write(it) } }.toByteArray()
        val engine = SSLContext.getDefault().createSSLEngine()
        return AaTlsChannel(engine, DataInputStream(ByteArrayInputStream(wire)), ByteArrayOutputStream(), logger)
            .also { it.onDrop = { d -> drops += d } }
    }

    @Test
    fun `a status frame between the video parts gives two whole messages`() {
        val first = ByteArray(300) { 1 }
        val middle = ByteArray(300) { 2 }
        val last = ByteArray(80) { 3 }
        val nowPlaying = ByteArray(22) { 9 }
        val drops = mutableListOf<AaMessageAssembler.Drop>()
        val channel = channelOver(
            frame(video, AaFraming.FRAME_FIRST, first),
            frame(video, AaFraming.FRAME_MIDDLE, middle),
            frame(status, AaFraming.FRAME_BULK, nowPlaying),
            frame(video, AaFraming.FRAME_LAST, last),
            drops = drops,
        )

        val m1 = channel.receiveMessage()
        assertEquals(status, m1.channelId)
        assertArrayEquals(nowPlaying, m1.payload)

        val m2 = channel.receiveMessage()
        assertEquals(video, m2.channelId)
        assertEquals(3, m2.frames)
        assertArrayEquals(first + middle + last, m2.payload)
        assertEquals(emptyList<AaMessageAssembler.Drop>(), drops)
    }

    @Test
    fun `an orphan video tail is dropped and reported, the next message arrives`() {
        val drops = mutableListOf<AaMessageAssembler.Drop>()
        val next = ByteArray(5) { 7 }
        val channel = channelOver(
            frame(video, AaFraming.FRAME_LAST, ByteArray(50) { 3 }),
            frame(status, AaFraming.FRAME_BULK, next),
            drops = drops,
        )

        val m = channel.receiveMessage()
        assertArrayEquals(next, m.payload)
        assertEquals(1, drops.size)
        assertEquals(video, drops[0].channelId)
        assertEquals(AaMessageAssembler.DropReason.ORPHAN_CONTINUATION, drops[0].reason)
    }

    @Test
    fun `a burst of orphan frames gives one line at once and the other drops at the flush`() {
        val drops = mutableListOf<AaMessageAssembler.Drop>()
        val channel = channelOver(
            frame(video, AaFraming.FRAME_MIDDLE, ByteArray(20) { 2 }),
            frame(video, AaFraming.FRAME_MIDDLE, ByteArray(20) { 2 }),
            frame(video, AaFraming.FRAME_LAST, ByteArray(20) { 3 }),
            frame(status, AaFraming.FRAME_BULK, ByteArray(5) { 7 }),
            drops = drops,
        )
        channel.receiveMessage()

        assertEquals(3, drops.size)
        assertEquals(1, logLines().count { it.startsWith("DROP on MEDIA_SINK_VIDEO") })
        // The second is not over yet: nothing more is written.
        channel.flushDropLog()
        assertEquals(0, logLines().count { it.startsWith("DROP summary") })
        // The session ends: the 2 counted drops are written.
        channel.flushDropLog(force = true)
        val summary = logLines().single { it.startsWith("DROP summary") }
        assertEquals(true, summary.contains("2 more drop(s)"))
        assertEquals(true, summary.contains("MEDIA_SINK_VIDEO ORPHAN_CONTINUATION x2"))
        // Nothing is written twice.
        channel.flushDropLog(force = true)
        assertEquals(1, logLines().count { it.startsWith("DROP summary") })
    }
}
