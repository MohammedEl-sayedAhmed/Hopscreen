package io.github.mohammedelsayedahmed.hopscreen.update

import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How long the daily job may run (#188). Android can suspend the whole app while the job runs. If it asks the job to stop
 * then, the app cannot answer, and Android records an ANR. So the job must be short: the slowest good check in our
 * logs took 4.7 s. The check at app start has no such limit, so a check that is cut here is made there or on the next day.
 */
internal const val JOB_LIMIT_MS = 5_000L

/** Lets another thread stop a check: it closes the connection that the check waits on. */
internal class CheckStop {
    private var close: (() -> Unit)? = null
    private var stopped = false

    /** Runs [block], and [close] if [stop] comes meanwhile. After a stop it throws and runs nothing. */
    fun <T> closing(close: () -> Unit, block: () -> T): T {
        synchronized(this) {
            if (stopped) throw InterruptedIOException("the check was stopped")
            this.close = close
        }
        try {
            return block()
        } finally {
            synchronized(this) { this.close = null }
        }
    }

    /** Blocks while the connection closes, so call it off the main thread. */
    fun stop() {
        val running = synchronized(this) {
            stopped = true
            close
        }
        runCatching { running?.invoke() }
    }
}

/**
 * One run of the daily job. It ends once: the check is done, the system stops the job, or [limitMs] passes. The first end
 * wins and is logged. [finish] tells the system that the job is over: at most once, and never after [stoppedBySystem].
 */
internal class JobRun(
    private val log: (String) -> Unit,
    private val limitMs: Long = JOB_LIMIT_MS,
    private val finish: () -> Unit,
) {
    private val startNanos = System.nanoTime()
    private val over = AtomicBoolean(false)
    private val ended = CountDownLatch(1)

    /** Runs [check] on its own thread. A second thread waits for the end, and stops a check that still runs then. */
    fun start(check: (CheckStop) -> Unit) {
        val stop = CheckStop()
        Thread({
            try {
                check(stop)
            } catch (e: Throwable) {
                log("daily update job failed: ${logReason(e)}")
            } finally {
                if (end("done")) finish()
            }
        }, "UpdateJob").start()
        Thread({
            if (!ended.await(limitMs, TimeUnit.MILLISECONDS) && end("cut")) finish()
            stop.stop()
        }, "UpdateJob-limit").apply { isDaemon = true }.start()
    }

    /** For `onStopJob`, on the main thread: it only marks the end. The waiting thread closes the connection. */
    fun stoppedBySystem(reason: Int?) {
        end("stopped by the system" + (reason?.let { " (stop reason $it)" } ?: ""))
    }

    private fun end(how: String): Boolean {
        if (!over.compareAndSet(false, true)) return false
        log("daily update job ended: $how after ${(System.nanoTime() - startNanos) / 1_000_000} ms")
        ended.countDown()
        return true
    }
}
