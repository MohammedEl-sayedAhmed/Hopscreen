package io.github.mohammedelsayedahmed.hopscreen.video

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.util.Locale

/**
 * The time and the date on the car page, as text. Android's own TextClock prints Arabic digits on
 * some Arabic phones, and the app shows Latin digits everywhere, so the page writes its own text.
 */
data class CarClock(val time: String, val date: String) {

    companion object {
        private const val MINUTE_MS = 60_000L

        /**
         * [hour24] is the phone's setting. The 12-hour time has no AM or PM. [datePattern] gives
         * the order of the date's parts, such as `EEEE, MMMM d`.
         */
        fun of(now: LocalDateTime, hour24: Boolean, locale: Locale, datePattern: String): CarClock {
            val date = DateTimeFormatter.ofPattern(datePattern, locale).withDecimalStyle(DecimalStyle.STANDARD).format(now)
            return CarClock(time(now.hour, now.minute, hour24), date)
        }

        /** A time of the day in the form of the clock, for a text beside it. */
        fun time(hour: Int, minute: Int, hour24: Boolean): String {
            val shown = if (hour24) twoDigits(hour) else ((hour + 11) % 12 + 1).toString()
            return "$shown:${twoDigits(minute)}"
        }

        /** The language of the date. The app's texts are English on a phone that is not in Arabic, so the date is too. */
        fun dateLocale(phone: Locale): Locale = if (phone.language == "ar" || phone.language == "en") phone else Locale.ENGLISH

        /** From [nowMs], the time since 1970, to the next full minute: 1 to 60,000 ms. */
        fun msToNextMinute(nowMs: Long): Long = MINUTE_MS - Math.floorMod(nowMs, MINUTE_MS)

        // No String.format: it can print Arabic digits.
        private fun twoDigits(n: Int) = n.toString().padStart(2, '0')
    }
}
