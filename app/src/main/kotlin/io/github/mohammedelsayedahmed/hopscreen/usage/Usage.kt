package io.github.mohammedelsayedahmed.hopscreen.usage

import android.content.Context
import android.os.Build
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.car.CarCodes
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The anonymous usage counts of docs/agdr/AgDR-0019-usage-counts-aptabase.md, on the phone.
 *
 * Callers only hand work to the one `usage` thread. So no usage code runs on a link, video or audio thread, and a
 * failure in the counts never reaches the caller. The one exception is the crash handler: [crashed] runs on the
 * crashing thread, which can be a link, video or audio thread, because the process may end before another thread
 * runs. It only writes a small file. The counting points of the app call the functions below; the
 * session counts come from the changes of [ConnectionStateHolder] ([UsageSessions]). Nothing is counted or queued
 * until the user has closed the first-start notice with the counts on (the setting `usage_counts`).
 *
 * A tick runs 20 seconds after the app starts and when a car session ends. It queues what is due and schedules job
 * 3602, which sends the queue ([UsageJobs]).
 *
 * A crash leaves the props of its `crash` event in a small file ([crashed]); the next start queues the event.
 *
 * The facts of each car for `car_month` come from what the car says about itself ([carSaid], [carTable],
 * [carScreen]) and from the session changes. The phone keeps them by a hash of `CarCodes.key`, which never leaves the
 * phone. A session counts in the month in which the car said who it is, also when it ends in the next month.
 */
object Usage {

    /** The name of the one thread that does all usage work. */
    const val THREAD = "usage"

    private const val FILE = "usage.json"
    private const val CRASH_FILE = "usage-crash.json"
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
    private var crashFile: CrashFile? = null

    @Volatile
    private var system: () -> Map<String, Any> = { emptyMap() }

    @Volatile
    private var sessionActive: () -> Boolean = { isCarSessionActive(ConnectionStateHolder.snapshot) }

    /** The props of `active_month` without `month` and `install_age`. Read on the `usage` thread, only when due. */
    @Volatile
    private var monthFacts: (UsageState) -> Map<String, Any>? = { null }

    /** The app's earlier exits, for the crash and ANR counts. Read on the `usage` thread. */
    @Volatile
    private var exits: () -> List<AppExit> = { emptyList() }

    /** A clock that does not jump, for the time to the first picture and the minutes. */
    @Volatile
    private var clock: () -> Long = { SystemClock.elapsedRealtime() }

    /** The time of day, for the weeks and the months. */
    @Volatile
    private var wallClock: () -> Instant = { Instant.now() }

    /** The mapper of `aa_resolution`. Run on the `usage` thread. */
    @Volatile
    private var aaResolution: (Int, Int) -> String = UsageFacts::aaResolution

    // Used only on the `usage` thread.
    private var sessions = UsageSessions()
    private var carActive = false
    private var exitsChecked = false

    /** The key of the car that said who it is in this session, or null. */
    private var car: String? = null

    /** The month in which [car] said who it is. Later changes of this session go to that month's record. */
    private var carMonth: String? = null

    /** The first screen size of this session, or null. */
    private var carScreen: Pair<Int, Int>? = null

    private val screenCounted = AtomicBoolean(false)

    /**
     * True when this build has a key that it may send with ([UsageKey.sendKey]). Without one, the app counts nothing
     * and shows no notice and no switch.
     */
    val available: Boolean
        get() = engine != null

    /**
     * Makes the counts ready, queues the `crash` event of the last run on the `usage` thread, and plans the first
     * tick. Before this call every other call does nothing. A build without a key that it may send with stays off.
     * It reads no file on the calling thread.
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
        monthFacts = { state -> UsageFacts.monthFacts(UsageFacts.read(app, state.aaResolution)) }
        exits = { UsageFacts.readExits(app) }
        crashFile = CrashFile(File(app.filesDir, CRASH_FILE))
        engine = UsageEngine(UsageStore(File(app.filesDir, FILE))) { AppSettings.usageCounts(app) == true }
        watchSessions()
        queueLastCrash()
        executor.schedule({ runCatching { tickNow() } }, START_DELAY_S, TimeUnit.SECONDS)
    }

    /** Adds [n] to [count] in this week's counts. */
    fun count(count: WeekCount, n: Int = 1) {
        val now = wallClock()
        post { it.count(now, count, n) }
    }

    /**
     * An app screen opened for the first time in this process: counts `starts` once, and looks at the exits of the
     * earlier runs (crashes, ANRs). A process that only runs a job or a receiver counts no start.
     */
    fun screenShown() {
        if (!screenCounted.compareAndSet(false, true)) return
        val now = wallClock()
        post {
            it.count(now, WeekCount.STARTS)
            checkExits(it, now)
        }
    }

