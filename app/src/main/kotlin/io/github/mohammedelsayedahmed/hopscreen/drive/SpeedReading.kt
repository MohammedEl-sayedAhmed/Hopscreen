package io.github.mohammedelsayedahmed.hopscreen.drive

import kotlin.math.roundToInt

/**
 * One value of the phone's GPS, as the speed and the trip read it (#261, AgDR-0033). Not a data class on purpose:
 * it has no text form with the place or the speed in it, so no log line can hold them.
 */
internal class GpsValue(
    /** The time since the phone started, in milliseconds. It never goes back, also when the phone's clock is set. */
    val atMs: Long,
    val latitude: Double,
    val longitude: Double,
    /** In metres per second. Null when the value has no speed. */
    val speed: Float?,
    /** How far the place can be wrong, in metres. Null when the phone does not say. */
    val accuracy: Float?,
    /** How far the speed can be wrong, in metres per second. Null when the phone does not say. */
    val speedAccuracy: Float? = null,
)

/**
 * The speed on Home, from the speed that the GPS measures and never from two places: two places a second apart
 * are too rough for that. No Android code. Use on one thread.
 */
internal class SpeedReading {
    private var lastAtMs: Long? = null
    private var lastSpeed = 0f

    /** False while the car stands. */
    private var moving = false

    /** The speed for the trip, in metres per second: 0 while the car stands, so that a stop adds no way. */
    val metresPerSecond: Float get() = if (moving) lastSpeed else 0f

    /** Takes a new value. False when it does not count: no speed, too rough, or not newer than the last one. */
    fun take(value: GpsValue): Boolean {
        val speed = value.speed
        if (speed == null || !counts(value, speed)) return false
        if (lastAtMs?.let { value.atMs <= it } == true) return false
        lastSpeed = speed
        // A GPS never says 0 exactly. Two limits, so that the number does not change between 0 and 4 in slow traffic.
        moving = if (moving) speed * KMH >= STOP_KMH else speed * KMH > START_KMH
        lastAtMs = value.atMs
        return true
    }

    /** The whole kilometres an hour to show at [nowMs], or null for "–": no value yet, or the last one is too old. */
    fun shown(nowMs: Long): Int? {
        val at = lastAtMs ?: return null
        if (nowMs - at > STALE_MS) return null
        return if (moving) (lastSpeed * KMH).roundToInt() else 0
    }

    /** The reading stopped: the next one starts with nothing. */
    fun forget() {
        lastAtMs = null
        lastSpeed = 0f
        moving = false
    }

    companion object {
        /** After this time without a value that counts, the card shows "–" and not an old speed. */
        const val STALE_MS = 5_000L

        /** Kilometres an hour for one metre per second. */
        private const val KMH = 3.6f

        /** Below this, a car that moved stands. */
        private const val STOP_KMH = 3f

        /** Above this, a car that stood moves. */
        private const val START_KMH = 5f

        /** A place that can be further off than this is a guess, and its speed is one too. In metres. */
        const val MAX_ACCURACY_M = 50f

        /** In metres per second: about 11 km/h. */
        private const val MAX_SPEED_ACCURACY = 3f

        private fun counts(value: GpsValue, speed: Float): Boolean {
            if (speed.isNaN() || speed < 0f) return false
            val accuracy = value.accuracy ?: return false
            if (accuracy.isNaN() || accuracy > MAX_ACCURACY_M) return false
            return value.speedAccuracy?.let { it <= MAX_SPEED_ACCURACY } ?: true
        }
    }
}
