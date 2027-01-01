package io.github.mohammedelsayedahmed.hopscreen.link

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.res.Resources
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog.Music
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import io.github.mohammedelsayedahmed.hopscreen.video.CarVideoEncoder
import java.io.File
import java.io.FileInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.MockedConstruction
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * #233, #282: the real [CarSession], [QdTransport] and [LateBluetoothWatch] on made-up Android classes. The car's messages have
 * the recorded shapes and made-up values. The clock and the main thread stand still until the test moves them.
 */
class LateBluetoothSessionTest {
    private val closeables = mutableListOf<AutoCloseable>()
    private val prefs = FakeSharedPreferences(mapOf(AppSettings.KEY_WAIT_FOR_BLUETOOTH to true))
    private val context = prefs.context()
    private val audio = mock(AudioManager::class.java)
    private val probe = mock(AaSessionProbe::class.java)
    private lateinit var encoders: MockedConstruction<CarVideoEncoder>
    private lateinit var displays: MockedConstruction<CarDisplay>
    /** What each encoder gives its output to. */
    private val encoderOutput = mutableListOf<(ByteArray, Boolean, Boolean) -> Unit>()
    private lateinit var loggers: MockedConstruction<DiagnosticLogger>
    private lateinit var transports: MockedConstruction<QdTransport>

    private var clock = 1_000_000L
    /** Runnables that wait on the main thread, with their time. */
    private val delayed = mutableListOf<Pair<Long, Runnable>>()
    private var musicStops = 0
    private val bluetooth = mock(BluetoothAdapter::class.java)

    private fun <T : AutoCloseable> T.closeLater() = also { closeables.add(0, it) }

    @Before
    fun setUp() {
        val time = mockStatic(SystemClock::class.java).closeLater()
        time.`when`<Long> { SystemClock.elapsedRealtime() }.thenAnswer { clock }
        mockStatic(Looper::class.java).closeLater()
        mockStatic(Log::class.java).closeLater()
        mockConstruction(Handler::class.java) { handler, _ ->
            `when`(handler.post(any())).thenAnswer { (it.arguments[0] as Runnable).run(); true }
            `when`(handler.postDelayed(any(), anyLong())).thenAnswer { delayed += clock + (it.arguments[1] as Long) to it.arguments[0] as Runnable; true }
            `when`(handler.removeCallbacks(any())).thenAnswer { call -> delayed.removeAll { it.second === call.arguments[0] }; null }
        }.closeLater()
        loggers = mockConstruction(DiagnosticLogger::class.java).closeLater()
        mockConstruction(CarFeatures::class.java).closeLater()
        displays = mockConstruction(CarDisplay::class.java).closeLater()
        encoders = mockConstruction(CarVideoEncoder::class.java) { encoder, made ->
            `when`(encoder.inputSurface).thenReturn(mock(Surface::class.java))
            @Suppress("UNCHECKED_CAST")
            encoderOutput += made.arguments()[4] as (ByteArray, Boolean, Boolean) -> Unit
        }.closeLater()

        val metrics = DisplayMetrics().apply { widthPixels = 1080; heightPixels = 2400; densityDpi = 440 }
        val resources = mock(Resources::class.java)
        `when`(resources.displayMetrics).thenReturn(metrics)
        `when`(context.resources).thenReturn(resources)
        `when`(context.applicationContext).thenReturn(context)
        mockStatic(Resources::class.java).closeLater().`when`<Resources> { Resources.getSystem() }.thenReturn(resources)
        `when`(context.getSystemService(AudioManager::class.java)).thenReturn(audio)
        `when`(context.getSystemService(NotificationManager::class.java)).thenReturn(mock(NotificationManager::class.java))
        `when`(audio.getDevices(anyInt())).thenReturn(arrayOf())
        val bluetoothManager = mock(BluetoothManager::class.java)
        `when`(bluetoothManager.adapter).thenReturn(bluetooth)
        `when`(bluetooth.isEnabled).thenReturn(true)
        `when`(context.getSystemService(BluetoothManager::class.java)).thenReturn(bluetoothManager)
        // Android Auto runs already, so the session takes it over and starts no thread.
        activeProbe(probe)
    }

