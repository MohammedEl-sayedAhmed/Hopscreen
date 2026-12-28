package io.github.mohammedelsayedahmed.hopscreen.drive

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The trip on Home (#261, AgDR-0033): the way and the time from the connection to the car. It lives in memory
 * only, so it is gone when Android ends the app. No Android code. Use on one thread.
 *
 * All times are milliseconds since the phone started. They never go back, also when the phone's clock is set.
 */
internal class Trip {
    private class Counted(val atMs: Long, val latitude: Double, val longitude: Double, val accuracy: Float, val speed: Float)

    /** The start of this trip, or null before the first link. */
    var startedAtMs: Long? = null
        private set

    /** The end of the last link. Null while a link runs, and before the first one. */
    private var endedAtMs: Long? = null
    private var last: Counted? = null

    var metres = 0.0
        private set

    /** A car link started. After a break of less than [BREAK_MS], such as a stop for fuel, the trip goes on. */
    fun linkStarted(nowMs: Long) {
        val ended = endedAtMs
        if (startedAtMs == null || (ended != null && nowMs - ended >= BREAK_MS)) {
            startedAtMs = nowMs
            metres = 0.0
            last = null
        }
        endedAtMs = null
    }

    fun linkEnded(nowMs: Long) {
        if (startedAtMs != null && endedAtMs == null) endedAtMs = nowMs
    }

    /** The time since the start of the trip, stops and short breaks with it. */
    fun timeMs(nowMs: Long): Long = startedAtMs?.let { max(0L, nowMs - it) } ?: 0L

    /**
     * Adds the way to [value], which [SpeedReading] counted. [metresPerSecond] is its speed, 0 while the car stands.
     *
     * Values a second apart add speed times time, and their places do not matter: a place that jumps adds nothing.
     * After a gap of up to [GAP_MS], such as a tunnel, the straight line between the two places counts, less what
     * both can be wrong, and only if a car can drive it in that time. A longer gap adds nothing.
     */
    fun take(value: GpsValue, metresPerSecond: Float) {
        if (startedAtMs == null || endedAtMs != null) return
        val new = Counted(value.atMs, value.latitude, value.longitude, value.accuracy ?: 0f, metresPerSecond)
        val before = last
        if (before == null) {
            last = new
            return
        }
        val ms = new.atMs - before.atMs
        if (ms <= 0) return
        if (ms <= STEP_MS) {
            metres += (before.speed + new.speed) / 2.0 * ms / 1000.0
        } else if (ms <= GAP_MS) {
            val line = max(0.0, distance(before, new) - 2 * (before.accuracy + new.accuracy))
            // A place that no car reaches is wrong. The value before stays, so the next good one closes the gap.
            if (line / (ms / 1000.0) > MAX_METRES_PER_SECOND) return
            metres += line
        }
        last = new
    }

    companion object {
        /** A link that comes back sooner than this goes on with the trip. */
        const val BREAK_MS = 10 * 60_000L

        /** Values up to this far apart are the normal one a second, with one or two that did not count. */
        private const val STEP_MS = 3_000L

        /** The longest gap that the straight line may fill. */
        private const val GAP_MS = 2 * 60_000L

        /** 216 km/h. */
        private const val MAX_METRES_PER_SECOND = 60.0

        private const val EARTH_RADIUS_M = 6_371_000.0

        /** The great circle between two places, in metres (haversine). */
        private fun distance(a: Counted, b: Counted): Double {
            val lat1 = Math.toRadians(a.latitude)
            val lat2 = Math.toRadians(b.latitude)
            val dLat = lat2 - lat1
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
    }
}
