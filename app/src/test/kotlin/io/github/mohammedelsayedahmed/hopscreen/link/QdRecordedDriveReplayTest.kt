package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.res.Resources
import android.os.Build
import android.util.DisplayMetrics
import io.github.mohammedelsayedahmed.hopscreen.car.CarCodes
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usage.Answer
import io.github.mohammedelsayedahmed.hopscreen.usage.Usage
import io.github.mohammedelsayedahmed.hopscreen.usage.UsageEngine
import io.github.mohammedelsayedahmed.hopscreen.usage.UsageSamples
import io.github.mohammedelsayedahmed.hopscreen.usage.UsageSender
import io.github.mohammedelsayedahmed.hopscreen.usage.UsageState
import io.github.mohammedelsayedahmed.hopscreen.usage.UsageStore
import io.github.mohammedelsayedahmed.hopscreen.usage.UsageTables
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`

/**
 * #42: replays the car side of recorded QDLink drives into
 * [QdTransport.feed], and checks the bytes the phone writes back to the car.
 *
 * In all 18 recorded sessions in which the car showed the picture, the car sent the same commands
 * in the same order with the same values: CAR_INFO, VIDEO_SUP_REQ, VIDEO_ARGS, VIDEO_CTRL,
 * KEY_FRAME_REQ, with HEARTBEAT and BT_ADDR in between. The phone answered with the same four
 * commands each time. The command names, the key sets and the values that depend neither on the
 * time nor on the phone are the recorded ones. The car's codes, ID, project ID and Bluetooth address
 * are made up.
 */
class QdRecordedDriveReplayTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val logger = mock(DiagnosticLogger::class.java)
    private val conn = mock(UsbAccessoryConnection::class.java)
    private val host = CodesHost()
    private lateinit var wire: File
    private lateinit var resources: MockedStatic<Resources>
    private lateinit var qd: QdTransport

    /** [FakeMirrorHost], plus the car codes the transport hands over. */
    private class CodesHost(val inner: FakeMirrorHost = FakeMirrorHost()) : MirrorHost by inner {
        val codes = mutableListOf<CarCodes>()
        override fun onCarCodes(codes: CarCodes) {
            this.codes += codes
        }
    }

    @Before
    fun setUp() {
        wire = tmp.newFile()
        `when`(conn.output).thenReturn(FileOutputStream(wire))
        // A made-up phone screen of 2400 x 1080 for PHONE_INFO.
        val metrics = mock(DisplayMetrics::class.java)
        metrics.widthPixels = 1080
        metrics.heightPixels = 2400
        val system = mock(Resources::class.java)
        `when`(system.displayMetrics).thenReturn(metrics)
        resources = mockStatic(Resources::class.java)
        resources.`when`<Resources> { Resources.getSystem() }.thenReturn(system)
        qd = QdTransport(conn, logger, host) {}
    }

    @After
    fun tearDown() {
        resources.close()
    }

    // --- the car's side, in the recorded shapes ---

    private val carInfo = """{"CMD":"CAR_INFO","PARA":{"Version":"9.9","ProjectID":"00000000000000000000000000000000",""" +
        """"CarUUID":"000000X00000001","CarName":"","CarType":"XYZ","CarFactory":"999","HUFactory":"998","Platform":0,""" +
        """"PlatformVersion":"","CarSystemTime":1700000000,"CarWidth":1760,"CarHeight":720,"MirrorTypeReq":2,""" +
        """"CarFeature":{"legal_app_watch":1}}}"""
    private val heartbeat = """{"CMD":"HEARTBEAT","PARA":null}"""
    private val videoSupReq = """{"CMD":"VIDEO_SUP_REQ","PARA":{"VideoFormat":3}}"""
    private val videoArgs = """{"CMD":"VIDEO_ARGS","PARA":{"Width":1760,"Height":720,"EncodingType":3,""" +
        """"FrameRate":60,"BitRate":3801600,"FrameInterval":2}}"""
    private val videoCtrl = """{"CMD":"VIDEO_CTRL","PARA":{"PlayStatus":1}}"""
    private val keyFrameReq = """{"CMD":"KEY_FRAME_REQ","PARA":null}"""
    private fun btAddr(status: Int, needAutoConnect: Int) =
        """{"CMD":"BT_ADDR","PARA":{"BluetoothStatus":$status,"BluetoothAddr":"02:00:00:00:00:01","NeedAutoConnect":$needAutoConnect}}"""

    /** The car's commands of one session, in the recorded order. */
    private val recordedSession = listOf(
        carInfo, heartbeat, videoSupReq, videoArgs, heartbeat, videoCtrl, keyFrameReq,
        btAddr(0, 1), heartbeat, btAddr(0, 0), heartbeat, keyFrameReq, btAddr(1, 1), heartbeat,
    )

    /** What the car sends after another AppStatus: all its start messages again, with the same values (two logs of December 2026). */
    private val repeatedStart = listOf(carInfo, videoSupReq, videoArgs, videoCtrl)

    /** Feeds each command as the car sends it: one 5A5A frame, in 512-byte reads. */
    private fun replay(commands: List<String>) {
        for (json in commands) {
            val frame = QdFrames.json(QdFrames.TYPE_CMD, json)
            for (off in frame.indices step QdFrames.CHUNK) {
                val chunk = frame.copyOfRange(off, minOf(off + QdFrames.CHUNK, frame.size))
                qd.feed(chunk, chunk.size)
            }
        }
    }

    /** A frame the phone wrote to the car: type, format and the JSON body. */
    private data class Sent(val msgType: Int, val format: Int, val json: JSONObject)

    /**
     * Runs the write loop over everything queued so far and parses what reached the car. Waits until
     * [expected] frames are written, then a little longer, so an extra frame would show.
     */
    private fun drainWire(expected: Int): List<Sent> {
        val writer = Thread({ qd.writeLoop() }, "test-qd-writer").apply { isDaemon = true; start() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (parse().size < expected && System.nanoTime() < deadline) Thread.sleep(10)
        Thread.sleep(300)
        writer.interrupt()
        writer.join(TimeUnit.SECONDS.toMillis(5))
        assertFalse("the write loop did not end", writer.isAlive)
        return parse()
    }

    private fun parse(): List<Sent> {
        val sent = mutableListOf<Sent>()
        val junk = mutableListOf<Int>()
        val reader = QdReader(
            { type, format, payload -> sent += Sent(type, format, JSONObject(String(payload))) },
            { _, _ -> junk += -1 },
            { junk += it.size },
        )
        val bytes = wire.readBytes()
        if (bytes.isNotEmpty()) reader.feed(bytes, bytes.size)
        assertEquals("only whole 5A5A frames reach the car", emptyList<Int>(), junk)
        return sent
    }

    private fun keys(o: JSONObject) = o.keys().asSequence().toSortedSet()

    // --- the replies ---

    @Test
    fun `the car's recorded commands get the recorded replies, in the recorded order and nothing else`() {
        replay(recordedSession)

        val sent = drainWire(expected = 4)

        assertEquals(listOf("PHONE_INFO", "UPDATE_NOTIFY", "VIDEO_SUP_RSP", "SPEECH_ARGS"), sent.map { it.json.getString("CMD") })
        sent.forEach {
            assertEquals("command frames", QdFrames.TYPE_CMD, it.msgType)
            assertEquals("JSON payloads", QdFrames.FORMAT_JSON, it.format)
            assertEquals(setOf("CMD", "PARA"), keys(it.json))
        }
    }

    @Test
    fun `PHONE_INFO has the recorded keys and the recorded values`() {
        replay(listOf(carInfo))

        val para = drainWire(expected = 2).first().json.getJSONObject("PARA")

        // The 18 recorded keys. On a JVM, Build.MANUFACTURER and Build.MODEL are null, and org.json drops a
        // key put with null; on a phone they are set, as in every recorded session.
        val unsetOnJvm = listOf("PhoneBrand" to Build.MANUFACTURER, "PhoneModel" to Build.MODEL)
            .filter { it.second == null }.map { it.first }
        assertEquals(
            sortedSetOf(
                "MirrorHeight", "MirrorHeightInApp", "MirrorTypeSupport", "MirrorWidth", "MirrorWidthInApp", "PhoneBrand",
                "PhoneFeature", "PhoneHeight", "PhoneHeightInApp", "PhoneModel", "PhoneName", "PhoneSystemTime", "PhoneUUID",
                "PhoneWidth", "PhoneWidthInApp", "Platform", "PlatformVersion", "Version",
            ) - unsetOnJvm.toSet(),
            keys(para),
        )
        assertEquals(Build.VERSION.SDK_INT.toString(), para.getString("PlatformVersion"))
        // Recorded in every session: the car's size echoed, QDLink 1.9.8, Android, nothing personal.
        assertEquals(1760, para.getInt("PhoneWidthInApp"))
        assertEquals(720, para.getInt("PhoneHeightInApp"))
        assertEquals(1760, para.getInt("MirrorWidthInApp"))
        assertEquals(720, para.getInt("MirrorHeightInApp"))
        assertEquals(2, para.getInt("MirrorTypeSupport"))
        assertEquals(0, para.getInt("Platform"))
        assertEquals("1.9.8", para.getString("Version"))
        assertEquals(0, para.getInt("PhoneSystemTime"))
        assertEquals("", para.getString("PhoneUUID"))
        // The log masks these two; the recorded build sent them empty.
        assertEquals("", para.getString("PhoneName"))
        assertEquals(setOf("PassistMobileNum"), keys(para.getJSONObject("PhoneFeature")))
        assertEquals("", para.getJSONObject("PhoneFeature").getString("PassistMobileNum"))
        // Phone-dependent values, from the made-up 2400 x 1080 screen: the car-shaped area that fits in it.
        assertEquals(2400, para.getInt("PhoneWidth"))
        assertEquals(1080, para.getInt("PhoneHeight"))
        assertEquals(1600, para.getInt("MirrorWidth"))
        assertEquals(720, para.getInt("MirrorHeight"))
    }

    @Test
    fun `the other replies carry the recorded values`() {
        replay(recordedSession)

        val byCmd = drainWire(expected = 4).associate { it.json.getString("CMD") to it.json.getJSONObject("PARA") }

        assertEquals(mapOf("UpdateStatus" to 5), byCmd.getValue("UPDATE_NOTIFY").toMap())
        assertEquals(mapOf("VideoFormat" to 3, "VideoSupport" to 1), byCmd.getValue("VIDEO_SUP_RSP").toMap())
        assertEquals(
            mapOf("EncodingType" to 1, "SampleRate" to 16000, "ChannelConfig" to 1, "AudioFormat" to 16),
            byCmd.getValue("SPEECH_ARGS").toMap(),
        )
    }

    @Test
    fun `car heartbeats, BT_ADDR and key frame requests get no reply`() {
        replay(listOf(carInfo))
        val afterCarInfo = drainWire(expected = 2).size
        wire.writeBytes(ByteArray(0))
        `when`(conn.output).thenReturn(FileOutputStream(wire))

        replay(listOf(heartbeat, btAddr(0, 1), btAddr(0, 0), btAddr(1, 1), keyFrameReq, heartbeat, videoCtrl))

        assertEquals(2, afterCarInfo)
        assertEquals(emptyList<Sent>(), drainWire(expected = 0))
    }

    // --- what the car's commands do on the phone ---

    @Test
    fun `the video starts as recorded - 1760x720 at 60 fps and 3801600 bit per s`() {
        replay(recordedSession)

        assertEquals(listOf(CaptureConfig(1760, 720, 60, 1, 3_801_600, 0, 0, 0, align = 2)), host.inner.capturedConfigs)
        assertTrue(
            "the recorded video line",
            logged().contains("QD video: 1760x720 fps=60 bitRate=3801600 (car asked fps=60 bitRate=3801600 interval=2 type=3)"),
        )
        assertEquals("VIDEO_CTRL PlayStatus=1 opens the stream once", 1, host.inner.opened.size)
        assertEquals("each KEY_FRAME_REQ proves the picture", 2, host.inner.shownCalls)
        assertEquals("each KEY_FRAME_REQ asks for a key frame", 2, host.inner.startVideoCalls)
    }

    @Test
    fun `a repeated start in the middle gets the same replies, asks for the same picture and opens the stream again`() {
        replay(recordedSession + repeatedStart)

        val replies = listOf("PHONE_INFO", "UPDATE_NOTIFY", "VIDEO_SUP_RSP", "SPEECH_ARGS")
        assertEquals(replies + replies, drainWire(expected = 8).map { it.json.getString("CMD") })
        assertEquals(1, host.inner.capturedConfigs.distinct().size)
        assertEquals(2, host.inner.opened.size)
        assertEquals("the same stream", 1, host.inner.opened.distinct().size)
    }

    @Test
    fun `another AppStatus is the same block as at the start, and it closes nothing`() {
        var closed: String? = null
        qd = QdTransport(conn, logger, host) { closed = it }
        replay(recordedSession)
        qd.repeatAppStatus()

        val writer = Thread({ qd.writeLoop() }, "test-qd-writer").apply { isDaemon = true; start() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        fun blocks() = wire.readBytes().toList().chunked(QdFrames.CHUNK).filter { QdBin.isBin(it.toByteArray()) }
        while (blocks().isEmpty() && System.nanoTime() < deadline) Thread.sleep(10)
        writer.interrupt()
        writer.join(TimeUnit.SECONDS.toMillis(5))

        assertEquals(listOf(QdFrames.appStatus(Build.VERSION.SDK_INT).toList()), blocks())
        assertEquals(null, closed)
    }

    @Test
    fun `CAR_INFO hands the car codes to the session`() {
        replay(listOf(carInfo))

        assertEquals(1, host.codes.size)
        val codes = host.codes.single()
        assertEquals("999", codes.maker)
        assertEquals("XYZ", codes.type)
        assertEquals("998", codes.headUnit)
        assertEquals(null, codes.ownName)
    }

    @Test
    fun `the recorded session closes nothing and logs no failed command`() {
        var closed: String? = null
        qd = QdTransport(conn, logger, host) { closed = it }

        replay(recordedSession)

        assertEquals(null, closed)
        assertFalse(logged().any { it.startsWith("QD command failed") })
    }

    @Test
    fun `the AppStatus sent at the start keeps its recorded layout`() {
        // Sent by start() before the car speaks; start() needs a real accessory, so the frame is checked here.
        val b = java.nio.ByteBuffer.wrap(QdFrames.appStatus(37))

        assertEquals(QdFrames.CHUNK, b.capacity())
        assertEquals("!BIN", String(b.array(), 0, 4))
        assertEquals(listOf(0, 512, 512, 64, 128, 128, 2), (4 until 32 step 4).map { b.getInt(it) })
        assertEquals((32 until 64).toList(), (32 until 64).map { b.get(it).toInt() })
        assertEquals(listOf(0, 1, 1, 37, 2), (64 until 84 step 4).map { b.getInt(it) })
        assertTrue((84 until 512).all { b.get(it).toInt() == 0 })
    }

    // --- what the recorded session counts for the usage week (AgDR-0019) ---

    private val oneSession = mapOf(
        "sessions" to 1, "sessions_cable" to 1, "sessions_qdlink" to 1, "to_stream_10_29" to 1,
        "sessions_picture" to 1, "minutes" to 20,
    )

    @Test
    fun `the recorded session raises the session counts of the usage week`() {
        assertEquals(oneSession, sessionOf(recordedSession).weeks.values.single().counts)
    }

    @Test
    fun `a car that repeats its start messages in the middle of a session is not counted twice`() {
        val state = sessionOf(recordedSession + repeatedStart + listOf(keyFrameReq, btAddr(0, 1), heartbeat))

        assertEquals(oneSession, state.weeks.values.single().counts)
    }

    /** The usage counts after one 20-minute session in which the car sends [commands]. */
    private fun sessionOf(commands: List<String>): UsageState {
        val engine = UsageEngine(UsageStore(File(tmp.root, "usage.json"))) { true }
        var ms = 0L
        Usage.use(engine, clock = { ms })
        // The same listener as Usage.init adds.
        val listener: (ConnectionSnapshot) -> Unit = { Usage.onConnection(it) }
        ConnectionStateHolder.addListener(listener)
        try {
            // Like CarSession: the open data stream is the streaming phase, and a key frame request proves the picture.
            val signal = CarPictureSignal()
            val session = object : MirrorHost by host {
                override fun onDataStreamOpen(stream: MirrorStream) {
                    host.onDataStreamOpen(stream)
                    ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
                }

                override fun onCarShowsPicture() {
                    host.onCarShowsPicture()
                    signal.onShown()
                }
            }
            qd = QdTransport(conn, logger, session) {}
            // The service starts a cable session, and the session opens the QDLink accessory.
            ConnectionStateHolder.update { it.copy(link = CarLink.CABLE) }
            signal.clear()
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.ATTACHED, accessoryManufacturer = QdTransport.MANUFACTURER, accessoryModel = "QDriveLink")
            }
            ms = 14_000
            // The car's commands arrive on the reader thread, as on the phone.
            val reader = Thread({ replay(commands) }, "QDLink-reader")
            reader.start()
            reader.join(TimeUnit.SECONDS.toMillis(5))
            ms = 14_000 + 20 * 60_000L
            // The car closes the link: the session ends, then the service.
            signal.clear()
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = "read failed: EIO") }
            ConnectionStateHolder.update { it.copy(link = CarLink.NONE) }
            Usage.awaitIdle()

            return engine.state
        } finally {
            ConnectionStateHolder.removeListener(listener)
            ConnectionStateHolder.update { ConnectionSnapshot() }
            Usage.use(null)
        }
    }

    /**
     * `CAR_INFO` of the test car of 2026-12-04, in the recorded shape: its codes (as in KnownCars), its `Version` "2.0"
     * and its empty `PlatformVersion` are the recorded ones. Its ID, project ID and own name are made up.
     */
    private val testCarInfo = carInfo
        .replace("\"CarType\":\"XYZ\",\"CarFactory\":\"999\",\"HUFactory\":\"998\"", "\"CarType\":\"2CC\",\"CarFactory\":\"003\",\"HUFactory\":\"107\"")
        .replace("\"Version\":\"9.9\"", "\"Version\":\"2.0\"")
        .replace("\"ProjectID\":\"00000000000000000000000000000000\"", "\"ProjectID\":\"5A0F00C1B2D3E4F5A6B7C8D9E0F1A2B3\"")
        .replace("\"CarUUID\":\"000000X00000001\"", "\"CarUUID\":\"LGBH52E05MY987654\"")
        .replace("\"CarName\":\"\"", "\"CarName\":\"MYOWNCARNAME\"")

    @Test
    fun `the recorded drive gives the car_month of the test car, and no ID of it`() = carMonthOfTheTestCar(emptyList())

    @Test
    fun `a car that says who it is a second time in the session still has one session in its car_month`() =
        carMonthOfTheTestCar(listOf(testCarInfo) + repeatedStart.drop(1))

    /** Checks the `car_month` event of the recorded drive, in which the car also sends [repeated] at the end. */
    private fun carMonthOfTheTestCar(repeated: List<String>) {
        // The replacements above all took place.
        assertTrue(listOf("2CC", "003", "107", "\"2.0\"", "5A0F00C1", "LGBH52E05MY987654", "MYOWNCARNAME").all { it in testCarInfo })
        val engine = UsageEngine(UsageStore(File(tmp.root, "usage.json"))) { true }
        Usage.use(engine, clock = { 0L })
        val listener: (ConnectionSnapshot) -> Unit = { Usage.onConnection(it) }
        ConnectionStateHolder.addListener(listener)
        try {
            val session = object : MirrorHost by host {
                override fun onDataStreamOpen(stream: MirrorStream) {
                    host.onDataStreamOpen(stream)
                    ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
                }

                override fun onCarShowsPicture() {
                    host.onCarShowsPicture()
                    ConnectionStateHolder.update { it.copy(carShowsPicture = true) }
                }
            }
            qd = QdTransport(conn, logger, session) {}
            ConnectionStateHolder.update { it.copy(link = CarLink.CABLE) }
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.ATTACHED, accessoryManufacturer = QdTransport.MANUFACTURER, accessoryModel = "QDriveLink")
            }
            // On this thread: the static mock of Resources, which PHONE_INFO needs, works only on the thread that made it.
            replay(listOf(testCarInfo) + recordedSession.drop(1) + repeated)
            assertFalse(logged().any { it.startsWith("QD command failed") })
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = "read failed: EIO", carShowsPicture = false) }
            ConnectionStateHolder.update { it.copy(link = CarLink.NONE) }
            Usage.awaitIdle()

            // The first run after the month ended queues the event.
            val month = engine.state.cars.keys.single()
            val next = YearMonth.parse(month).plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC)
            engine.tick(next, UsageSamples.system, null)
            val event = engine.state.queue.single { it.name == UsageTables.CAR_MONTH }

            assertEquals(
                mapOf(
                    "month" to month, "protocol" to "qdlink", "make" to "geely", "maker_code" to "003", "type_code" to "2CC",
                    "hu_code" to "107", "project" to "SS11", "brand_text" to "none", "model_text" to "none", "hu_name" to "none",
                    "car_sw" to "2.0", "cable" to 1, "wireless" to 0, "sessions" to "1", "result" to "picture",
                    "screen" to "other", "portrait" to 0,
                ),
                event.props,
            )
            val body = String(UsageSender(UsageSamples.APP_KEY, { _, _ -> Answer(200) }).body(listOf(event), Instant.now()))
            val codes = host.codes.distinct().single()
            listOf("5A0F00C1B2D3E4F5A6B7C8D9E0F1A2B3", "LGBH52E05MY987654", "MYOWNCARNAME", codes.idHash!!, codes.key,
                io.github.mohammedelsayedahmed.hopscreen.usage.UsageCars.storedKey(codes.key)).forEach {
                assertFalse("$it in the event", body.contains(it, ignoreCase = true))
            }
        } finally {
            ConnectionStateHolder.removeListener(listener)
            ConnectionStateHolder.update { ConnectionSnapshot() }
            Usage.use(null)
        }
    }

    private fun JSONObject.toMap(): Map<String, Any> = keys().asSequence().associateWith { get(it) }

    private fun logged(): List<String> = mockingDetails(logger).invocations
        .filter { it.method.name == "log" }
        .map { it.arguments[0] as String }
}
