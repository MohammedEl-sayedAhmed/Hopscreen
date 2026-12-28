package io.github.mohammedelsayedahmed.hopscreen.prayer

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

/** The five prayers, in the order of the day. */
enum class Prayer { FAJR, DHUHR, ASR, MAGHRIB, ISHA }

/**
 * How deep the sun stands below the horizon at Fajr and at Isha, in degrees, as each authority sets it (AgDR-0032).
 * [stored] is the saved value of the setting: it never changes.
 */
enum class PrayerMethod(
    val stored: String,
    internal val fajrAngle: Double,
    internal val ishaAngle: Double,
    /** Dhuhr, Asr and Maghrib go up to the next full minute and not to the nearest one, as in the authority's own table. */
    internal val roundsUp: Boolean = false,
) {
    EGYPT("egypt", 19.5, 17.5),

    /** Isha is not an angle here: 90 minutes after Maghrib, and 120 in Ramadan. */
    UMM_AL_QURA("umm_al_qura", 18.5, Double.NaN, roundsUp = true),
    MWL("mwl", 18.0, 17.0),
    ISNA("isna", 15.0, 15.0),
    KARACHI("karachi", 18.0, 18.0);

    companion object {
        fun of(stored: String?): PrayerMethod = entries.firstOrNull { it.stored == stored } ?: EGYPT
    }
}

/** Asr begins when a shadow is [shadow] times as long as its object, plus the shadow of noon. */
enum class AsrRule(val stored: String, internal val shadow: Int) {
    ONE("standard", 1),
    TWO("hanafi", 2);

    companion object {
        fun of(stored: String?): AsrRule = entries.firstOrNull { it.stored == stored } ?: ONE
    }
}

/** The five times of one day, each on its full minute. */
class PrayerDay(private val times: List<Instant>, internal val sunrise: Instant) {
    operator fun get(prayer: Prayer): Instant = times[prayer.ordinal]
}

/** [minutesLeft] counts full minutes of the clock: 0 in the minute of the prayer itself. */
data class NextPrayer(val prayer: Prayer, val at: Instant, val minutesLeft: Long)

/**
 * Prayer times from the sun's position. Nothing here is Android code, and nothing leaves the phone.
 *
 * The formulas are the published ones of "Prayer Times Calculation" (praytimes.org/calculation): the time of noon
 * from the equation of time, the hour angle at which the sun reaches an altitude, and the altitude of Asr from the
 * length of a shadow. The sun's declination and the equation of time follow the low-precision formulas of the
 * Astronomical Almanac, as the U.S. Naval Observatory gives them ("Approximate Solar Coordinates"). They are within
 * about a minute of time for the years 1950 to 2050.
 */
object PrayerTimes {

    /**
     * The times of [date] at the place, by the sun and not by a time zone. Only the few countries that count their
     * days from the other side of the date line call this day by another date. Null where the sun does not rise or set.
     */
    fun day(date: LocalDate, latitude: Double, longitude: Double, method: PrayerMethod, asr: AsrRule): PrayerDay? =
        solarDay(date.toEpochDay(), latitude, longitude, method, asr, ramadan = isRamadan(date))

    /**
     * The first prayer that is not over at [now]. After Isha it is Fajr of the next day. The phone's time zone does not
     * count: it can be far from the place.
     */
    fun next(now: Instant, latitude: Double, longitude: Double, method: PrayerMethod, asr: AsrRule): NextPrayer? {
        val minute = now.truncatedTo(ChronoUnit.MINUTES)
        // The sun is one hour earlier for each 15 degrees to the east: 240 seconds for a degree.
        val today = LocalDate.ofEpochDay(floor((now.epochSecond + longitude * 240) / 86_400).toLong())
        for (offset in -1L..1L) {
            val day = day(today.plusDays(offset), latitude, longitude, method, asr) ?: continue
            for (prayer in Prayer.entries) {
                val at = day[prayer]
                if (!at.isBefore(minute)) return NextPrayer(prayer, at, ChronoUnit.MINUTES.between(minute, at))
            }
        }
        return null
    }

