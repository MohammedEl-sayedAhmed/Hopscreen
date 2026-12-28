package io.github.mohammedelsayedahmed.hopscreen.prayer

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules around the times: the next prayer, the days when the clock changes, the date line and the far north. */
class PrayerRulesTest {

    private val cairoZone = ZoneId.of("Africa/Cairo")

    // The centre of Cairo, as maps give it. Not the place of a person.
    private val lat = 30.0444
    private val lng = 31.2357

    private fun cairo(date: LocalDate) =
        requireNotNull(PrayerTimes.day(date, lat, lng, PrayerMethod.EGYPT, AsrRule.ONE))

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Instant =
        LocalDateTime.of(year, month, day, hour, minute, second).atZone(cairoZone).toInstant()

    private fun next(now: Instant) =
        requireNotNull(PrayerTimes.next(now, lat, lng, PrayerMethod.EGYPT, AsrRule.ONE))

    private fun clockMinutes(from: Instant, to: Instant) =
        Duration.between(from.atZone(cairoZone).toLocalTime(), to.atZone(cairoZone).toLocalTime()).toMinutes()

    @Test
    fun `the five times of a day follow each other, each on a full minute`() {
        val day = cairo(LocalDate.of(2026, 3, 10))
        val times = Prayer.entries.map { day[it] }
        assertEquals(times.sorted(), times)
        assertTrue(day.sunrise.isAfter(day[Prayer.FAJR]) && day.sunrise.isBefore(day[Prayer.DHUHR]))
        times.forEach { assertEquals(0L, it.epochSecond % 60) }
    }

    @Test
    fun `the next prayer is the first one that is not over`() {
        val day = cairo(LocalDate.of(2026, 3, 10))
        val found = next(day[Prayer.ASR].minusSeconds(60 * 95 - 20))
        assertEquals(Prayer.ASR, found.prayer)
        assertEquals(day[Prayer.ASR], found.at)
        // The seconds of the clock do not count: 94 min 40 s are 95 minutes for a clock that shows minutes.
        assertEquals(95L, found.minutesLeft)
    }

    @Test
    fun `in the minute of a prayer it is still the next one, with nothing left`() {
        val dhuhr = cairo(LocalDate.of(2026, 3, 10))[Prayer.DHUHR]
        assertEquals(NextPrayer(Prayer.DHUHR, dhuhr, 0), next(dhuhr.plusSeconds(59)))
        assertEquals(Prayer.ASR, next(dhuhr.plusSeconds(60)).prayer)
    }

    @Test
    fun `after Isha it is Fajr of the next day`() {
        val isha = cairo(LocalDate.of(2026, 3, 10))[Prayer.ISHA]
        val found = next(isha.plusSeconds(60))
        assertEquals(Prayer.FAJR, found.prayer)
        assertEquals(cairo(LocalDate.of(2026, 3, 11))[Prayer.FAJR], found.at)
    }

    @Test
    fun `around midnight it stays Fajr of the morning that comes`() {
        val fajr = cairo(LocalDate.of(2026, 3, 11))[Prayer.FAJR]
        for (now in listOf(at(2026, 3, 10, 23, 59, 59), at(2026, 3, 11, 0, 0), at(2026, 3, 11, 0, 1))) {
            val found = next(now)
            assertEquals(Prayer.FAJR, found.prayer)
            assertEquals(fajr, found.at)
        }
        assertEquals(1L, next(at(2026, 3, 10, 23, 59, 59)).minutesLeft - next(at(2026, 3, 11, 0, 0)).minutesLeft)
    }

    @Test
    fun `the day when Egypt's clock goes forward has the same sun and a clock one hour later`() {
        // 2026-04-24, the last Friday of April: 00:00 becomes 01:00.
        val before = cairo(LocalDate.of(2026, 4, 23))
        val after = cairo(LocalDate.of(2026, 4, 24))
        for (prayer in Prayer.entries) {
            val sun = Duration.between(before[prayer], after[prayer]).minusHours(24).toMinutes()
            assertTrue("$prayer moves $sun min in one day", sun in -2..2)
            val clock = clockMinutes(before[prayer], after[prayer])
            assertTrue("$prayer on the clock: $clock min later", clock in 58..62)
            assertEquals(LocalDate.of(2026, 4, 24), after[prayer].atZone(cairoZone).toLocalDate())
        }
        // The evening before, and the first minute after the hour that does not exist.
        assertEquals(after[Prayer.FAJR], next(at(2026, 4, 23, 23, 30)).at)
        assertEquals(after[Prayer.FAJR], next(at(2026, 4, 24, 1, 0)).at)
        assertEquals(30L, next(at(2026, 4, 23, 23, 30)).minutesLeft - next(at(2026, 4, 24, 1, 0)).minutesLeft)
    }

