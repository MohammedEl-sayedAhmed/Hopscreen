package io.github.mohammedelsayedahmed.hopscreen.usage

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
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
