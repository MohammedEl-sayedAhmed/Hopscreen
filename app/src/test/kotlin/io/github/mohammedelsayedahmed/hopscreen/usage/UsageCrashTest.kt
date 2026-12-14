package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.util.Collections
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLHandshakeException

class UsageCrashTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val usageFile: File get() = File(folder.root, "usage.json")
    private val crashPath: File get() = File(folder.root, "usage-crash.json")

    /** The switch: null before the notice, then true or false. */
    private var switch: Boolean? = true

    /** The threads that asked whether the counts are allowed. */
    private val threads: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    private fun engine() = UsageEngine(UsageStore(usageFile)) {
        threads += Thread.currentThread().name
        switch == true
    }

    private fun at(text: String): Instant = Instant.parse(text)

    private fun frame(cls: String, method: String, line: Int = 10) = StackTraceElement(cls, method, "File.kt", line)

    private fun own(name: String) = UsageCrash.PACKAGE + name

    /** A crash with a message and a full trace: Android frames first, then two frames of the app. */
    private fun crashWithTrace(): Throwable = IllegalStateException("token 0100 123 4567 for HU7F3A9C21D4E5").apply {
        stackTrace = arrayOf(
            frame("android.media.MediaCodec", "native_dequeueOutputBuffer", 700),
            frame(own("link.CarSession"), "start", 120),
            frame(own("service.UsbLinkForegroundService"), "onStartCommand", 300),
            frame("android.os.Handler", "dispatchMessage", 99),
        )
    }

    @After
    fun reset() {
        Usage.use(null)
    }

    // ---- the props ----

    @Test
    fun `a crash with a message and a trace gives an event with no message and no trace`() {
        val e = engine()
        val crash = CrashFile(crashPath)
        Usage.use(e, system = { UsageSamples.system }, crashFile = crash, sessionActive = { true })
        Usage.crashed(Thread(null, {}, "QDLink-reader"), crashWithTrace())

        val text = crashPath.readText()
        for (part in listOf("token", "0100", "7F3A9C21D4E5", "android.", "Handler", "UsbLinkForegroundService", "File.kt")) {
            assertFalse("the file holds $part", text.contains(part))
        }

        Usage.queueLastCrash()
        Usage.awaitIdle()
        val event = e.state.queue.single()
        assertEquals(UsageTables.CRASH, event.name)
        val expected = linkedMapOf<String, Any>(
            "type" to "IllegalStateException",
            "frame" to "link.CarSession.start",
            "line" to 120,
            "thread" to "link",
            "in_session" to 1,
        )
        assertEquals(expected, event.props)
        assertFalse(crashPath.exists())
    }

    @Test
    fun `a crash with no frame in Hopscreen's code gives frame none and line 0`() {
        val android = RuntimeException("boom").apply {
            stackTrace = arrayOf(frame("android.os.Handler", "dispatchMessage"), frame("java.lang.Thread", "run"))
        }
        assertEquals(UsagePatterns.NONE to 0, UsageCrash.place(android))
        val noTrace = OutOfMemoryError().apply { stackTrace = emptyArray() }
        assertEquals(UsagePatterns.NONE to 0, UsageCrash.place(noTrace))
        val props = UsageCrash.props(android, "main", inSession = false)
        assertEquals("none", props["frame"])
        assertEquals(0, props["line"])
        assertEquals(0, props["in_session"])
        assertTrue(checked(UsageEvent(UsageTables.CRASH, props, UsageSamples.system)) != null)
    }

    @Test
    fun `the frame is the top frame of the app's own code, without the package`() {
        fun placeOf(vararg frames: StackTraceElement) = UsageCrash.place(RuntimeException().apply { stackTrace = arrayOf(*frames) })
        assertEquals("ui.MainActivity\$onCreate\$1.invoke" to 42, placeOf(frame(own("ui.MainActivity\$onCreate\$1"), "invoke", 42)))
        assertEquals("aa.AaSessionProbe.<init>" to 7, placeOf(frame(own("aa.AaSessionProbe"), "<init>", 7)))
        // A line that is not known is 0, and a line above the rule's top is cut to it.
        assertEquals("link.PxcChannel.send" to 0, placeOf(frame(own("link.PxcChannel"), "send", -2)))
        assertEquals("link.PxcChannel.send" to 99_999, placeOf(frame(own("link.PxcChannel"), "send", 123_456)))
        // A frame that does not fit the pattern (a Kotlin name with a hyphen) gives none.
        assertEquals(UsagePatterns.NONE to 0, placeOf(frame(own("ui.Theme"), "color-vNxB06k", 3)))
        // A package that only starts like the app's is not the app's code.
        assertEquals(UsagePatterns.NONE to 0, placeOf(frame("io.github.mohammedelsayedahmed.hopscreenx.A", "b")))
        assertTrue(UsageCrash::class.java.name.startsWith(UsageCrash.PACKAGE))
    }

    @Test
    fun `the type is the class or its nearest parent in the list`() {
        assertEquals("IllegalStateException", UsageCrash.type(IllegalStateException()))
        assertEquals("NumberFormatException", UsageCrash.type(NumberFormatException()))
        assertEquals("IndexOutOfBoundsException", UsageCrash.type(ArrayIndexOutOfBoundsException()))
        assertEquals("SocketException", UsageCrash.type(ConnectException()))
        assertEquals("SocketTimeoutException", UsageCrash.type(SocketTimeoutException()))
        assertEquals("SSLException", UsageCrash.type(SSLHandshakeException("x")))
        assertEquals("IOException", UsageCrash.type(UnknownHostException()))
        assertEquals("FileNotFoundException", UsageCrash.type(FileNotFoundException()))
        assertEquals("TimeoutException", UsageCrash.type(TimeoutException()))
        assertEquals("StackOverflowError", UsageCrash.type(StackOverflowError()))
        assertEquals("other", UsageCrash.type(UnsupportedOperationException()))
        assertEquals("other", UsageCrash.type(object : Exception() {}))
        // The cause does not count.
        assertEquals("other", UsageCrash.type(RuntimeException(IOException())))
        val codec = sequenceOf("android.media.MediaCodec\$CodecException", "java.lang.IllegalStateException")
        assertEquals("MediaCodecException", UsageCrash.type(codec))
        assertEquals("RemoteException", UsageCrash.type(sequenceOf("android.os.DeadObjectException", "android.os.RemoteException")))
    }

    @Test
    fun `every type and thread kind is a value of the table`() {
        val rules = UsageTables.EVENTS.getValue(UsageTables.CRASH)
        val types = (rules.getValue("type") as Rule.OneOf).values
        assertEquals(types.toSet(), (UsageCrash.TYPES.values + "MediaCodecException" + "other").toSet())
        val kinds = (rules.getValue("thread") as Rule.OneOf).values
        assertEquals(kinds.toSet(), (UsageCrash.THREADS.map { it.second } + "main" + "other").toSet())
    }

    @Test
    fun `the thread kind comes from the thread name`() {
        val kinds = mapOf(
            "main" to "main",
            "QDLink-reader" to "link",
            "SocketTransport-read-5288" to "link",
            "AdbTransport" to "link",
            "car-name" to "link",
            "AaSessionProbe" to "aa",
            "AaSessionProbe-touch" to "aa",
            "AaTlsReceiver-conn" to "aa",
            "AndroidAuto-server-poll" to "aa",
            "AaVideoDecoder" to "video",
            "CarVideoEncoder" to "video",
            "UpdateJob" to "job",
            "usage" to "job",
            "DiagnosticLogger" to "other",
            "binder:1234_2" to "other",
            "QDLinkX" to "other",
            "mainly" to "other",
        )
        kinds.forEach { (name, kind) -> assertEquals(name, kind, UsageCrash.thread(name)) }
    }

    // ---- the handler ----

    private class Jobs : UsageJobControl {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun schedule() { calls += "schedule" }
        override fun cancel() { calls += "cancel" }
    }

    @Test
    fun `the handler makes no network call and hands no work to another thread`() {
        val posts = Collections.synchronizedList(mutableListOf<Int>())
        val sender = UsageSender(UsageSamples.APP_KEY, Transport { body, _ -> posts += body.size; Answer(200, "{}") })
        val jobs = Jobs()
        val e = engine()
        Usage.use(e, sender = sender, jobs = jobs, system = { UsageSamples.system }, crashFile = CrashFile(crashPath))
        threads.clear()
        Usage.crashed(Thread.currentThread(), crashWithTrace())
        Usage.awaitIdle()
        assertTrue(crashPath.isFile)
        assertTrue(posts.isEmpty())
        assertTrue(jobs.calls.isEmpty())
        assertEquals(setOf(Thread.currentThread().name), threads.toSet())
        assertFalse(usageFile.exists())
    }

    @Test
    fun `the handler writes nothing while the counts are off`() {
        for (value in listOf(null, false)) {
            switch = value
            val e = engine()
            Usage.use(e, system = { UsageSamples.system }, crashFile = CrashFile(crashPath))
            Usage.crashed(Thread.currentThread(), crashWithTrace())
            Usage.awaitIdle()
            assertFalse(crashPath.exists())
            assertFalse(usageFile.exists())
        }
    }

    @Test
    fun `the handler never throws`() {
        // No counts at all.
        Usage.use(null)
        Usage.crashed(Thread.currentThread(), crashWithTrace())
        // A file that cannot be written: its folder is a file.
        val blocked = File(folder.root, "blocked").apply { writeText("x") }
        Usage.use(engine(), crashFile = CrashFile(File(blocked, "usage-crash.json")))
        Usage.crashed(Thread.currentThread(), crashWithTrace())
        // Settings that cannot be read.
        Usage.use(UsageEngine(UsageStore(usageFile)) { throw IllegalStateException("no settings") }, crashFile = CrashFile(crashPath))
        Usage.crashed(Thread.currentThread(), crashWithTrace())
        assertFalse(crashPath.exists())
    }

    @Test
    fun `the next start drops the file when the counts are off by then`() {
        CrashFile(crashPath).write(UsageSamples.props.getValue(UsageTables.CRASH))
        switch = false
        val e = engine()
        Usage.use(e, system = { UsageSamples.system }, crashFile = CrashFile(crashPath))
        Usage.queueLastCrash()
        Usage.awaitIdle()
        assertFalse(crashPath.exists())
        assertTrue(e.state.queue.isEmpty())
    }

    @Test
    fun `a broken or changed file queues nothing and is deleted`() {
        val crash = CrashFile(crashPath)
        crashPath.writeText("{\"type\":\"IllegalSt")
        assertNull(crash.take())
        assertFalse(crashPath.exists())
        assertNull(crash.take())

        val e = engine()
        Usage.use(e, system = { UsageSamples.system }, crashFile = crash)
        crash.write(UsageSamples.props.getValue(UsageTables.CRASH) + ("message" to "boom"))
        Usage.queueLastCrash()
        Usage.awaitIdle()
        assertTrue(e.state.queue.isEmpty())
        assertFalse(crashPath.exists())
    }

    // ---- at most 3 a week ----

    private val props = UsageSamples.props.getValue(UsageTables.CRASH)

    @Test
    fun `the fourth crash of one week is not queued`() {
        val e = engine()
        val queued = (1..4).map { e.addCrash(at("2026-12-1${it + 3}T10:00:00Z"), props + ("line" to it), UsageSamples.system) }
        assertEquals(listOf(true, true, true, false), queued)
        assertEquals(listOf(1, 2, 3), e.state.queue.map { it.props["line"] })
        assertEquals("2026-W51", e.state.crashWeek)
        assertEquals(3, e.state.crashEvents)
        // The limit holds after a restart too: it is in usage.json.
        assertFalse(UsageEngine(UsageStore(usageFile)) { true }.addCrash(at("2026-12-18T10:00:00Z"), props, UsageSamples.system))
    }

    @Test
    fun `the fourth crash through the next starts is not queued`() {
        val e = engine()
        val crash = CrashFile(crashPath)
        Usage.use(e, system = { UsageSamples.system }, crashFile = crash)
        repeat(4) {
            Usage.crashed(Thread.currentThread(), crashWithTrace())
            Usage.queueLastCrash()
            Usage.awaitIdle()
        }
        assertEquals(3, e.state.queue.count { it.name == UsageTables.CRASH })
        assertFalse(crashPath.exists())
    }

    @Test
    fun `a new week allows 3 more`() {
        val e = engine()
        repeat(3) { assertTrue(e.addCrash(at("2026-12-20T23:00:00Z"), props, UsageSamples.system)) }
        assertFalse(e.addCrash(at("2026-12-20T23:59:59Z"), props, UsageSamples.system))
        // Monday 2026-12-21 starts the next ISO week (UTC).
        assertTrue(e.addCrash(at("2026-12-21T00:00:00Z"), props, UsageSamples.system))
        assertEquals("2026-W52", e.state.crashWeek)
        assertEquals(1, e.state.crashEvents)
    }

    @Test
    fun `a crash event that fails the check does not use up the week`() {
        val e = engine()
        assertFalse(e.addCrash(at("2026-12-14T10:00:00Z"), props + ("line" to 100_000), UsageSamples.system))
        assertEquals(0, e.state.crashEvents)
        assertTrue(e.state.queue.isEmpty())
    }

    @Test
    fun `a crash adds nothing to the crashes count`() {
        val e = engine()
        e.addCrash(at("2026-12-14T10:00:00Z"), props, UsageSamples.system)
        assertTrue(e.state.weeks.isEmpty())
    }

    @Test
    fun `nothing is queued while the counts are off`() {
        switch = null
        val e = engine()
        assertFalse(e.addCrash(at("2026-12-14T10:00:00Z"), props, UsageSamples.system))
        assertEquals(UsageState(), e.state)
        assertFalse(usageFile.exists())
    }

    @Test
    fun `the store keeps the week of the crash events and drops a broken one`() {
        val store = UsageStore(usageFile)
        store.write(UsageState(crashWeek = "2026-W51", crashEvents = 2))
        assertEquals(UsageState(crashWeek = "2026-W51", crashEvents = 2), store.read())
        usageFile.writeText("{\"crashWeek\":\"2026-51\",\"crashEvents\":2}")
        assertEquals(UsageState(), store.read())
        usageFile.writeText("{\"crashWeek\":\"2026-W51\",\"crashEvents\":9}")
        assertEquals(UsageState(crashWeek = "2026-W51", crashEvents = 3), store.read())
    }
}
