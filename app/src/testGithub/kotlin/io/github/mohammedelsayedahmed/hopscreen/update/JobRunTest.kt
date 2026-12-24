package io.github.mohammedelsayedahmed.hopscreen.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class JobRunTest {

    private val lines = Collections.synchronizedList(ArrayList<String>())
    private val finished = AtomicInteger()

    private fun job(limitMs: Long = 60_000) = JobRun({ lines += it }, limitMs) { finished.incrementAndGet() }

    /** A check that waits on a connection, as one with a network that hangs does. */
    private inner class HangingCheck {
        val waits = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val over = CountDownLatch(1)
        @Volatile var closedOn: Thread? = null
        @Volatile var beforeClose: () -> Unit = {}

        fun run(stop: CheckStop) {
            try {
                stop.closing({ beforeClose(); closedOn = Thread.currentThread(); closed.countDown() }) {
                    waits.countDown()
                    assertTrue(closed.await(5, TimeUnit.SECONDS))
                    throw IOException("closed")
                }
            } finally {
                over.countDown()
            }
        }
    }

    private fun await(latch: CountDownLatch) = assertTrue(latch.await(5, TimeUnit.SECONDS))

    private fun awaitLines(n: Int) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (lines.size < n && System.nanoTime() < deadline) Thread.sleep(5)
    }

    /** The end lines, without their time. */
    private fun ends() = lines.toList().filter { "ended:" in it }.map { it.replace(Regex("\\d+ ms"), "N ms") }

    @Test
    fun `a check that ends by itself finishes the job once`() {
        val done = CountDownLatch(1)
        val run = JobRun({ lines += it }, 60_000) { finished.incrementAndGet(); done.countDown() }
        run.start { }
        await(done)
        run.stoppedBySystem(3)
        assertEquals(1, finished.get())
        assertEquals(listOf("daily update job ended: done after N ms"), ends())
    }

    @Test
    fun `a check that throws is logged and finishes the job once`() {
        val done = CountDownLatch(1)
        JobRun({ lines += it }, 60_000) { finished.incrementAndGet(); done.countDown() }.start { error("made up") }
        await(done)
        assertEquals("daily update job failed: IllegalStateException: made up", lines.first())
        assertEquals(1, finished.get())
    }

    @Test
    fun `a stop by the system does not wait for the close, which runs on another thread, and does not finish the job`() {
        val check = HangingCheck()
        val stopReturned = CountDownLatch(1)
        var returnedFirst = false
        // The close hangs until the stop call has returned. A stop call that waits for the close gives false here.
        check.beforeClose = { returnedFirst = stopReturned.await(2, TimeUnit.SECONDS) }
        val run = job()
        run.start(check::run)
        await(check.waits)
        run.stoppedBySystem(7)
        run.stoppedBySystem(7)
        stopReturned.countDown()
        await(check.over)
        awaitLines(2) // the check's own failure line, after the end line
        assertTrue("the stop call waited for the close", returnedFirst)
        assertFalse(check.closedOn === Thread.currentThread())
        assertEquals(0, finished.get())
        assertEquals(listOf("daily update job ended: stopped by the system (stop reason 7) after N ms"), ends())
    }

    @Test
    fun `a check that still runs at the limit is cut and finishes the job once`() {
        val check = HangingCheck()
        val run = job(limitMs = 50)
        run.start(check::run)
        await(check.over)
        awaitLines(2)
        run.stoppedBySystem(null)
        assertEquals(1, finished.get())
        assertEquals(listOf("daily update job ended: cut after N ms"), ends())
    }

    @Test
    fun `a stopped check opens no new connection`() {
        val stop = CheckStop()
        stop.stop()
        var ran = false
        assertThrows(IOException::class.java) { stop.closing({}) { ran = true } }
        assertFalse(ran)
    }

    @Test
    fun `a stop after the connection ended closes nothing`() {
        val stop = CheckStop()
        var closed = false
        assertEquals("answer", stop.closing({ closed = true }) { "answer" })
        stop.stop()
        assertFalse(closed)
    }
}
