package io.github.mohammedelsayedahmed.hopscreen.link

import android.view.MotionEvent
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/**
 * #40: when does the phone know that the car shows the picture? Messages have the shapes of the logs of
 * 2026-12-04 to 2026-12-06 (one QDriveLink car); the values are made up.
 */
class CarPictureSignalTest {

    private val host = FakeMirrorHost()
    private val qd = QdTransport(mock(UsbAccessoryConnection::class.java), mock(DiagnosticLogger::class.java), host) {}

    @After
    fun resetState() = ConnectionStateHolder.update { it.copy(carShowsPicture = false) }

    private fun feed(frame: ByteArray) = qd.feed(frame, frame.size)

    private fun cmd(json: String) = feed(QdFrames.json(QdFrames.TYPE_CMD, json))

    private fun touchFrame(raw: Int, action: Int, x: Float, y: Float): ByteArray {
        val payload = ByteBuffer.allocate(15).putInt(raw).put(1).put(0).put(action.toByte()).putFloat(x).putFloat(y).array()
        return QdFrames.frame(QdFrames.TYPE_TOUCH, 0, payload)
    }

    // --- QDLink, JSON (5A5A) ---

    @Test
    fun `KEY_FRAME_REQ from a QDLink car says it shows the picture`() {
        cmd("""{"CMD":"KEY_FRAME_REQ","PARA":null}""")

        assertEquals(1, host.shownCalls)
        assertEquals(1, host.startVideoCalls)
    }

    @Test
    fun `the QDLink handshake and VIDEO_CTRL PlayStatus 1 alone do not`() {
        // The car sends these within 0.3 s of link-up, also while it shows its own home page.
        cmd("""{"CMD":"VIDEO_SUP_REQ","PARA":null}""")
        cmd("""{"CMD":"VIDEO_ARGS","PARA":{"EncodingType":3,"FrameRate":30,"BitRate":4000000,"FrameInterval":2}}""")
        cmd("""{"CMD":"VIDEO_CTRL","PARA":{"PlayStatus":1}}""")
        cmd("""{"CMD":"BT_ADDR","PARA":{"BluetoothStatus":0,"BluetoothAddr":"C0:FF:EE:12:34:56","NeedAutoConnect":1}}""")

        assertEquals("the data stream opened, so VIDEO_CTRL was handled", 1, host.opened.size)
        assertEquals(0, host.shownCalls)
    }

    @Test
    fun `a QDLink touch says it shows the picture`() {
        feed(touchFrame(raw = 0, action = 1, x = 219.8f, y = 170.76f))

        assertEquals(1, host.carTouches.size)
        assertEquals(MotionEvent.ACTION_DOWN, host.carTouches[0].action)
        assertEquals(1, host.shownCalls)
    }

    @Test
    fun `an unreadable QDLink touch does not`() {
        feed(QdFrames.frame(QdFrames.TYPE_TOUCH, 0, ByteArray(3)))

        assertEquals(0, host.shownCalls)
    }

    // --- QDLink, old !BIN format ---

    @Test
    fun `CMD_KEY_FRAME from a !BIN car says it shows the picture`() {
        val keyFrame = QdBin.block(QdBin.TYPE_CMD, 1).putInt(68, QdBin.CMD_KEY_FRAME).putInt(72, 1).array()
        feed(keyFrame)

        assertEquals(1, host.shownCalls)
    }

    @Test
    fun `PlayStatus from a !BIN car alone does not`() {
        feed(QdBin.block(QdBin.TYPE_CMD, 1).putInt(68, QdBin.CMD_PLAY_STATUS).putInt(72, 1).array())

        assertEquals("the data stream opened, so PlayStatus was handled", 1, host.opened.size)
        assertEquals(0, host.shownCalls)
    }

    @Test
    fun `a !BIN touch says it shows the picture`() {
        feed(QdBin.block(QdBin.TYPE_TOUCH, 1).putShort(64, 1).putShort(66, 0x8000.toShort()).putShort(68, 300).putShort(70, 200).array())

        assertEquals(1, host.carTouches.size)
        assertEquals(1, host.shownCalls)
    }

    // --- the Carbit mirror channels, which are also the wireless path ---

    private fun carbit(): Pair<MirrorControlChannel, FakeStream> {
        val channel = MirrorControlChannel(mock(DiagnosticLogger::class.java), host)
        val stream = FakeStream()
        channel.onOpen(stream)
        return channel to stream
    }

    private fun req(type: Int, body: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(type.toShort()).putShort(body.size.toShort()).putInt(0).put(body).array()

    private fun screenEvent(evType: Int, key: Int = 0): ByteArray =
        ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(evType.toShort()).putShort(100).putShort(200).putShort(0).putShort(key.toShort()).array()

    @Test
    fun `a Carbit touch down, move or up says it shows the picture`() {
        for (evType in 1..3) {
            val local = FakeMirrorHost()
            val channel = MirrorControlChannel(mock(DiagnosticLogger::class.java), local)
            val stream = FakeStream().also { channel.onOpen(it) }
            channel.onData(stream, req(MirrorControlChannel.REQ_SCREEN_EVENT, screenEvent(evType)))
            assertEquals("evType $evType", 1, local.shownCalls)
        }
    }

    @Test
    fun `Carbit link-up messages and keys alone do not`() {
        val (channel, stream) = carbit()
        channel.onData(stream, req(MirrorControlChannel.REQ_GET_VERSION, ByteArray(0)))
        channel.onData(stream, req(MirrorControlChannel.REQ_HEARTBEAT, ByteArray(0)))
        channel.onData(stream, req(MirrorControlChannel.REQ_DATA_START, ByteArray(0)))
        channel.onData(stream, req(MirrorControlChannel.REQ_SCREEN_EVENT, screenEvent(4, MirrorControlChannel.KEY_HOME)))
        MirrorDataChannel(mock(DiagnosticLogger::class.java), host).onOpen(FakeStream())

        assertEquals("data start and a data stream open are not proof", 1, host.startVideoCalls)
        assertEquals(1, host.opened.size)
        assertEquals(0, host.shownCalls)
    }

    // --- the state in ConnectionSnapshot ---

    @Test
    fun `the flag is off at link-up, on after the signal, and off again when the session ends`() {
        val published = mutableListOf<Boolean>()
        val signal = CarPictureSignal { published += it }

        signal.clear() // link-up
        signal.onShown()
        signal.onShown() // a second key-frame request or touch changes nothing
        signal.clear() // the session ends
        signal.onShown() // the next session

        assertEquals(listOf(false, true, false, true), published)
    }

    @Test
    fun `the signal reaches the connection snapshot Home reads`() {
        val signal = CarPictureSignal()
        signal.clear()
        assertFalse(ConnectionStateHolder.snapshot.carShowsPicture)

        signal.onShown()
        assertTrue(ConnectionStateHolder.snapshot.carShowsPicture)

        signal.clear()
        assertFalse(ConnectionStateHolder.snapshot.carShowsPicture)
    }
}