    @Test
    fun `the day when Egypt's clock goes back has the same sun and a clock one hour earlier`() {
        // 2026-10-29, the last Thursday of October: at its end, 24:00 becomes 23:00.
        val before = cairo(LocalDate.of(2026, 10, 29))
        val after = cairo(LocalDate.of(2026, 10, 30))
        for (prayer in Prayer.entries) {
            val sun = Duration.between(before[prayer], after[prayer]).minusHours(24).toMinutes()
            assertTrue("$prayer moves $sun min in one day", sun in -2..2)
            val clock = clockMinutes(before[prayer], after[prayer])
            assertTrue("$prayer on the clock: $clock min later", clock in -62..-58)
        }
        // 23:30 comes twice in that night. Both times, the next prayer is the same Fajr, one hour nearer.
        val first = at(2026, 10, 29, 23, 30)
        assertEquals(after[Prayer.FAJR], next(first).at)
        assertEquals(after[Prayer.FAJR], next(first.plusSeconds(3600)).at)
        assertEquals(60L, next(first).minutesLeft - next(first.plusSeconds(3600)).minutesLeft)
    }

    @Test
    fun `the next prayer is right at each hour, also beside the date line`() {
        val places = listOf(lat to lng, -36.85 to 174.76, 21.31 to -157.86, -13.83 to -171.77, 1.87 to -157.4, 0.0 to 180.0, 0.0 to -180.0)
        val start = Instant.parse("2026-03-09T00:00:00Z")
        for ((latitude, longitude) in places) {
            val all = (7L..13L).flatMap { d ->
                val day = requireNotNull(PrayerTimes.day(LocalDate.of(2026, 3, d.toInt()), latitude, longitude, PrayerMethod.MWL, AsrRule.ONE))
                Prayer.entries.map { it to day[it] }
            }
            for (hour in 0L..48L) {
                val now = start.plusSeconds(hour * 3600)
                val (prayer, at) = all.first { !it.second.isBefore(now) }
                assertEquals("$latitude, $longitude at $now", NextPrayer(prayer, at, Duration.between(now, at).toMinutes()), PrayerTimes.next(now, latitude, longitude, PrayerMethod.MWL, AsrRule.ONE))
            }
        }
    }

    @Test
    fun `after Isha in Cairo, a phone on the time zone of Honolulu does not skip the next Fajr`() {
        val phone = TimeZone.getDefault()
        try {
            // It is still the morning there.
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"))
            assertEquals(NextPrayer(Prayer.FAJR, Instant.parse("2026-03-31T02:18:00Z"), 518), next(Instant.parse("2026-03-30T17:40:00Z")))
        } finally {
            TimeZone.setDefault(phone)
        }
    }

    @Test
    fun `Asr at shadow 2 is later than at shadow 1, and nothing else moves`() {
        val one = cairo(LocalDate.of(2026, 3, 10))
        val two = requireNotNull(PrayerTimes.day(LocalDate.of(2026, 3, 10), lat, lng, PrayerMethod.EGYPT, AsrRule.TWO))
        assertTrue(Duration.between(one[Prayer.ASR], two[Prayer.ASR]).toMinutes() in 30..90)
        for (prayer in Prayer.entries - Prayer.ASR) assertEquals(one[prayer], two[prayer])
    }

    @Test
    fun `a smaller angle gives a later Fajr and an earlier Isha`() {
        val date = LocalDate.of(2026, 3, 10)
        val egypt = cairo(date)
        val isna = requireNotNull(PrayerTimes.day(date, lat, lng, PrayerMethod.ISNA, AsrRule.ONE))
        assertTrue(isna[Prayer.FAJR].isAfter(egypt[Prayer.FAJR]))
        assertTrue(isna[Prayer.ISHA].isBefore(egypt[Prayer.ISHA]))
        for (prayer in listOf(Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB)) assertEquals(egypt[prayer], isna[prayer])
    }