    /** "Send logs" opened the share sheet. */
    fun logsShared() = count(WeekCount.LOG_SHARES)

    /**
     * The car shows the "Android Auto isn't responding" page. The `usage` thread counts it at most once in each car
     * session, however many retry cycles the stall has.
     */
    fun aaNotResponding() {
        val now = wallClock()
        post { if (sessions.aaNotResponding()) it.count(now, WeekCount.AA_NOT_RESPONDING) }
    }

    /**
     * The user stopped the link (the stop action of the service), so the session is not a link failure. Call it
     * before the change that ends the link: the `usage` thread runs the work in the order it gets it.
     */
    fun linkStopped() = post { sessions.userStopped() }

    /**
     * The update that the app downloaded is now installed (github flavor). The daily job can find it, so it does not
     * mark a day of use.
     */
    fun updateInstalled() {
        val now = wallClock()
        post { it.count(now, WeekCount.UPDATE_INSTALLS, dayOfUse = false) }
    }

    /** An Android Auto session asks for a picture of [width] x [height]; `active_month` sends it as `aa_resolution`. */
    fun aaPicture(width: Int, height: Int) = post { it.noteAaResolution(aaResolution(width, height)) }

    /**
     * The user turned the counts on: "OK" on the first-start notice, or the switch in Settings. Looks at the exits
     * (the first allowed look counts nothing and keeps the time of the newest exit), then queues what is due.
     */
    fun countsOn() = post {
        checkExits(it, wallClock())
        tickNow()
    }

    /**
     * The app is about to die of [throwable] on [thread]. The crash handler calls it on the crashing thread. While the
     * counts are allowed, it writes the five props of the `crash` event to a small file, and the next start queues
     * the event ([queueLastCrash]). The props hold no exception message and no stack trace. It makes no request,
     * hands no work to another thread (the process may end first), and never throws.
     */
    fun crashed(thread: Thread, throwable: Throwable) {
        try {
            val e = engine ?: return
            val file = crashFile ?: return
            if (!e.isAllowed) return
            file.write(UsageCrash.props(throwable, thread.name, sessionActive()))
        } catch (t: Throwable) {
            // The process ends anyway, and the crash log keeps the trace.
        }
    }

    /**
     * Queues the `crash` event that the last run left ([crashed]), at most 3 in a week, and deletes its file. The
     * week's `crashes` count comes from the exit records, so this counts nothing.
     */
    internal fun queueLastCrash() = post { e ->
        val props = crashFile?.take() ?: return@post
        e.addCrash(wallClock(), props, system())
    }

    /** Queues [event] when [checked] lets it through. */
    internal fun add(event: UsageEvent) = post { it.add(event) }

    /**
     * The car said who it is ([codes] and [report]) in its info message. The link thread calls it before it hands the
     * codes to [io.github.mohammedelsayedahmed.hopscreen.car.CarIdentityFinder], so the `usage` thread gets it before
     * [carTable]. The `usage` thread keeps the car's facts for this month; the same car in the same session counts
     * one session.
     */
    fun carSaid(codes: CarCodes, report: CarReport) {
        val now = wallClock()
        post { carSaidNow(it, codes, report, now) }
    }

    /**
     * The QDLink app's car table has a row for the car [key]: [make] as `CarNames.makeOf` gives it, and the row's
     * [project]. They take the place of the values from Hopscreen's own list, except a row value that becomes
     * `other` or `none` ([UsageCars.fromTable]).
     */
    fun carTable(key: String, make: String?, project: String?) {
        val now = wallClock()
        post { e -> e.updateCar(now, key, monthOf(key, now)) { old -> old?.let { UsageCars.fromTable(it, make, project) } } }
    }

    /**
     * The car asked for a picture of [width] x [height]. Only the first size of a session counts, so the size from
     * QDLink `CAR_INFO`, as the car gives it, stays.
     */
    fun carScreen(width: Int, height: Int) {
        val now = wallClock()
        post { e -> carScreenNow(e, width, height, now) }
    }

    /**
     * Deletes the queue, the week counts and the car facts, and cancels the job, for the switch "off". The install
     * day stays, so a later switch-on counts no second install.
     */
    fun forget() = post {
        it.forget()
        jobs?.cancel()
    }

    /** Queues what is due, and schedules the job when the queue holds events. */
    internal fun tick() = post { tickNow() }

    private fun tickNow() {
        val e = engine ?: return
        val now = wallClock()
        // The month facts read the settings, Android Auto and the codec list, so only when active_month is due.
        val month = if (e.monthDue(now)) runCatching { monthFacts(e.state) }.getOrNull() else null
        e.tick(now, system(), month)
        if (e.state.queue.isEmpty()) jobs?.cancel() else jobs?.schedule()
    }

