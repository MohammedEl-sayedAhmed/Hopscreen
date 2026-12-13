package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

class UsageCalendarTest {

    private fun at(text: String): Instant = Instant.parse(text)

    @Test
    fun `the month changes at midnight UTC`() {
        assertEquals("2026-12", UsageCalendar.month(at("2026-12-31T23:59:59Z")))
        assertEquals("2027-01", UsageCalendar.month(at("2027-01-01T00:00:00Z")))
        assertEquals("2026-02", UsageCalendar.month(at("2026-02-28T23:59:59.999Z")))
        assertEquals("2026-03", UsageCalendar.month(at("2026-03-01T00:00:00Z")))
    }

    @Test
    fun `the week changes at Monday midnight UTC`() {
        assertEquals("2026-W50", UsageCalendar.week(at("2026-12-13T23:59:59Z")))
        assertEquals("2026-W51", UsageCalendar.week(at("2026-12-14T00:00:00Z")))
    }

    @Test
    fun `2026 has an ISO week 53 that ends in 2027`() {
        assertEquals("2026-W53", UsageCalendar.week(at("2026-12-28T00:00:00Z")))
        assertEquals("2026-W53", UsageCalendar.week(at("2026-12-31T12:00:00Z")))
        assertEquals("2026-W53", UsageCalendar.week(at("2027-01-01T00:00:00Z")))
        assertEquals("2026-W53", UsageCalendar.week(at("2027-01-03T23:59:59Z")))
        assertEquals("2027-W01", UsageCalendar.week(at("2027-01-04T00:00:00Z")))
    }

    @Test
    fun `the week year can differ from the year of the day`() {
        assertEquals("2026-W01", UsageCalendar.week(at("2025-12-29T00:00:00Z")))
        assertEquals("2026-W01", UsageCalendar.week(at("2026-01-01T00:00:00Z")))
        assertEquals("2025-W52", UsageCalendar.week(at("2025-12-28T23:59:59Z")))
    }

    @Test
    fun `week keys sort in time order across a year`() {
        val weeks = listOf("2027-W01", "2026-W09", "2026-W53", "2026-W10")
        assertEquals(listOf("2026-W09", "2026-W10", "2026-W53", "2027-W01"), weeks.sorted())
    }

    @Test
    fun `the phone's time zone changes nothing`() {
        val saved = TimeZone.getDefault()
        try {
            for (zone in listOf("Pacific/Kiritimati", "America/Los_Angeles", "Africa/Cairo")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(zone, "2026-12", UsageCalendar.month(at("2026-12-31T23:00:00Z")))
                assertEquals(zone, "2026-W50", UsageCalendar.week(at("2026-12-13T23:00:00Z")))
                assertEquals(zone, "2026-12-13", UsageCalendar.day(at("2026-12-13T23:00:00Z")))
                assertEquals(zone, 64, UsageCalendar.dayBit(at("2026-12-13T23:00:00Z")))
            }
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    @Test
    fun `each day of the week has its own bit`() {
        assertEquals(1, UsageCalendar.dayBit(at("2026-12-14T00:00:00Z"))) // Monday
        assertEquals(2, UsageCalendar.dayBit(at("2026-12-15T12:00:00Z"))) // Tuesday
        assertEquals(64, UsageCalendar.dayBit(at("2026-12-13T12:00:00Z"))) // Sunday
    }

    @Test
    fun `install age is the calendar months since the install, as a range`() {
        val install = "2026-12-13"
        val expected = mapOf(
            "2026-12" to "0", "2027-01" to "1", "2027-02" to "2", "2027-03" to "3-5", "2027-05" to "3-5",
            "2027-06" to "6-11", "2027-11" to "6-11", "2027-12" to "12+", "2030-01" to "12+",
        )
        for ((month, age) in expected) assertEquals(month, age, UsageCalendar.installAge(install, month))
    }

    @Test
    fun `install age is 0 when the install day is unknown or later`() {
        assertEquals("0", UsageCalendar.installAge(null, "2027-01"))
        assertEquals("0", UsageCalendar.installAge("13-12-2026", "2027-01"))
        assertEquals("0", UsageCalendar.installAge("2027-01-01", "2026-12"))
        assertEquals("0", UsageCalendar.installAge("2026-12-13", "2027-13"))
    }
}
