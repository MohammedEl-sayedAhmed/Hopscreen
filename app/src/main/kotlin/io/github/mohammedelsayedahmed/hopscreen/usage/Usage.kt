package io.github.mohammedelsayedahmed.hopscreen.usage

import android.content.Context
import android.os.Build
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.connection.isCarSessionActive
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import java.io.File
import java.net.URL
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The anonymous usage counts of docs/agdr/AgDR-0019-usage-counts-aptabase.md, on the phone.
 *
 * Callers only hand work to the one `usage` thread. So no usage code runs on a link, video or audio thread, and a
 * failure in the counts never reaches the caller. Nothing is counted or queued until the user has closed the
 * first-start notice with the counts on (the setting `usage_counts`).
 *
 * A tick runs 20 seconds after the app starts and when a car session ends. It queues what is due and schedules job
 * 3602, which sends the queue ([UsageJobs]).
 */
object Usage {

    /** The name of the one thread that does all usage work. */
    const val THREAD = "usage"

    private const val FILE = "usage.json"
    private const val START_DELAY_S = 20L

    private val executor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, THREAD).apply { isDaemon = true } }

    @Volatile
    private var engine: UsageEngine? = null

    @Volatile
    private var sender: UsageSender? = null

    @Volatile
    private var jobs: UsageJobControl? = null

    @Volatile
    private var system: () -> Map<String, Any> = { emptyMap() }

    @Volatile
    private var sessionActive: () -> Boolean = { isCarSessionActive(ConnectionStateHolder.snapshot) }

    /**
     * True when this build has a key that it may send with ([UsageKey.sendKey]). Without one, the app counts nothing
     * and shows no notice and no switch.
     */
    val available: Boolean
        get() = engine != null

    /**
     * Makes the counts ready, and plans the first tick. Before this call every other call does nothing. A build
     * without a key that it may send with stays off. It reads no file.
     */
    @Synchronized
    fun init(context: Context) {
        if (engine != null) return
        val key = UsageKey.sendKey(BuildConfig.DEBUG, BuildConfig.USAGE_KEY, BuildConfig.USAGE_TEST_KEY) ?: return
        val app = context.applicationContext
        val log = DiagnosticLogger(app, "usage")
        system = {
            systemProps(Build.VERSION.RELEASE, Locale.getDefault(), BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, BuildConfig.DEBUG)
        }
        sender = UsageSender(key, HttpTransport(URL(UsageWire.URL)), log = log::log)
        jobs = UsageJobs(app)
        engine = UsageEngine(UsageStore(File(app.filesDir, FILE))) { AppSettings.usageCounts(app) == true }
        watchSessions()
        executor.schedule({ runCatching { tickNow() } }, START_DELAY_S, TimeUnit.SECONDS)
    }

    /** Adds [n] to [count] in this week's counts. */
    fun count(count: WeekCount, n: Int = 1) {
        val now = Instant.now()
        post { it.count(now, count, n) }
    }

    /** Queues [event] when [checked] lets it through. */
    internal fun add(event: UsageEvent) = post { it.add(event) }

    /**
     * Deletes the queue and the week counts, and cancels the job, for the switch "off". The install day stays, so a
     * later switch-on counts no second install.
     */
    fun forget() = post {
        it.forget()
        jobs?.cancel()
    }

    /** Queues what is due, and schedules the job when the queue holds events. */
    internal fun tick() = post { tickNow() }

    private fun tickNow() {
        val e = engine ?: return
        // The active_month props come with #167. Until then the tick queues no active_month.
        e.tick(Instant.now(), system(), monthProps = null)
        if (e.state.queue.isEmpty()) jobs?.cancel() else jobs?.schedule()
    }

    /**
     * The work of job 3602: sends the queue on the `usage` thread. [done] gets true when the job must run again later:
     * a car session runs, the system stopped the job ([stopped]), or a request got no answer, 408, 429 or 5xx. A
     * request in flight when the job stops still ends, and no further request starts.
     */
    internal fun runJob(stopped: () -> Boolean = { false }, done: (Boolean) -> Unit) {
        val e = engine
        val s = sender
        if (e == null || s == null) {
            done(false)
            return
        }
        executor.execute {
            val paused = { stopped() || sessionActive() }
            val again = runCatching { e.flush(paused) { batch -> s.send(batch, Instant.now()) } }.getOrDefault(true)
            done(again)
        }
    }

    /** A tick when a car session ends, so the counts of the drive are queued and sent after it. */
    private fun watchSessions() {
        var active = sessionActive()
        ConnectionStateHolder.addListener { snapshot ->
            val now = isCarSessionActive(snapshot)
            if (active && !now) tick()
            active = now
        }
    }

    private fun post(work: (UsageEngine) -> Unit) {
        val e = engine ?: return
        executor.execute { runCatching { work(e) } }
    }

    /** Uses these parts in place of the ones [init] makes. Only for unit tests. */
    internal fun use(
        engine: UsageEngine?,
        sender: UsageSender? = null,
        jobs: UsageJobControl? = null,
        system: () -> Map<String, Any> = { emptyMap() },
        sessionActive: () -> Boolean = { false },
    ) {
        this.engine = engine
        this.sender = sender
        this.jobs = jobs
        this.system = system
        this.sessionActive = sessionActive
    }

    /** Waits until the `usage` thread has done the work handed to it so far. Only for unit tests. */
    internal fun awaitIdle() {
        executor.submit {}.get(5, TimeUnit.SECONDS)
    }
}
