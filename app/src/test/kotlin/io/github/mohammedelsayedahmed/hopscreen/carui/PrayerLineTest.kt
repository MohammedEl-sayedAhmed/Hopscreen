package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.prayer.NextPrayer
import io.github.mohammedelsayedahmed.hopscreen.prayer.Prayer
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class PrayerLineTest {

    private val cairo = ZoneId.of("Africa/Cairo")

    // 2026-12-28 11:56 in Cairo, the time of the drawing.
    private val dhuhr = Instant.parse("2026-12-28T09:56:00Z")

    private fun line(minutesLeft: Long) = PrayerLine.of(NextPrayer(Prayer.DHUHR, dhuhr, minutesLeft), cairo, hour24 = true)

    @Test
    fun `the time left is split into hours and minutes`() {
        assertEquals(PrayerLine(Prayer.DHUHR, "11:56", 1, 32), line(92))
        assertEquals(PrayerLine(Prayer.DHUHR, "11:56", 0, 32), line(32))
        assertEquals(PrayerLine(Prayer.DHUHR, "11:56", 2, 0), line(120))
        assertEquals(PrayerLine(Prayer.DHUHR, "11:56", 0, 0), line(0))
    }

    @Test
    fun `the time has the form of the clock beside it`() {
        val isha = Instant.parse("2026-12-28T16:25:00Z")
        assertEquals("18:25", PrayerLine.of(NextPrayer(Prayer.ISHA, isha, 5), cairo, hour24 = true).time)
        assertEquals("6:25", PrayerLine.of(NextPrayer(Prayer.ISHA, isha, 5), cairo, hour24 = false).time)
        val fajr = Instant.parse("2026-12-28T03:17:00Z")
        assertEquals("05:17", PrayerLine.of(NextPrayer(Prayer.FAJR, fajr, 5), cairo, hour24 = true).time)
    }

    @Test
    fun `the time is the one of the phone's clock, also far from the place`() {
        assertEquals("09:56", PrayerLine.of(NextPrayer(Prayer.DHUHR, dhuhr, 92), ZoneId.of("Europe/London"), hour24 = true).time)
    }
}
