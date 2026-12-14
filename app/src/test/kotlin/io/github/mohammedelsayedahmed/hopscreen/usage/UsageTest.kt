package io.github.mohammedelsayedahmed.hopscreen.usage

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

class UsageTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val threads: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    private fun engine() = UsageEngine(UsageStore(File(folder.root, "usage.json"))) {
        threads += Thread.currentThread().name
        true
    }

    @After
    fun reset() {
        Usage.use(null)
    }

    @Test
    fun `callers only hand work to the usage thread`() {
        val e = engine()
        Usage.use(e)
        Usage.count(WeekCount.STARTS)
        Usage.count(WeekCount.SESSIONS, 2)
        Usage.add(UsageSamples.crash(5))
        Usage.awaitIdle()
        assertEquals(setOf(Usage.THREAD), threads.toSet())
        val counts = e.state.weeks.values.single().counts
        assertEquals(mapOf("starts" to 1, "sessions" to 2), counts)
        assertEquals(listOf(5), e.state.queue.map { it.props["line"] })
    }

    @Test
    fun `forget runs on the usage thread and empties what was kept`() {
        val e = engine()
        Usage.use(e)
        Usage.count(WeekCount.STARTS)
        Usage.forget()
        Usage.awaitIdle()
        assertTrue(e.state.weeks.isEmpty())
        assertTrue(e.state.queue.isEmpty())
    }

    @Test
    fun `before init every call does nothing`() {
        Usage.use(null)
        Usage.count(WeekCount.STARTS)
        Usage.forget()
        Usage.awaitIdle()
        assertFalse(File(folder.root, "usage.json").exists())
    }

    @Test
    fun `a failure in the counts never reaches the caller`() {
        val broken = UsageEngine(UsageStore(File(folder.root, "usage.json"))) { throw IllegalStateException("no settings") }
        Usage.use(broken)
        Usage.count(WeekCount.STARTS)
        Usage.tick()
        Usage.awaitIdle()
        assertFalse(File(folder.root, "usage.json").exists())
    }

    @Test
    fun `a build without a key that it may send with stays off`() {
        // A test run with -PusageTestKey (debug) or -PusageKeyGithub (release) builds a test APK that may send. Then
        // this test has nothing to check. A plain run, as in CI, has no key.
        assumeTrue(UsageKey.sendKey(BuildConfig.DEBUG, BuildConfig.USAGE_KEY, BuildConfig.USAGE_TEST_KEY) == null)
        Usage.use(null)
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(folder.root)
        Usage.init(context)
        assertFalse(Usage.available)
        Usage.count(WeekCount.STARTS)
        Usage.tick()
        Usage.awaitIdle()
        assertFalse(File(folder.root, "usage.json").exists())
    }

    // ---- the counting points ----

    private fun counts(e: UsageEngine): Map<String, Int> = e.state.weeks.values.singleOrNull()?.counts ?: emptyMap()

    @Test
    fun `each counting point adds its count`() {
        val e = engine()
        Usage.use(e)
        Usage.logsShared()
        Usage.aaNotResponding()
        Usage.updateInstalled()
        Usage.aaPicture(1920, 1080)
        Usage.awaitIdle()
        assertEquals(mapOf("log_shares" to 1, "aa_not_responding" to 1, "update_installs" to 1), counts(e))
        assertEquals("1080p", e.state.aaResolution)
    }

    @Test
    fun `a stall counts not responding once in a car session, however many retry cycles it has`() {
        val e = engine()
        Usage.use(e)
        val linked = ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED)
        Usage.onConnection(linked)
        repeat(3) { Usage.aaNotResponding() }
        Usage.onConnection(ConnectionSnapshot())
        Usage.onConnection(linked)
        Usage.aaNotResponding()
        Usage.awaitIdle()
        assertEquals(2, counts(e)["aa_not_responding"])
    }

    @Test
    fun `a stop by the user before streaming is not a link failure`() {
        val e = engine()
        Usage.use(e)
        val linked = ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED)
        Usage.onConnection(linked)
        Usage.linkStopped()
        Usage.onConnection(ConnectionSnapshot())
        Usage.onConnection(linked)
        Usage.onConnection(ConnectionSnapshot())
        Usage.awaitIdle()
        assertEquals(mapOf("link_failures" to 1), counts(e))
    }

    @Test
    fun `an update install does not mark a day of use`() {
        val e = engine()
        Usage.use(e)
        Usage.updateInstalled()
        Usage.awaitIdle()
        assertEquals(0, e.state.weeks.values.single().days)
    }

    @Test
    fun `the counts turned on look at the exits, and a crash after that counts at the next start`() {
        var allowed = false
        val e = UsageEngine(UsageStore(File(folder.root, "usage.json"))) { allowed }
        var list = listOf(AppExit(1_000, 4))
        var looks = 0
        Usage.use(e, jobs = Jobs(), system = { UsageSamples.system }, exits = { looks++; list })
        // The first start shows the notice: the look runs, but is not done.
        Usage.screenShown()
        Usage.awaitIdle()
        assertEquals(null, e.state.exitsSeen)
        // "OK": the look runs again, counts nothing, keeps the newest exit, and the tick queues the install.
        allowed = true
        Usage.countsOn()
        Usage.awaitIdle()
        assertEquals(2, looks)
        assertEquals(1_000L, e.state.exitsSeen)
        assertTrue(counts(e).isEmpty())
        assertEquals(listOf(UsageTables.INSTALL), e.state.queue.map { it.name })
        // A crash after "OK", then the next start of the app.
        list = list + AppExit(2_000, 4)
        Usage.use(e, jobs = Jobs(), system = { UsageSamples.system }, exits = { list })
        Usage.screenShown()
        Usage.awaitIdle()
        assertEquals(1, counts(e)["crashes"])
    }

    @Test
    fun `the first screen counts one start and looks at the earlier exits once`() {
        val e = engine()
        e.countExits(java.time.Instant.now(), emptyList())
        var looks = 0
        Usage.use(e, exits = { looks++; listOf(AppExit(1, 4), AppExit(2, 6)) })
        Usage.screenShown()
        Usage.screenShown()
        Usage.onConnection(ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED))
        Usage.awaitIdle()
        assertEquals(mapOf("starts" to 1, "crashes" to 1, "anrs" to 1), counts(e))
        assertEquals(1, looks)
    }

    @Test
    fun `a car link that starts looks at the earlier exits when no screen did`() {
        val e = engine()
        e.countExits(java.time.Instant.now(), emptyList())
        Usage.use(e, exits = { listOf(AppExit(9, 5)) })
        Usage.onConnection(ConnectionSnapshot(link = CarLink.WIRELESS))
        Usage.awaitIdle()
        assertEquals(mapOf("native_crashes" to 1), counts(e))
    }

    @Test
    fun `link state changes count the session on the usage thread, with the time of each change`() {
        val e = engine()
        var ms = 0L
        Usage.use(e, clock = { ms })
        val linked = ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED)
        Usage.onConnection(linked)
        ms = 35_000
        Usage.onConnection(linked.copy(phase = ConnectionPhase.STREAMING))
        ms = 35_000 + 3 * 60_000L
        Usage.onConnection(ConnectionSnapshot(phase = ConnectionPhase.ERROR))
        Usage.awaitIdle()
        assertEquals(
            mapOf("sessions" to 1, "sessions_cable" to 1, "sessions_carbitlink" to 1, "to_stream_30_59" to 1, "minutes" to 3),
            counts(e),
        )
        assertEquals(setOf(Usage.THREAD), threads.toSet())
    }

    @Test
    fun `the end of a car session runs a tick`() {
        val e = engine()
        val jobs = Jobs()
        Usage.use(e, jobs = jobs, system = { UsageSamples.system })
        Usage.onConnection(ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.STREAMING))
        Usage.awaitIdle()
        assertTrue(jobs.calls.isEmpty())
        Usage.onConnection(ConnectionSnapshot())
        Usage.awaitIdle()
        assertEquals(listOf("schedule"), jobs.calls)
    }

    @Test
    fun `a tick reads the month facts only when active_month is due`() {
        val e = engine()
        var reads = 0
        Usage.use(e, jobs = Jobs(), system = { UsageSamples.system }, monthFacts = { reads++; UsageSamples.monthFacts })
        Usage.tick()
        Usage.tick()
        Usage.awaitIdle()
        assertEquals(1, reads)
        assertEquals(listOf(UsageTables.INSTALL, UsageTables.ACTIVE_MONTH), e.state.queue.map { it.name })
    }

    @Test
    fun `month facts that fail to read leave active_month for a later tick`() {
        val e = engine()
        Usage.use(e, jobs = Jobs(), system = { UsageSamples.system }, monthFacts = { throw IllegalStateException("no codec list") })
        Usage.tick()
        Usage.awaitIdle()
        assertEquals(listOf(UsageTables.INSTALL), e.state.queue.map { it.name })
        assertTrue(e.monthDue(java.time.Instant.now()))
    }

    /**
     * The rule of AgDR-0019: no usage work runs on a link, video or audio thread. Every counting point is called from
     * threads with the names of the app's link, video and audio threads; the engine, the exits and the month facts
     * note the thread that runs them.
     */
    @Test
    fun `no counting work runs on a link, video or audio thread`() {
        val e = engine()
        val jobs = Jobs()
        Usage.use(
            e, jobs = jobs, system = { UsageSamples.system },
            monthFacts = { threads += Thread.currentThread().name; UsageSamples.monthFacts },
            exits = { threads += Thread.currentThread().name; emptyList() },
            clock = { 0L },
            aaResolution = { w, h -> threads += Thread.currentThread().name; UsageFacts.aaResolution(w, h) },
        )
        val callers = listOf(
            "QDLink-reader", "QDLink-writer", "SocketTransport-read-5288", "AaSessionProbe", "AaSessionProbe-media",
            "AaSessionProbe-audio", "AaVideoDecoder", "CarVideoEncoder",
        )
        for (name in callers) {
            val t = Thread({
                Usage.screenShown()
                Usage.count(WeekCount.RECONNECTS)
                Usage.logsShared()
                Usage.aaNotResponding()
                Usage.linkStopped()
                Usage.updateInstalled()
                Usage.aaPicture(1280, 720)
                Usage.countsOn()
                Usage.onConnection(ConnectionSnapshot(link = CarLink.WIRELESS, phase = ConnectionPhase.STREAMING))
                Usage.onConnection(ConnectionSnapshot())
            }, name)
            t.start()
            t.join(5_000)
        }
        Usage.awaitIdle()
        assertEquals(setOf(Usage.THREAD), threads.toSet())
        assertEquals(callers.size, counts(e)["sessions"])
        assertEquals("720p", e.state.aaResolution)
        assertTrue(jobs.calls.isNotEmpty())
    }

    // ---- the tick and the job ----

    private class Jobs : UsageJobControl {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun schedule() { calls += "schedule" }
        override fun cancel() { calls += "cancel" }
    }

    private class Recorder(private val answer: Answer = Answer(200, "{}")) : Transport {
        val threads: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val sizes: MutableList<Int> = Collections.synchronizedList(mutableListOf())
        override fun post(body: ByteArray, headers: Map<String, String>): Answer {
            threads += Thread.currentThread().name
            sizes += org.json.JSONArray(String(body)).length()
            return answer
        }
    }

    private fun sender(t: Transport) = UsageSender(UsageSamples.APP_KEY, t)

    /** Runs the job and waits for its answer. */
    private fun runJob(stopped: () -> Boolean = { false }): Boolean {
        val result = ArrayBlockingQueue<Boolean>(1)
        Usage.runJob(stopped) { result.put(it) }
        return result.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("the job never finished")
    }

    @Test
    fun `a tick queues what is due and schedules the job`() {
        val e = engine()
        val jobs = Jobs()
        Usage.use(e, jobs = jobs, system = { UsageSamples.system })
        Usage.tick()
        Usage.awaitIdle()
        assertEquals(listOf(UsageTables.INSTALL), e.state.queue.map { it.name })
        assertEquals(listOf("schedule"), jobs.calls)
    }

    @Test
    fun `a tick with nothing to send cancels the job`() {
        val e = UsageEngine(UsageStore(File(folder.root, "usage.json"))) { false }
        val jobs = Jobs()
        Usage.use(e, jobs = jobs, system = { UsageSamples.system })
        Usage.tick()
        Usage.awaitIdle()
        assertTrue(e.state.queue.isEmpty())
        assertEquals(listOf("cancel"), jobs.calls)
    }

    @Test
    fun `forget also cancels the job`() {
        val jobs = Jobs()
        Usage.use(engine(), jobs = jobs)
        Usage.forget()
        Usage.awaitIdle()
        assertEquals(listOf("cancel"), jobs.calls)
    }

    @Test
    fun `the job sends the queue on the usage thread`() {
        val e = engine()
        repeat(30) { e.add(UsageSamples.crash(it)) }
        val t = Recorder()
        Usage.use(e, sender = sender(t))
        assertFalse(runJob())
        assertEquals(listOf(25, 5), t.sizes)
        assertEquals(setOf(Usage.THREAD), t.threads.toSet())
        assertTrue(e.state.queue.isEmpty())
    }

    @Test
    fun `the job sends nothing during a car session and asks to run again`() {
        val e = engine()
        e.add(UsageSamples.crash(1))
        val t = Recorder()
        Usage.use(e, sender = sender(t), sessionActive = { true })
        assertTrue(runJob())
        assertTrue(t.sizes.isEmpty())
        assertEquals(1, e.state.queue.size)
    }

    @Test
    fun `a job that the system stopped starts no request`() {
        val e = engine()
        e.add(UsageSamples.crash(1))
        val t = Recorder()
        Usage.use(e, sender = sender(t))
        assertTrue(runJob(stopped = { true }))
        assertTrue(t.sizes.isEmpty())
        assertEquals(1, e.state.queue.size)
    }

    @Test
    fun `after a stop no further request starts, and the rest waits for the retry`() {
        val e = engine()
        repeat(60) { e.add(UsageSamples.crash(it)) }
        val t = Recorder()
        Usage.use(e, sender = sender(t))
        // The system stops the job while the first request is in flight.
        assertTrue(runJob(stopped = { t.sizes.isNotEmpty() }))
        assertEquals(listOf(25), t.sizes)
        assertEquals(35, e.state.queue.size)
    }

    @Test
    fun `the job asks to run again when a request is kept`() {
        val e = engine()
        e.add(UsageSamples.crash(1))
        Usage.use(e, sender = sender(Recorder(Answer(503))))
        assertTrue(runJob())
        assertEquals(1, e.state.queue.size)
    }

    @Test
    fun `the job of a build without counts finishes at once`() {
        Usage.use(null)
        assertFalse(runJob())
    }
}
