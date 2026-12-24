package io.github.mohammedelsayedahmed.hopscreen.update

import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How long the daily job may run (#188). The logs of two ANRs point to a phone that suspends the whole app while the job
 * runs: the app then cannot answer when Android stops the job. So the job must be short. The slowest good check in our
 * logs took 4.7 s. A check that needs more than the limit is cut, and made again at the next app start or on the next day.
 *
 * An app start that has just scheduled the job leaves its check to the job, so the limit holds for that check too. An
 * app start that runs its own check has no such limit (see [UpdateChecker.checkIfDue]).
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
 * wins and is logged. [finish] tells the system that the job is over: at most once, and not when [stoppedBySystem] came
 * first. If the check or the limit ends the run just before the stop, [finish] can run a moment after the stop. Android
 * ignores that late call.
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
