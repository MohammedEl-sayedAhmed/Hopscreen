package io.github.mohammedelsayedahmed.hopscreen.video

import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class CarClockTest {

    private fun time(hour: Int, minute: Int, hour24: Boolean) =
        CarClock.of(LocalDateTime.of(2026, 12, 28, hour, minute), hour24, Locale.UK, "EEEE d MMMM").time

    private fun date(locale: Locale, pattern: String) =
        CarClock.of(LocalDateTime.of(2026, 12, 28, 10, 24), true, locale, pattern).date

    @Test
    fun `the 24-hour time has two digits for the hour`() {
        assertEquals("19:45", time(19, 45, hour24 = true))
        assertEquals("09:05", time(9, 5, hour24 = true))
        assertEquals("00:00", time(0, 0, hour24 = true))
        assertEquals("12:00", time(12, 0, hour24 = true))
    }

    @Test
    fun `the 12-hour time has no zero in front and no AM or PM`() {
        assertEquals("7:45", time(19, 45, hour24 = false))
        assertEquals("9:05", time(9, 5, hour24 = false))
        assertEquals("11:59", time(23, 59, hour24 = false))
    }

    @Test
    fun `midnight and noon are 12 in the 12-hour time`() {
        assertEquals("12:00", time(0, 0, hour24 = false))
        assertEquals("12:30", time(0, 30, hour24 = false))
        assertEquals("12:00", time(12, 0, hour24 = false))
        assertEquals("1:00", time(13, 0, hour24 = false))
    }

    @Test
    fun `the English date follows the order of the region`() {
        assertEquals("Monday 28 December", date(Locale.UK, "EEEE d MMMM"))
        assertEquals("Monday, December 28", date(Locale.US, "EEEE, MMMM d"))
    }

    @Test
    fun `the Arabic date has Arabic words and Latin digits`() {
        val expected = "الاثنين، 28 ديسمبر"
        assertEquals(expected, date(Locale.forLanguageTag("ar-EG"), "EEEE، d MMMM"))
        assertEquals(expected, date(Locale.forLanguageTag("ar-EG-u-nu-arab"), "EEEE، d MMMM"))
    }

    @Test
    fun `a time never has Arabic digits`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertEquals("19:45", time(19, 45, hour24 = true))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `the date is English when the app has no texts in the phone's language`() {
        val egypt = Locale.forLanguageTag("ar-EG")
        assertEquals(egypt, CarClock.dateLocale(egypt))
        assertEquals(Locale.UK, CarClock.dateLocale(Locale.UK))
        assertEquals(Locale.ENGLISH, CarClock.dateLocale(Locale.FRANCE))
    }

    @Test
    fun `the next change is on the full minute`() {
        assertEquals(60_000L, CarClock.msToNextMinute(0))
        assertEquals(1L, CarClock.msToNextMinute(59_999))
        assertEquals(60_000L, CarClock.msToNextMinute(60_000))
        assertEquals(15_500L, CarClock.msToNextMinute(1_767_000_044_500))
    }
}