    @After
    fun tearDown() {
        activeProbe(null)
        ConnectionStateHolder.update { ConnectionSnapshot() }
        closeables.forEach { it.close() }
    }

    private fun activeProbe(value: AaSessionProbe?) =
        AaSessionProbe::class.java.getDeclaredField("active").apply { isAccessible = true }.set(null, value)

    private fun session() = CarSession(context, mock(UsbAccessory::class.java), onMusicStopped = { musicStops++ }) {}

    /** Every line of every logger, in order. */
    private fun logged(start: String): List<String> = loggers.constructed().flatMap { mockingDetails(it).invocations }
        .filter { it.method.name == "log" }.map { it.arguments[0] as String }.filter { it.startsWith(start) }

    // --- the repeated start messages ---

    private fun videoArgs(bitRate: Int = 3_801_600) = """{"CMD":"VIDEO_ARGS","PARA":{"Width":1760,"Height":720,"EncodingType":3,""" +
        """"FrameRate":60,"BitRate":$bitRate,"FrameInterval":2}}"""
    private val carInfo = """{"CMD":"CAR_INFO","PARA":{"CarWidth":1760,"CarHeight":720,"MirrorTypeReq":2}}"""
    private val videoSupReq = """{"CMD":"VIDEO_SUP_REQ","PARA":{"VideoFormat":3}}"""
    private val videoCtrl = """{"CMD":"VIDEO_CTRL","PARA":{"PlayStatus":1}}"""

    private fun QdTransport.car(vararg commands: String) = commands.forEach { json ->
        QdFrames.json(QdFrames.TYPE_CMD, json).let { feed(it, it.size) }
    }

