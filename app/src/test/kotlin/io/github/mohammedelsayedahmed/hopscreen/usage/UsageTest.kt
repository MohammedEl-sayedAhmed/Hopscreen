package io.github.mohammedelsayedahmed.hopscreen.usage

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.Collections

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
        Usage.use(null)
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(folder.root)
        Usage.init(context)
        // The mocked context has no preferences, so the read of the switch throws on the usage thread. Nothing
        // reaches this thread, and nothing is counted.
        Usage.count(WeekCount.STARTS)
        Usage.awaitIdle()
        assertFalse(File(folder.root, "usage.json").exists())
    }
}
