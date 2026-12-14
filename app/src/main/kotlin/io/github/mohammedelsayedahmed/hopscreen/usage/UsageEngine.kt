package io.github.mohammedelsayedahmed.hopscreen.usage

import java.io.IOException
import java.time.Instant

/**
 * The usage counts on the phone, without Android: counting, the queue, what is due at a tick, and forgetting.
 * [Usage] runs every call on its one `usage` thread, so this class needs no lock. A unit test calls it directly.
 *
 * Nothing is counted or queued while [allowed] is false: before the first-start notice (`usage_counts` unset) and
 * after the user turned the counts off.
 */
internal class UsageEngine(private val store: UsageStore, private val allowed: () -> Boolean) {

    private var loaded: UsageState? = null

    /** What the phone keeps now. The first use reads `usage.json`. */
    val state: UsageState
        get() = loaded ?: store.read().also { loaded = it }

    /** Keeps [next]. When the file cannot be written, the state stays in memory until the next change. */
    private fun save(next: UsageState) {
        loaded = next
        try {
            store.write(next)
        } catch (e: IOException) {
            // Written again with the next change.
        }
    }

    /**
     * Adds [n] to [count] in the week of [now]. It also marks the day of [now] as a day of use, unless [dayOfUse] is
     * false (a count that a background job can make, with no use of the app).
     */
    fun count(now: Instant, count: WeekCount, n: Int = 1, dayOfUse: Boolean = true) {
        if (n <= 0 || !allowed()) return
        val s = state
        val key = UsageCalendar.week(now)
        val week = s.weeks[key] ?: WeekCounts()
        val sum = ((week.counts[count.prop] ?: 0).toLong() + n).coerceAtMost(count.max.toLong()).toInt()
        val days = if (dayOfUse) week.days or UsageCalendar.dayBit(now) else week.days
        val next = WeekCounts(days, week.counts + (count.prop to sum))
        save(s.copy(weeks = s.weeks + (key to next)))
    }

    /** Queues [event] when [checked] lets it through, such as a `crash` event. The oldest event goes first. */
    fun add(event: UsageEvent) {
        if (!allowed()) return
        val ok = checked(event) ?: return
        val s = state
        save(s.copy(queue = (s.queue + ok).takeLast(UsageTables.MAX_QUEUE)))
    }

    /** True when the counts are allowed now. The crash handler reads it on the crashing thread. */
    val isAllowed: Boolean
        get() = allowed()

    /**
     * Queues the `crash` event of an earlier run with [props] and [system], when [checked] lets it through. At most
     * [UsageTables.MAX_CRASHES] `crash` events enter the queue in the ISO week of [now]; a later one is dropped.
     * Returns true when the event was queued.
     */
    fun addCrash(now: Instant, props: Map<String, Any>, system: Map<String, Any>): Boolean {
        if (!allowed()) return false
        val s = state
        val week = UsageCalendar.week(now)
        val queued = if (s.crashWeek == week) s.crashEvents else 0
        if (queued >= UsageTables.MAX_CRASHES) return false
        val ok = checked(UsageEvent(UsageTables.CRASH, props, system)) ?: return false
        save(
            s.copy(
                queue = (s.queue + ok).takeLast(UsageTables.MAX_QUEUE),
                crashWeek = week,
                crashEvents = queued + 1,
            ),
        )
        return true
    }

    /**
     * Queues what is due at [now], and returns how many events it queued:
     * - `install`, the first time the counts are allowed on this phone;
     * - `active_month`, the first time in a calendar month, when [monthProps] gives its props (without `month` and
     *   `install_age`, which come from here);
     * - a `week_summary` for each week before this one that has counts. The week's counts go with it.
     * - the `car_month` events of each month before this one that has cars ([UsageCars.events]). The month's car
     *   facts go with them, and [UsageState.carsQueued] marks the month as done, so no later change goes into it.
     *
     * Each event gets [system] as its `systemProps`, and goes through [checked]. When the counts are not allowed,
     * the tick forgets what the phone kept (the user turned them off meanwhile) and queues nothing.
     */
    fun tick(now: Instant, system: Map<String, Any>, monthProps: Map<String, Any>?): Int {
        if (!allowed()) {
            forget()
            return 0
        }
        val s = state
        val made = ArrayList<UsageEvent>()
        val install = s.install ?: UsageCalendar.day(now)
        if (s.install == null) made += UsageEvent(UsageTables.INSTALL, emptyMap(), system)

        val month = UsageCalendar.month(now)
        var monthCounted = s.month
        if (s.month != month && monthProps != null) {
            val props = monthProps + mapOf("month" to month, "install_age" to UsageCalendar.installAge(install, month))
            made += UsageEvent(UsageTables.ACTIVE_MONTH, props, system)
            monthCounted = month
        }

        val thisWeek = UsageCalendar.week(now)
        val ended = s.weeks.keys.filter { it < thisWeek }.sorted()
        for (week in ended) {
            val w = s.weeks.getValue(week)
            if (w.hasCounts()) {
                made += UsageEvent(UsageTables.WEEK_SUMMARY, UsageTables.weekSummary(week, w.days, w.counts), system)
            }
        }

        val endedMonths = s.cars.keys.filter { it < month }.sorted()
        for (m in endedMonths) made += UsageCars.events(m, s.cars.getValue(m), system)

        val queued = made.mapNotNull(::checked)
        if (s.install == install && s.month == monthCounted && ended.isEmpty() && endedMonths.isEmpty()) return 0
        save(
            s.copy(
                install = install,
                month = monthCounted,
                weeks = s.weeks - ended.toSet(),
                cars = s.cars - endedMonths.toSet(),
                carsQueued = listOfNotNull(s.carsQueued, endedMonths.lastOrNull()).maxOrNull(),
                queue = (s.queue + queued).takeLast(UsageTables.MAX_QUEUE),
            ),
        )
        return queued.size
    }

