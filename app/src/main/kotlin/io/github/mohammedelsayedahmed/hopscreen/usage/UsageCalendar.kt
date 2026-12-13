package io.github.mohammedelsayedahmed.hopscreen.usage

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.IsoFields
import java.util.Locale

/**
 * The calendar of the usage counts. Every month and week is in UTC, so the phone's time zone and a trip across one
 * change nothing: `active_month` is due once in each calendar month, and a `week_summary` once for each ISO week.
 */
internal object UsageCalendar {

    private fun date(now: Instant): LocalDate = now.atOffset(ZoneOffset.UTC).toLocalDate()

    /** The calendar month of [now], such as `2026-12`. */
    fun month(now: Instant): String {
        val d = date(now)
        return String.format(Locale.ROOT, "%04d-%02d", d.year, d.monthValue)
    }

    /** The ISO week of [now], such as `2026-W53`. The year is the week's year, which can differ from the day's. */
    fun week(now: Instant): String {
        val d = date(now)
        return String.format(
            Locale.ROOT, "%04d-W%02d", d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
        )
    }

    /** The day of [now], such as `2026-12-13`. */
    fun day(now: Instant): String = date(now).toString()

    /** The day of the week of [now] as one bit: Monday 1, Tuesday 2, and so on to Sunday 64. */
    fun dayBit(now: Instant): Int = 1 shl (date(now).dayOfWeek.value - 1)

    /**
     * Calendar months from [installDay] to [month], as a range of [UsageTables.INSTALL_AGE]. `0` in the month of the
     * install, and when the install day is unknown or later than the month.
     */
    fun installAge(installDay: String?, month: String): String {
        if (installDay == null || !UsagePatterns.DAY.matches(installDay) || !UsagePatterns.MONTH.matches(month)) return "0"
        val months = (month.take(4).toInt() - installDay.take(4).toInt()) * 12 +
            month.substring(5, 7).toInt() - installDay.substring(5, 7).toInt()
        return when {
            months <= 0 -> "0"
            months == 1 -> "1"
            months == 2 -> "2"
            months < 6 -> "3-5"
            months < 12 -> "6-11"
            else -> "12+"
        }
    }
}