    /**
     * Counts the exits of the earlier runs, once in each process. A look while the counts are not allowed does not
     * count as done, so the look runs again when the counts are turned on ([countsOn]).
     */
    private fun checkExits(e: UsageEngine, now: Instant) {
        if (exitsChecked) return
        exitsChecked = e.countExits(now, exits())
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
            val again = runCatching { e.flush(paused) { batch -> s.send(batch, wallClock()) } }.getOrDefault(true)
            done(again)
        }
    }

    /**
     * Watches the link state. [ConnectionStateHolder] calls its listeners on the thread that changed the state, often
     * a link thread, so the listener only takes the time and hands the change to the `usage` thread.
     */
    private fun watchSessions() {
        val start = ConnectionStateHolder.snapshot
        executor.execute {
            sessions = UsageSessions(start)
            carActive = isCarSessionActive(start)
        }
        ConnectionStateHolder.addListener(::onConnection)
    }

    /** One change of the link state, as [ConnectionStateHolder] gives it. It only hands the work over. */
    internal fun onConnection(snapshot: ConnectionSnapshot) {
        val e = engine ?: return
        val atMs = clock()
        val now = wallClock()
        executor.execute { runCatching { connectionChanged(e, snapshot, atMs, now) } }
    }

    /**
     * Counts the change on the `usage` thread. A car link that starts also looks at the exits of the earlier runs,
     * and a tick runs when a car session ends, so the counts of the drive are queued and sent after it.
     */
    private fun connectionChanged(e: UsageEngine, snapshot: ConnectionSnapshot, atMs: Long, now: Instant) {
        val step = sessions.update(snapshot, atMs)
        if (step.linkStarted) {
            forgetCar()
            checkExits(e, now)
        }
        step.counts.forEach { (count, n) -> e.count(now, count, n) }
        car?.let { key ->
            val result = sessions.result
            e.updateCar(now, key, monthOf(key, now)) { old -> old?.let { UsageCars.withResult(it, result) } }
        }
        if (sessions.link == CarLink.NONE) forgetCar()
        val active = isCarSessionActive(snapshot)
        if (carActive && !active) tickNow()
        carActive = active
    }

    /** Keeps the facts of the car of this session. A car that speaks outside a session is not counted. */
    private fun carSaidNow(e: UsageEngine, codes: CarCodes, report: CarReport, now: Instant) {
        val link = sessions.link
        if (link == CarLink.NONE) return
        val key = codes.key
        val again = car == key
        val month = monthOf(key, now)
        car = key
        carMonth = month
        if (carScreen == null && report.width > 0 && report.height > 0) carScreen = report.width to report.height
        val facts = UsageCars.facts(codes, report)
        val result = sessions.result
        val screen = carScreen
        e.updateCar(now, key, month) { old -> UsageCars.said(old, facts, again, link, result, screen) }
    }

    private fun carScreenNow(e: UsageEngine, width: Int, height: Int, now: Instant) {
        if (carScreen != null || width <= 0 || height <= 0 || sessions.link == CarLink.NONE) return
        val size = width to height
        carScreen = size
        car?.let { key -> e.updateCar(now, key, monthOf(key, now)) { old -> old?.let { UsageCars.withScreen(it, size) } } }
    }

    /**
     * The month of the record of car [key]: the month in which it said who it is in this session, else the month of
     * [now]. So a session across the end of a month changes only the record of the month in which it started.
     */
    private fun monthOf(key: String, now: Instant): String =
        carMonth?.takeIf { key == car } ?: UsageCalendar.month(now)

    /** The session has no car now. */
    private fun forgetCar() {
        car = null
        carMonth = null
        carScreen = null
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
        monthFacts: (UsageState) -> Map<String, Any>? = { null },
        exits: () -> List<AppExit> = { emptyList() },
        clock: () -> Long = { 0L },
        wallClock: () -> Instant = { Instant.now() },
        aaResolution: (Int, Int) -> String = UsageFacts::aaResolution,
        crashFile: CrashFile? = null,
    ) {
        awaitIdle()
        this.engine = engine
        this.sender = sender
        this.jobs = jobs
        this.system = system
        this.sessionActive = sessionActive
        this.monthFacts = monthFacts
        this.exits = exits
        this.clock = clock
        this.wallClock = wallClock
        this.aaResolution = aaResolution
        this.crashFile = crashFile
        executor.submit {
            sessions = UsageSessions()
            carActive = false
            exitsChecked = false
            forgetCar()
        }.get(5, TimeUnit.SECONDS)
        screenCounted.set(false)
    }

    /** Waits until the `usage` thread has done the work handed to it so far. Only for unit tests. */
    internal fun awaitIdle() {
        executor.submit {}.get(5, TimeUnit.SECONDS)
    }
}