    /**
     * True when `active_month` is due at [now]: the counts are allowed, and no `active_month` was queued in this
     * calendar month.
     */
    fun monthDue(now: Instant): Boolean = allowed() && state.month != UsageCalendar.month(now)

    /**
     * Counts the crashes, ANRs and native crashes in [exits] that are newer than the last look, in the week of [now],
     * and keeps the time of the newest one. Returns true when the counts were allowed, so the look is done.
     *
     * The first allowed look only keeps that time. [Usage] makes it when the counts are turned on, so the exits from
     * before that moment are not counted, and an exit after it is counted at the next look. While the counts are not
     * allowed, nothing is counted, and the time moves on only when it was kept before (so `usage.json` is not written
     * before the notice).
     */
    fun countExits(now: Instant, exits: List<AppExit>): Boolean {
        val s = state
        val seen = s.exitsSeen
        if (!allowed()) {
            val newest = exits.maxOfOrNull { it.time } ?: return false
            if (seen != null && newest > seen) save(s.copy(exitsSeen = newest))
            return false
        }
        val newest = maxOf(exits.maxOfOrNull { it.time } ?: 0L, seen ?: 0L)
        if (seen != null) {
            exits.filter { it.time > seen }.mapNotNull { UsageFacts.exitCount(it.reason) }
                .groupingBy { it }.eachCount()
                .forEach { (c, n) -> count(now, c, n) }
        }
        val after = state
        if (after.exitsSeen != newest) save(after.copy(exitsSeen = newest))
        return true
    }

    /**
     * Changes the facts of the car [key] (a `CarCodes.key`) in [month], the month of [now] unless the caller gives
     * one, with [change]. [change] gets the facts kept so far (null for a car that is new in the month) and gives the
     * new facts, or null for no change. The phone keeps the car by [UsageCars.storedKey] of [key]. Nothing is kept
     * while the counts are not allowed, no new car after [UsageCars.MAX_KEPT] in one month, and nothing in a month
     * whose `car_month` events are already queued ([UsageState.carsQueued]).
     */
    fun updateCar(
        now: Instant,
        key: String,
        month: String = UsageCalendar.month(now),
        change: (CarMonth?) -> CarMonth?,
    ) {
        if (!allowed()) return
        val s = state
        // A month that a tick queued is done: a change now would send the car a second time, or change a sent event.
        if (s.carsQueued != null && month <= s.carsQueued) return
        val stored = UsageCars.storedKey(key)
        val cars = s.cars[month].orEmpty()
        val old = cars[stored]
        if (old == null && cars.size >= UsageCars.MAX_KEPT) return
        val next = change(old) ?: return
        if (next == old) return
        save(s.copy(cars = s.cars + (month to (cars + (stored to next)))))
    }

    /** Keeps [value] as the `aa_resolution` of the last Android Auto session, when it is a value of the table. */
    fun noteAaResolution(value: String) {
        if (!allowed() || value !in UsageFacts.AA_RESOLUTIONS) return
        val s = state
        if (s.aaResolution != value) save(s.copy(aaResolution = value))
    }

    /**
     * Sends the queue with [send], [UsageWire.BATCH] events to a request, the oldest first. A sent or dropped batch
     * leaves the queue. Returns true when the events left must wait for a later run: a request was [Outcome.KEPT], or
     * [paused] was true before a request (a car session runs). When the counts are not allowed, it forgets the queue
     * and sends nothing.
     */
    fun flush(paused: () -> Boolean = { false }, send: (List<UsageEvent>) -> Outcome): Boolean {
        while (true) {
            // Checked before each batch: the switch can go off during a send. Then the next batch does not go,
            // and the queue is deleted.
            if (!allowed()) {
                forget()
                return false
            }
            val batch = state.queue.take(UsageWire.BATCH)
            if (batch.isEmpty()) return false
            if (paused() || send(batch) == Outcome.KEPT) return true
            // Nothing else runs on this thread meanwhile, so the batch is still the head of the queue.
            val s = state
            save(s.copy(queue = s.queue.drop(batch.size)))
        }
    }

    /**
     * Deletes the queue, the week counts and the car facts. The install day, the month and [UsageState.carsQueued]
     * stay, so a later switch-on counts no second install and no second `active_month` in the same month.
     */
    fun forget() {
        val s = state
        if (s.weeks.isEmpty() && s.queue.isEmpty() && s.cars.isEmpty()) return
        save(s.copy(weeks = emptyMap(), queue = emptyList(), cars = emptyMap()))
    }
}
