package io.github.mohammedelsayedahmed.hopscreen.drive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the card "Speed and trip" shows now. The text form holds no value on purpose, so that no log line can get
 * the speed or the trip.
 */
internal data class DriveNow(
    /** False without the precise location permission: then the card has "–" and no trip. */
    val allowed: Boolean,
    /** Whole kilometres an hour, or null for "–". */
    val speedKmh: Int?,
    /** True while a trip runs. */
    val trip: Boolean,
    /** The way of this trip in metres, in steps of 100, so that the card is not drawn again each second for nothing. */
    val tripMetres: Int,
) {
    override fun toString() = "DriveNow"
}

/**
 * The one place that reads the GPS for the speed and the trip (#261, AgDR-0033). It reads only while a car link
 * runs and Home is on the car's screen, and it stops when the last link ends. The trip stays in memory for a link
 * that comes back soon. A later driving status (#79) can read [now] too.
 *
 * Nothing here writes a log line, a file or a setting. Any thread.
 */
internal class DriveReading(
    private val gps: Gps,
    /** Milliseconds since the phone started: a clock that never goes back. */
    private val nowMs: () -> Long,
    private val timer: Timer,
) {
    /** The phone's GPS. */
    interface Gps {
        /** True with the precise location permission. */
        fun allowed(): Boolean

        /** Starts one value a second. False when the phone refused. */
        fun start(onValue: (GpsValue) -> Unit): Boolean

        fun stop()
    }

    /** One later call at a time: a new [after] takes the place of the one before. */
    interface Timer {
        fun after(ms: Long, run: () -> Unit)

        fun cancel()
    }

    private val links = HashSet<Any>()
    private var homeShows = false
    private var reading = false
    private val speed = SpeedReading()
    private val trip = Trip()
    private val state = MutableStateFlow(DriveNow(allowed = false, speedKmh = null, trip = false, tripMetres = 0))

    val now: StateFlow<DriveNow> = state

    /** The time of this trip. The card asks for it each minute. */
    @Synchronized
    fun tripMs(): Long = trip.timeMs(nowMs())

    /** A car link with the new car screen started. [link] names it, because a new link can start before the old one ended. */
    @Synchronized
    fun linkStarted(link: Any) {
        if (!links.add(link)) return
        if (links.size == 1) trip.linkStarted(nowMs())
        follow()
    }

    @Synchronized
    fun linkEnded(link: Any) {
        if (!links.remove(link)) return
        if (links.isEmpty()) {
            trip.linkEnded(nowMs())
            homeShows = false
        }
        follow()
    }

    /** Whether the car's screen has Home, which shows the values. A screen without it needs no GPS. */
    @Synchronized
    fun homeOnScreen(shows: Boolean) {
        homeShows = shows
        follow()
    }

    private fun follow() {
        val wanted = links.isNotEmpty() && homeShows && gps.allowed()
        if (wanted && !reading) {
            reading = gps.start(::onValue)
        } else if (!wanted && reading) {
            reading = false
            gps.stop()
            timer.cancel()
            speed.forget()
        }
        publish()
    }

    @Synchronized
    private fun onValue(value: GpsValue) {
        // A value that was on its way when the reading stopped.
        if (!reading || !speed.take(value)) return
        trip.take(value, speed.metresPerSecond)
        // Without a next value, the speed must go to "–" by itself.
        timer.after(SpeedReading.STALE_MS + 1) { synchronized(this) { publish() } }
        publish()
    }

    private fun publish() {
        state.value = DriveNow(
            allowed = gps.allowed(),
            speedKmh = if (reading) speed.shown(nowMs()) else null,
            trip = links.isNotEmpty() && trip.startedAtMs != null,
            tripMetres = (trip.metres / 100).toInt() * 100,
        )
    }
}
