package io.github.mohammedelsayedahmed.hopscreen.update

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckGateTest {

    @Test
    fun `a check runs when none runs`() {
        val gate = CheckGate()
        var ran = false
        assertTrue(gate.runIfFree { ran = true })
        assertTrue(ran)
    }

    @Test
    fun `a background check is skipped while another one runs`() {
        val gate = CheckGate()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = Thread { gate.runIfFree { started.countDown(); release.await(5, TimeUnit.SECONDS) } }
        first.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))

        var ran = false
        assertFalse(gate.runIfFree { ran = true })
        assertFalse(ran)

        release.countDown()
        first.join(5000)
        assertTrue(gate.runIfFree { ran = true })
        assertTrue(ran)
    }

    @Test
    fun `a manual check waits for the running one and then runs`() {
        val gate = CheckGate()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val order = java.util.Collections.synchronizedList(mutableListOf<String>())
        val first = Thread { gate.runIfFree { started.countDown(); release.await(5, TimeUnit.SECONDS); order += "first" } }
        first.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))

        val waiting = CountDownLatch(1)
        val second = Thread { waiting.countDown(); gate.runWhenFree { order += "second" } }
        second.start()
        assertTrue(waiting.await(5, TimeUnit.SECONDS))
        // Wait until the second thread is blocked on the gate, then check that it has not run.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (second.state != Thread.State.WAITING && second.state != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(second.state == Thread.State.WAITING || second.state == Thread.State.TIMED_WAITING)
        assertEquals(emptyList<String>(), order.toList())

        release.countDown()
        first.join(5000)
        second.join(5000)
        assertEquals(listOf("first", "second"), order.toList())
    }

    @Test
    fun `a gate is released when a check throws, also for another thread`() {
        val gate = CheckGate()
        runCatching { gate.runIfFree { error("boom") } }
        runCatching { gate.runWhenFree<Unit> { error("boom") } }
        // Another thread: the same thread could lock again even if the gate leaked.
        val ran = AtomicBoolean(false)
        val other = Thread { gate.runIfFree { ran.set(true) } }
        other.start()
        other.join(5000)
        assertTrue(ran.get())
    }

    @Test
    fun `many starts at once run one check at a time`() {
        val gate = CheckGate()
        val inside = AtomicInteger(0)
        val most = AtomicInteger(0)
        val ready = CountDownLatch(1)
        val threads = (1..8).map {
            Thread {
                ready.await()
                gate.runIfFree {
                    most.accumulateAndGet(inside.incrementAndGet(), ::maxOf)
                    Thread.sleep(20)
                    inside.decrementAndGet()
                }
            }.also { it.start() }
        }
        ready.countDown()
        threads.forEach { it.join(5000) }
        assertEquals(1, most.get())
    }
}
