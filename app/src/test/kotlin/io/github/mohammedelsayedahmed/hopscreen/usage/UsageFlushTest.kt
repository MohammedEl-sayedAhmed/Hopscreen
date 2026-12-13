package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UsageFlushTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private var allowed = true
    private val file get() = File(folder.root, "usage.json")

    private fun engine(events: Int) = UsageEngine(UsageStore(file)) { allowed }.also { e ->
        repeat(events) { e.add(UsageSamples.crash(it)) }
    }

    private fun lines(e: UsageEngine) = e.state.queue.map { it.props["line"] }

    @Test
    fun `sent and dropped batches leave the queue, also in the file`() {
        val e = engine(30)
        val outcomes = ArrayDeque(listOf(Outcome.DROPPED, Outcome.SENT))
        assertFalse(e.flush { outcomes.removeFirst() })
        assertTrue(e.state.queue.isEmpty())
        assertTrue(UsageStore(file).read().queue.isEmpty())
    }

    @Test
    fun `a kept batch stops the run and stays, with the rest behind it`() {
        val e = engine(60)
        val sizes = mutableListOf<Int>()
        val outcomes = ArrayDeque(listOf(Outcome.SENT, Outcome.KEPT))
        assertTrue(e.flush { sizes += it.size; outcomes.removeFirst() })
        assertEquals(listOf(25, 25), sizes)
        assertEquals((25 until 60).toList(), lines(e))
        assertEquals((25 until 60).toList(), UsageStore(file).read().queue.map { it.props["line"] })
    }

    @Test
    fun `nothing is sent during a car session, and the run asks to come back`() {
        val e = engine(3)
        var requests = 0
        assertTrue(e.flush(paused = { true }) { requests++; Outcome.SENT })
        assertEquals(0, requests)
        assertEquals(listOf(0, 1, 2), lines(e))
    }

    @Test
    fun `the switch turned off during a send stops the next batch and deletes the queue`() {
        val e = engine(60)
        var requests = 0
        assertFalse(e.flush { requests++; allowed = false; Outcome.SENT })
        assertEquals(1, requests)
        assertTrue(e.state.queue.isEmpty())
        assertTrue(UsageStore(file).read().queue.isEmpty())
    }

    @Test
    fun `a session that starts between two requests stops the rest`() {
        val e = engine(30)
        var requests = 0
        assertTrue(e.flush(paused = { requests > 0 }) { requests++; Outcome.SENT })
        assertEquals(1, requests)
        assertEquals((25 until 30).toList(), lines(e))
    }

    @Test
    fun `an empty queue makes no request`() {
        val e = engine(0)
        assertFalse(e.flush { throw AssertionError("no request") })
    }

    @Test
    fun `when the counts are off the queue is forgotten and nothing is sent`() {
        val e = engine(5)
        allowed = false
        assertFalse(e.flush { throw AssertionError("no request") })
        assertTrue(e.state.queue.isEmpty())
        assertTrue(UsageStore(file).read().queue.isEmpty())
    }
}