    /** The video frames that wait in the transport's queue, as their H.264 payloads; it empties the queue. */
    private fun QdTransport.videoQueued(): List<ByteArray> {
        @Suppress("UNCHECKED_CAST")
        val queue = QdTransport::class.java.getDeclaredField("queue").apply { isAccessible = true }.get(this) as java.util.concurrent.BlockingQueue<Queued>
        val out = mutableListOf<ByteArray>()
        val reader = QdReader({ type, _, payload -> if (type == QdFrames.TYPE_VIDEO) out += payload }, { _, _ -> }, {})
        while (true) (queue.poll() ?: break).bytes.let { reader.feed(it, it.size) }
        return out
    }

    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 1, 0, 0, 0, 1, 0x68, 2)
    private fun key(n: Int) = byteArrayOf(0, 0, 0, 1, 0x65, n.toByte())
    private fun delta(n: Int) = byteArrayOf(0, 0, 0, 1, 0x41, n.toByte())

    private fun transport(host: MirrorHost) = QdTransport(mock(UsbAccessoryConnection::class.java), mock(DiagnosticLogger::class.java), host) {}

    @Test
    fun `the car's repeated start keeps the encoder and the Android Auto session`() {
        val session = session()
        val qd = transport(session)
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)

        assertEquals(1, encoders.constructed().size)
        verify(encoders.constructed().single(), never()).release()
        assertEquals(1, calls(displays.constructed().single(), "attach"))
        assertEquals("Android Auto is put on the car's screen one time", 1, calls(displays.constructed().single(), "showAa"))
        verify(probe, never()).stop()
        assertSame(probe, AaSessionProbe.active)
        assertEquals(ConnectionPhase.STREAMING, ConnectionStateHolder.snapshot.phase)
    }

    @Test
    fun `after the repeated start the car gets the codec config and a key frame first`() {
        val session = session()
        val qd = transport(session)
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)
        val out = encoderOutput.single()
        out(config, true, false)
        out(key(1), false, true)
        out(delta(2), false, false)
        assertFrames(listOf(config, key(1), config, delta(2)), qd.videoQueued())
        val asked = calls(encoders.constructed().single(), "requestKeyFrame")

        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)

        assertEquals("asks at once", asked + 1, calls(encoders.constructed().single(), "requestKeyFrame"))
        // A frame that needs an older one must not come first.
        out(delta(3), false, false)
        out(key(4), false, true)
        out(delta(5), false, false)
        assertFrames(listOf(config, key(4), config, delta(5)), qd.videoQueued())
    }

    @Test
    fun `a repeated start that asks for another picture replaces the encoder and releases the old one`() {
        val session = session()
        val qd = transport(session)
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)
        qd.car(carInfo, videoSupReq, videoArgs(bitRate = 2_000_000), videoCtrl)

        val (old, new) = encoders.constructed()
        verify(old, times(1)).release()
        verify(new, never()).release()
        verify(probe, never()).stop()
        assertEquals(1, calls(displays.constructed().single(), "showAa"))
    }

    @Test
    fun `an encoder that does not start is released, and the next request makes a new one`() {
        closeables.remove(encoders)
        encoders.close()
        encoders = mockConstruction(CarVideoEncoder::class.java) { encoder, made ->
            if (made.count == 1) doThrow(IllegalStateException("made-up encoder fault")).`when`(encoder).start()
            `when`(encoder.inputSurface).thenReturn(mock(Surface::class.java))
        }.closeLater()
        val session = session()
        val qd = transport(session)
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)

        val (failed, second) = encoders.constructed()
        verify(failed, times(1)).release()
        verify(second, never()).release()
    }

    @Test
    fun `an encoder that fails after a running one leaves no released encoder behind`() {
        closeables.remove(encoders)
        encoders.close()
        encoders = mockConstruction(CarVideoEncoder::class.java) { encoder, made ->
            if (made.count == 2) doThrow(IllegalStateException("made-up encoder fault")).`when`(encoder).start()
            `when`(encoder.inputSurface).thenReturn(mock(Surface::class.java))
        }.closeLater()
        val qd = transport(session())
        qd.car(carInfo, videoSupReq, videoArgs(), videoCtrl)
        qd.car(carInfo, videoSupReq, videoArgs(bitRate = 2_000_000), videoCtrl)
        qd.car(carInfo, videoSupReq, videoArgs(bitRate = 2_000_000), videoCtrl)

        assertEquals("the car's next request gets a new encoder", 3, encoders.constructed().size)
        verify(encoders.constructed()[0], times(1)).release()
        verify(encoders.constructed()[2], never()).release()
    }

    private fun assertFrames(expected: List<ByteArray>, actual: List<ByteArray>) {
        assertEquals(expected.map { it.toList() }, actual.map { it.toList() })
    }

    private fun calls(mock: Any, name: String) = mockingDetails(mock).invocations.count { it.method.name == name }

    // --- the wait for Bluetooth, and the music after a late connection ---

    private fun device(id: Int, type: Int): AudioDeviceInfo = mock(AudioDeviceInfo::class.java).also {
        `when`(it.id).thenReturn(id)
        `when`(it.type).thenReturn(type)
        `when`(it.isSink).thenReturn(true)
    }

    /** A session whose accessory opened, with a transport that only records what it is told. */
    private fun startedSession(): Pair<CarSession, QdTransport> {
        if (::transports.isInitialized) {
            closeables.remove(transports)
            transports.close()
        }
        transports = mockConstruction(QdTransport::class.java).closeLater()
        val session = openSession(QdTransport.MANUFACTURER)
        return session to transports.constructed().single()
    }

    private fun openSession(maker: String): CarSession {
        val file = File.createTempFile("late-bluetooth", null).apply { deleteOnExit() }
        val pfd = mock(ParcelFileDescriptor::class.java)
        val open = FileInputStream(file).closeLater()
        `when`(pfd.fileDescriptor).thenReturn(open.fd)
        val usb = mock(UsbManager::class.java)
        `when`(usb.openAccessory(any())).thenReturn(pfd)
        `when`(context.getSystemService(Context.USB_SERVICE)).thenReturn(usb)
        val accessory = mock(UsbAccessory::class.java)
        `when`(accessory.manufacturer).thenReturn(maker)
        val session = CarSession(context, accessory, onMusicStopped = { musicStops++ }) {}
        assertEquals(true, session.start(pluggedInAt = clock - OPENED_AFTER))
        return session
    }

    private fun outputs() = mockingDetails(audio).invocations
        .last { it.method.name == "registerAudioDeviceCallback" }.arguments[0] as AudioDeviceCallback

    /** Moves the clock, and runs what waits on the main thread on its time. */
    private fun pass(ms: Long) {
        val end = clock + ms
        while (true) {
            val next = delayed.filter { it.first <= end }.minByOrNull { it.first } ?: break
            delayed.remove(next)
            clock = maxOf(clock, next.first)
            next.second.run()
        }
        clock = end
    }

    private val a2dp = device(7, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
    private val sco = device(8, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
    private val memory get() = AppSettings.bluetoothWaitMemory(context)

    private fun lateBluetooth(session: CarSession) {
        pass(8_500)
        session.onCarBluetooth(0)
        pass(300)
        outputs().onAudioDevicesAdded(arrayOf(a2dp))
    }

    /** The transport closes, as its watchdog or a read error does. */
    private fun CarSession.closeLink(reason: String) {
        CarSession::class.java.getDeclaredMethod("onTransportClosed", String::class.java).apply { isAccessible = true }.invoke(this, reason)
    }

    @Test
    fun `the watch starts before the first message goes to the car`() {
        val (_, qd) = startedSession()

        val order = org.mockito.Mockito.inOrder(audio, qd)
        order.verify(audio).registerAudioDeviceCallback(any(), any())
        order.verify(qd).start(false)
    }

    @Test
    fun `the first message waits for both outputs`() {
        memory.hadOutputs = true
        val (session, qd) = startedSession()
        verify(qd).start(true)
        assertTrue(session.waitedForBluetooth)
        pass(3_000)
        outputs().onAudioDevicesAdded(arrayOf(sco, device(9, AudioDeviceInfo.TYPE_WIRED_HEADPHONES)))
        pass(1_000)
        outputs().onAudioDevicesRemoved(arrayOf(sco))
        outputs().onAudioDevicesAdded(arrayOf(a2dp))
        verify(qd, never()).sendFirst()
        outputs().onAudioDevicesAdded(arrayOf(sco))
        verify(qd, times(1)).sendFirst()
        pass(60_000)

        verify(qd, times(1)).sendFirst()
        assertEquals(1, logged("late bluetooth: the first message waited 4.0 s: both Bluetooth outputs are up").size)
    }

    @Test
    fun `with no Bluetooth the first message goes out 10 s after the plug-in`() {
        memory.hadOutputs = true
        val (_, qd) = startedSession()
        pass(10_000 - OPENED_AFTER - 1)
        verify(qd, never()).sendFirst()
        pass(1)

        verify(qd, times(1)).sendFirst()
        assertEquals(1, memory.missedWaits)
    }

    @Test
    fun `a link that has the outputs makes the next one wait`() {
        val (session, qd) = startedSession()
        assertFalse(session.waitedForBluetooth)
        outputs().onAudioDevicesAdded(arrayOf(a2dp, sco))
        verify(qd, never()).sendFirst()

        verify(startedSession().second).start(true)
    }

    @Test
    fun `no wait with the outputs up, with Bluetooth off, with the switch off or with no watch`() {
        memory.hadOutputs = true
        `when`(audio.getDevices(anyInt())).thenReturn(arrayOf(a2dp, sco))
        verify(startedSession().second).start(false)
        `when`(audio.getDevices(anyInt())).thenReturn(arrayOf())

        `when`(bluetooth.isEnabled).thenReturn(false)
        verify(startedSession().second).start(false)
        `when`(bluetooth.isEnabled).thenReturn(true)

        AppSettings.putBoolean(context, AppSettings.KEY_WAIT_FOR_BLUETOOTH, false)
        verify(startedSession().second).start(false)
        AppSettings.putBoolean(context, AppSettings.KEY_WAIT_FOR_BLUETOOTH, true)
        verify(startedSession().second).start(true)

        doThrow(IllegalStateException("made-up fault")).`when`(audio).registerAudioDeviceCallback(any(), any())
        verify(startedSession().second).start(false)
    }

    @Test
    fun `a CarbitLink car gets no wait and no watch`() {
        memory.hadOutputs = true
        val adb = mockConstruction(AdbTransport::class.java).closeLater()
        mockConstruction(MirrorControlChannel::class.java).closeLater()
        val session = openSession("made-up maker")

        verify(adb.constructed().single()).start()
        assertFalse(session.waitedForBluetooth)
        verify(audio, never()).registerAudioDeviceCallback(any(), any())
    }

    @Test
    fun `a car that the watchdog gives up after a wait ends the waits, and other ends do not`() {
        memory.hadOutputs = true
        val stuck = "watchdog: a write has been stuck for 10s"

        startedSession().first.also { pass(20_000) }.closeLink("read failed: made-up")
        assertFalse("an unplug", memory.refused)

        memory.missedWaits = 0
        val (session, _) = startedSession()
        pass(20_000)
        session.onCarShowsPicture()
        session.closeLink(stuck)
        assertFalse("the car showed the picture", memory.refused)

        memory.missedWaits = 0
        startedSession().first.also { pass(20_000) }.closeLink(stuck)
        assertTrue(memory.refused)
        verify(startedSession().second).start(false)
    }

    @Test
    fun `the end of the link during the wait sends nothing`() {
        memory.hadOutputs = true
        val (session, qd) = startedSession()
        pass(3_000)
        session.closeLink("read failed: made-up")
        pass(60_000)

        verify(qd, never()).sendFirst()
        assertEquals(0, memory.missedWaits)
        assertEquals(1, logged("late bluetooth: the first message waited 3.0 s: the link ended before it").size)
    }

    @Test
    fun `an output that was there when the link opened, or that is no music output, is no late connection`() {
        val before = arrayOf(a2dp)
        `when`(audio.getDevices(anyInt())).thenReturn(before)
        val (session, _) = startedSession()
        // Android lists the known outputs again in the first call.
        outputs().onAudioDevicesAdded(before)
        outputs().onAudioDevicesAdded(arrayOf(sco))
        session.onCarBluetooth(0)
        pass(60_000)

        assertEquals(emptyList<String>(), logged("late bluetooth: the car's Bluetooth connected late"))
    }

    @Test
    fun `the touches and the music reach the rules`() {
        val (session, _) = startedSession()
        lateBluetooth(session)
        pass(1_100)
        // The start of the encoder puts Android Auto on the car's screen, and the session listens to its music.
        session.onCaptureConfig(CaptureConfig(1760, 720, 60, 1, 3_801_600, 0, 0, 0, align = 2))
        session.onCarShowsPicture()
        val listener = mockingDetails(probe).invocations.last { it.method.name == "setOnMusic" }.arguments[0]
        @Suppress("UNCHECKED_CAST")
        val music = listener as (Music?) -> Unit
        pass(10_000)
        music(Music.PLAYING)
        pass(500)
        session.onTouch(CarTouch.single(MotionEvent.ACTION_DOWN, 10, 10))
        music(Music.PAUSED)
        pass(5_000)
        assertEquals("the driver touched the screen", 0, musicStops)
        music(Music.PLAYING)
        session.onTouch(CarTouch.single(MotionEvent.ACTION_UP, 10, 10))
        pass(500)
        music(Music.PAUSED)
        pass(5_000)

        assertEquals(1, musicStops)
        assertEquals(listOf("late bluetooth: music stopped by itself after 0.5 s"), logged("late bluetooth: music stopped by itself"))
    }

    @Test
    fun `the end of the session ends the watch`() {
        val (session, _) = startedSession()
        lateBluetooth(session)
        CarSession::class.java.getDeclaredMethod("release").apply { isAccessible = true }.invoke(session)
        pass(60_000)

        assertEquals(emptyList<String>(), logged("late bluetooth: the car's Bluetooth connected late"))
        verify(audio).unregisterAudioDeviceCallback(any())
    }

    private companion object {
        /** From the plug-in to the open link. */
        const val OPENED_AFTER = 200L
    }
}