    /** The five times around the noon of one UTC day. Hours count from the start of that day. */
    private fun solarDay(utcDay: Long, latitude: Double, longitude: Double, method: PrayerMethod, asr: AsrRule, ramadan: Boolean): PrayerDay? {
        if (abs(latitude) > 90 || abs(longitude) > 180) return null
        val guess = NOON_UTC - longitude / 15
        val noon = noon(utcDay, longitude, guess)
        val sunrise = altitudeTime(utcDay, latitude, longitude, -SUN_EDGE, guess - 6, before = true)
        val sunset = altitudeTime(utcDay, latitude, longitude, -SUN_EDGE, guess + 6, before = false)
        if (sunrise.isNaN() || sunset.isNaN()) return null
        val night = 24 - (sunset - sunrise)

        var fajr = altitudeTime(utcDay, latitude, longitude, -method.fajrAngle, guess - 7, before = true)
        // Where the sun does not go deep enough in summer: the night has 60 parts, and Fajr and Isha are as many
        // parts from sunrise and sunset as their angle has degrees (AgDR-0032).
        val fajrLimit = method.fajrAngle / 60 * night
        if (fajr.isNaN() || sunrise - fajr > fajrLimit) fajr = sunrise - fajrLimit

        fun rounded(hour: Double) = if (method.roundsUp) ceil(hour * 60) / 60 else hour
        val maghrib = rounded(sunset)
        val isha = if (method.ishaAngle.isNaN()) {
            maghrib + (if (ramadan) 120 else 90) / 60.0
        } else {
            val angle = altitudeTime(utcDay, latitude, longitude, -method.ishaAngle, guess + 7, before = false)
            val limit = method.ishaAngle / 60 * night
            if (angle.isNaN() || angle - sunset > limit) sunset + limit else angle
        }

        val afternoon = asrTime(utcDay, latitude, longitude, asr.shadow, guess + 3)
        if (afternoon.isNaN()) return null
        return PrayerDay(listOf(fajr, rounded(noon), rounded(afternoon), maghrib, isha).map { instant(utcDay, it) }, instant(utcDay, sunrise))
    }

    /** The sun's declination and the equation of time, [hour] hours after the start of the UTC day. */
    private class Sun(utcDay: Long, hour: Double) {
        val declination: Double

        /** Sun time minus clock time, in hours. */
        val equation: Double

        init {
            val d = utcDay - J2000_DAY + hour / 24
            val anomaly = Math.toRadians(357.529 + 0.98560028 * d)
            val meanLongitude = 280.459 + 0.98564736 * d
            val longitude = Math.toRadians(meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
            val obliquity = Math.toRadians(23.439 - 0.00000036 * d)
            val rightAscension = Math.toDegrees(atan2(cos(obliquity) * sin(longitude), cos(longitude)))
            declination = asin(sin(obliquity) * sin(longitude))
            // Both are angles on a circle: the difference lies between -180 and 180 degrees.
            val difference = meanLongitude - rightAscension
            equation = (difference - 360 * floor((difference + 180) / 360)) / 15
        }
    }

    /** The moment when the sun is highest. */
    private fun noon(utcDay: Long, longitude: Double, guess: Double): Double =
        NOON_UTC - longitude / 15 - Sun(utcDay, guess).equation

    /**
     * When the sun's centre stands [altitude] degrees above the horizon, [before] or after noon. NaN when it does not
     * reach that altitude. The sun moves during the day, so the time is calculated again at the time just found.
     */
    private fun altitudeTime(utcDay: Long, latitude: Double, longitude: Double, altitude: Double, guess: Double, before: Boolean): Double {
        var time = guess
        repeat(ROUNDS) {
            val sun = Sun(utcDay, time)
            val lat = Math.toRadians(latitude)
            val cosine = (sin(Math.toRadians(altitude)) - sin(lat) * sin(sun.declination)) / (cos(lat) * cos(sun.declination))
            if (cosine.isNaN() || abs(cosine) > 1) return Double.NaN
            val hourAngle = Math.toDegrees(acos(cosine)) / 15
            val noon = NOON_UTC - longitude / 15 - sun.equation
            time = if (before) noon - hourAngle else noon + hourAngle
        }
        return time
    }

    /** At noon a shadow has the length tan(latitude - declination). Asr adds [shadow] lengths of the object to it. */
    private fun asrTime(utcDay: Long, latitude: Double, longitude: Double, shadow: Int, guess: Double): Double {
        var time = guess
        repeat(ROUNDS) {
            val declination = Sun(utcDay, time).declination
            val altitude = Math.toDegrees(atan(1 / (shadow + tan(abs(Math.toRadians(latitude) - declination)))))
            time = altitudeTime(utcDay, latitude, longitude, altitude, time, before = false)
            if (time.isNaN()) return Double.NaN
        }
        return time
    }

    /** On the full minute that is nearest. */
    private fun instant(utcDay: Long, hour: Double): Instant =
        LocalDate.ofEpochDay(utcDay).atStartOfDay().toInstant(ZoneOffset.UTC).plus((hour * 60).roundToLong(), ChronoUnit.MINUTES)

    /** By the Umm al-Qura calendar, which is the one that Java has. Outside its years: not Ramadan. */
    private fun isRamadan(date: LocalDate): Boolean = try {
        HijrahDate.from(date).get(ChronoField.MONTH_OF_YEAR) == 9
    } catch (e: DateTimeException) {
        false
    }

    private const val NOON_UTC = 12.0

    /** 2000-01-01 12:00 UTC in days since 1970, the start of the Almanac's day count. */
    private const val J2000_DAY = 10957.5

    /** Sunrise and sunset: the sun's upper edge at the horizon, with the bending of light in the air. */
    private const val SUN_EDGE = 0.833

    private const val ROUNDS = 3
}