    @Test
    fun `where the sun does not go deep enough, Fajr and Isha take their part of the night`() {
        // Stockholm at midsummer: the sun stays less than 8 degrees below the horizon.
        val date = LocalDate.of(2026, 6, 21)
        val day = requireNotNull(PrayerTimes.day(date, 59.33, 18.07, PrayerMethod.MWL, AsrRule.ONE))
        val night = Duration.ofHours(24).minus(Duration.between(day.sunrise, day[Prayer.MAGHRIB])).toMinutes()
        // 18 and 17 of the 60 parts of the night.
        assertEquals(night * 18 / 60.0, Duration.between(day[Prayer.FAJR], day.sunrise).toMinutes().toDouble(), 1.5)
        assertEquals(night * 17 / 60.0, Duration.between(day[Prayer.MAGHRIB], day[Prayer.ISHA]).toMinutes().toDouble(), 1.5)
        val tomorrow = requireNotNull(PrayerTimes.day(date.plusDays(1), 59.33, 18.07, PrayerMethod.MWL, AsrRule.ONE))
        assertTrue(day[Prayer.ISHA].isBefore(tomorrow[Prayer.FAJR]))
    }

    @Test
    fun `an angle that comes too deep in the night is limited too`() {
        // Paris on 5 June: the sun does reach 18 and 17 degrees, but 198 minutes before sunrise and 173 after sunset.
        val day = requireNotNull(PrayerTimes.day(LocalDate.of(2026, 6, 5), 48.8566, 2.3522, PrayerMethod.MWL, AsrRule.ONE))
        assertEquals(144.0, Duration.between(day[Prayer.FAJR], day.sunrise).toMinutes().toDouble(), 1.0)
        assertEquals(136.0, Duration.between(day[Prayer.MAGHRIB], day[Prayer.ISHA]).toMinutes().toDouble(), 1.0)
    }

    @Test
    fun `in winter the same place uses the angles`() {
        val day = requireNotNull(PrayerTimes.day(LocalDate.of(2026, 12, 21), 59.33, 18.07, PrayerMethod.MWL, AsrRule.ONE))
        val night = Duration.ofHours(24).minus(Duration.between(day.sunrise, day[Prayer.MAGHRIB])).toMinutes()
        assertTrue(Duration.between(day[Prayer.FAJR], day.sunrise).toMinutes() < night * 18 / 60 - 60)
    }

    @Test
    fun `where the sun does not set or rise, there are no times`() {
        // Tromso: midnight sun in June, polar night in December.
        assertNull(PrayerTimes.day(LocalDate.of(2026, 6, 21), 69.65, 18.96, PrayerMethod.MWL, AsrRule.ONE))
        assertNull(PrayerTimes.day(LocalDate.of(2026, 12, 21), 69.65, 18.96, PrayerMethod.MWL, AsrRule.ONE))
        assertNull(PrayerTimes.next(Instant.parse("2026-06-21T10:00:00Z"), 69.65, 18.96, PrayerMethod.MWL, AsrRule.ONE))
        assertNotNull(PrayerTimes.day(LocalDate.of(2026, 3, 21), 69.65, 18.96, PrayerMethod.MWL, AsrRule.ONE))
    }

    @Test
    fun `a place that is no place gives no times`() {
        for (latitude in listOf(91.0, 90.0, Double.NaN)) {
            assertNull(PrayerTimes.day(LocalDate.of(2026, 3, 10), latitude, 0.0, PrayerMethod.EGYPT, AsrRule.ONE))
        }
        assertNull(PrayerTimes.day(LocalDate.of(2026, 3, 10), 30.0, 181.0, PrayerMethod.EGYPT, AsrRule.ONE))
    }

    @Test
    fun `a stored value that nobody knows reads as the first choice`() {
        assertEquals(PrayerMethod.EGYPT, PrayerMethod.of(null))
        assertEquals(PrayerMethod.EGYPT, PrayerMethod.of("moon"))
        assertEquals(AsrRule.ONE, AsrRule.of(null))
        PrayerMethod.entries.forEach { assertEquals(it, PrayerMethod.of(it.stored)) }
        AsrRule.entries.forEach { assertEquals(it, AsrRule.of(it.stored)) }
    }
}
