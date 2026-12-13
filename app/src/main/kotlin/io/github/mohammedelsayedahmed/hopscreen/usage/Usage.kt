package io.github.mohammedelsayedahmed.hopscreen.usage

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import java.io.File
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The anonymous usage counts of docs/agdr/AgDR-0019-usage-counts-aptabase.md, on the phone.
 *
 * Callers only hand work to the one `usage` thread. So no usage code runs on a link, video or audio thread, and a
 * failure in the counts never reaches the caller. Nothing is counted or queued until the user has closed the
 * first-start notice with the counts on (the setting `usage_counts`).
 *
 * This code sends nothing: the queue waits in `filesDir/usage.json` for the sender.
 */
object Usage {

    /** The name of the one thread that does all usage work. */
    const val THREAD = "usage"

    private const val FILE = "usage.json"

    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, THREAD).apply { isDaemon = true } }

    @Volatile
    private var engine: UsageEngine? = null

    /** Makes the counts ready. Before this call every other call does nothing. It reads no file. */
    fun init(context: Context) {
        if (engine != null) return
        val app = context.applicationContext
        engine = UsageEngine(UsageStore(File(app.filesDir, FILE))) { AppSettings.usageCounts(app) == true }
    }

    /** Adds [n] to [count] in this week's counts. */
    fun count(count: WeekCount, n: Int = 1) {
        val now = Instant.now()
        post { it.count(now, count, n) }
    }

    /** Queues [event] when [checked] lets it through. */
    internal fun add(event: UsageEvent) = post { it.add(event) }

    /**
     * Deletes the queue and the week counts, for the switch "off". The install day stays, so a later switch-on
     * counts no second install.
     */
    fun forget() = post { it.forget() }

    private fun post(work: (UsageEngine) -> Unit) {
        val e = engine ?: return
        executor.execute { runCatching { work(e) } }
    }

    /** Uses [engine] in place of the one [init] makes. Only for unit tests. */
    internal fun use(engine: UsageEngine?) {
        this.engine = engine
    }

    /** Waits until the `usage` thread has done the work handed to it so far. Only for unit tests. */
    internal fun awaitIdle() {
        executor.submit {}.get(5, TimeUnit.SECONDS)
    }
}
