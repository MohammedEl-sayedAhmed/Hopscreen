package io.github.mohammedelsayedahmed.hopscreen.prayer

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The calculation against times that somebody else published. Every number here was read from the named page on
 * 2026-12-28, and none was calculated for the test. A time may be 1 minute away: the sources round in their own way,
 * and none of them says how. The ticket allows 2, but then a wrong angle could pass.
 */
class PublishedTimesTest {

    private class City(val latitude: Double, val longitude: Double, zone: String) {
        val zone: ZoneId = ZoneId.of(zone)
    }

    /** [published] holds Fajr, sunrise, Dhuhr, Asr, Maghrib and Isha as the source's clock showed them, in 24 hours. */
    private fun check(city: City, date: LocalDate, method: PrayerMethod, asr: AsrRule, published: String) {
        val day = requireNotNull(PrayerTimes.day(date, city.latitude, city.longitude, method, asr))
        val ours = listOf(day[Prayer.FAJR], day.sunrise, day[Prayer.DHUHR], day[Prayer.ASR], day[Prayer.MAGHRIB], day[Prayer.ISHA])
        val names = listOf("Fajr", "sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
        val theirs = published.split(" ").map(LocalTime::parse)
        val wrong = names.indices.mapNotNull { i ->
            val local = ours[i].atZone(city.zone)
            val away = Duration.between(theirs[i], local.toLocalTime()).toMinutes()
            if (local.toLocalDate() == date && abs(away) <= 1) null else "${names[i]}: ${local.toLocalTime()} against ${theirs[i]}"
        }
        assertTrue("$method on $date: $wrong", wrong.isEmpty())
    }

    // Cairo, Egyptian General Authority of Survey.
    // Source: the authority's own page, https://www.esa.gov.eg/praytimes.aspx, row "القاهرة" for each date.
    // The page prints the clock of the day, with summer time from 2026-04-24 to 2026-10-29. It names no angles, no place
    // and no rounding. The place here is the centre of Cairo.
    private val cairo = City(30.0444, 31.2357, "Africa/Cairo")

    private fun cairo(date: LocalDate, published: String) = check(cairo, date, PrayerMethod.EGYPT, AsrRule.ONE, published)

    @Test
    fun `Cairo in winter`() {
        cairo(LocalDate.of(2026, 1, 15), "05:20 06:52 12:04 14:58 17:17 18:39")
        cairo(LocalDate.of(2026, 12, 28), "05:17 06:50 11:56 14:45 17:03 18:26")
    }

    @Test
    fun `Maghrib in Cairo is on the nearest minute`() {
        // Rounded up, it would be 17:04.
        val day = requireNotNull(PrayerTimes.day(LocalDate.of(2026, 12, 28), cairo.latitude, cairo.longitude, PrayerMethod.EGYPT, AsrRule.ONE))
        assertEquals(LocalTime.of(17, 3), day[Prayer.MAGHRIB].atZone(cairo.zone).toLocalTime())
    }

    @Test
    fun `Cairo in spring`() {
        cairo(LocalDate.of(2026, 4, 15), "03:57 05:28 11:55 15:30 18:22 19:43")
    }

    @Test
    fun `Cairo in summer`() {
        cairo(LocalDate.of(2026, 7, 15), "04:21 06:04 13:01 16:37 19:58 21:29")
    }

    @Test
    fun `Cairo in autumn`() {
        cairo(LocalDate.of(2026, 10, 15), "05:30 06:57 12:41 15:57 18:24 19:42")
    }

    @Test
    fun `Cairo on the days around the start of summer time`() {
        cairo(LocalDate.of(2026, 4, 23), "03:47 05:20 11:53 15:29 18:27 19:50")
        cairo(LocalDate.of(2026, 4, 24), "04:46 06:19 12:53 16:29 19:28 20:51")
        cairo(LocalDate.of(2026, 4, 25), "04:45 06:18 12:53 16:29 19:28 20:51")
    }

    @Test
    fun `Cairo on the days around the end of summer time`() {
        cairo(LocalDate.of(2026, 10, 29), "05:39 07:06 12:39 15:47 18:10 19:29")
        cairo(LocalDate.of(2026, 10, 30), "04:39 06:07 11:39 14:46 17:10 18:28")
        cairo(LocalDate.of(2026, 10, 31), "04:40 06:08 11:39 14:45 17:09 18:27")
    }

    // Makkah, Umm al-Qura.
    // Source: the service behind the official calendar's own prayer page (https://ummulqura.org.sa, "developed and
    // managed by KACST"): https://umqserv.kacst.gov.sa/api/v1/Prayer/GetPrayers, asked for each date with the place
    // that the site's own city list gives for Makkah. The service returned the Hijri dates in the names below.
    private val makkah = City(21.426666, 39.831666, "Asia/Riyadh")

    private fun makkah(date: LocalDate, published: String) = check(makkah, date, PrayerMethod.UMM_AL_QURA, AsrRule.ONE, published)

    @Test
    fun `Makkah outside Ramadan`() {
        makkah(LocalDate.of(2026, 1, 15), "05:41 07:00 12:31 15:38 18:00 19:30")
        makkah(LocalDate.of(2026, 7, 15), "04:22 05:47 12:27 15:41 19:07 20:37")
    }

    @Test
    fun `Makkah in autumn`() {
        makkah(LocalDate.of(2026, 9, 23), "04:54 06:09 12:14 15:38 18:17 19:47")
    }

    @Test
    fun `Makkah in Ramadan has Isha two hours after Maghrib`() {
        makkah(LocalDate.of(2026, 3, 1), "05:25 06:41 12:33 15:55 18:25 20:25")
    }

    @Test
    fun `Dhuhr, Asr and Maghrib are not one minute early in Makkah`() {
        // The nearest minute is one minute before each of them on this day of Ramadan. A driver who fasts looks at Maghrib.
        val day = requireNotNull(PrayerTimes.day(LocalDate.of(2026, 3, 19), makkah.latitude, makkah.longitude, PrayerMethod.UMM_AL_QURA, AsrRule.ONE))
        assertEquals(LocalTime.of(12, 29), day[Prayer.DHUHR].atZone(makkah.zone).toLocalTime())
        assertEquals(LocalTime.of(15, 54), day[Prayer.ASR].atZone(makkah.zone).toLocalTime())
        assertEquals(LocalTime.of(18, 32), day[Prayer.MAGHRIB].atZone(makkah.zone).toLocalTime())
        assertEquals(LocalTime.of(20, 32), day[Prayer.ISHA].atZone(makkah.zone).toLocalTime())
    }

    @Test
    fun `Makkah on the first and the last day of Ramadan 1447, and the days beside them`() {
        makkah(LocalDate.of(2026, 2, 17), "05:33 06:50 12:35 15:53 18:20 19:50")
        makkah(LocalDate.of(2026, 2, 18), "05:33 06:49 12:35 15:53 18:20 20:20")
        makkah(LocalDate.of(2026, 3, 19), "05:10 06:25 12:29 15:54 18:32 20:32")
        makkah(LocalDate.of(2026, 3, 20), "05:09 06:24 12:29 15:53 18:32 20:02")
    }

    // The three methods below have no source of their own: no mosque or national body was found that publishes a
    // timetable and names the method. The numbers are from a site that calculates, https://api.aladhan.com/v1/timings,
    // asked with the method, the Asr rule and the place of each test, no minutes added, and its angle-based rule for the
    // far north. So these tests show that two calculations agree, and not that an authority agrees.

    @Test
    fun `Muslim World League in Madrid`() {
        val madrid = City(40.4168, -3.7038, "Europe/Madrid")
        check(madrid, LocalDate.of(2026, 1, 15), PrayerMethod.MWL, AsrRule.ONE, "07:00 08:36 13:24 15:53 18:13 19:44")
        check(madrid, LocalDate.of(2026, 7, 15), PrayerMethod.MWL, AsrRule.ONE, "04:59 06:57 14:21 18:19 21:44 23:34")
    }

    @Test
    fun `ISNA in Chicago`() {
        val chicago = City(41.8781, -87.6298, "America/Chicago")
        check(chicago, LocalDate.of(2026, 1, 15), PrayerMethod.ISNA, AsrRule.ONE, "05:54 07:16 12:00 14:25 16:45 18:07")
        check(chicago, LocalDate.of(2026, 7, 15), PrayerMethod.ISNA, AsrRule.ONE, "03:50 05:29 12:57 16:57 20:24 22:02")
    }

    @Test
    fun `Karachi in Karachi, with Asr at shadow 2`() {
        val karachi = City(24.8607, 67.0011, "Asia/Karachi")
        check(karachi, LocalDate.of(2026, 1, 15), PrayerMethod.KARACHI, AsrRule.TWO, "05:58 07:19 12:41 16:28 18:04 19:24")
        check(karachi, LocalDate.of(2026, 7, 15), PrayerMethod.KARACHI, AsrRule.TWO, "04:25 05:52 12:38 17:20 19:24 20:51")
    }
}
