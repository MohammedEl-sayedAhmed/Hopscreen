package io.github.mohammedelsayedahmed.hopscreen.drive

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToLong

/** The numbers of the trip as the card shows them, and the two numbers that the driver types for the cost (#261). No Android code. */
internal object TripCost {
    /** Litres for 100 km. A heavy truck uses about 40. */
    const val MAX_FUEL_USE = 100.0

    /** Some currencies have five digits for one litre. */
    const val MAX_PRICE = 1_000_000.0

    /** The longest currency name that the driver can type. */
    const val MAX_CURRENCY_NAME = 6

    /** About what [metres] cost, in whole units of the currency. Null without both numbers. */
    fun of(metres: Int, fuelUse: Double?, price: Double?): Long? {
        if (fuelUse == null || price == null) return null
        return (metres / 1000.0 * fuelUse / 100.0 * price).roundToLong()
    }

    /**
     * The number that the driver typed, or null when it is none above 0 and up to [max]. Arabic and Latin digits
     * count, and a point or a comma of either keyboard is the decimal sign. One sign at most: a typed "1,250" is
     * 1.25, and the field then shows what was read.
     */
    fun parse(text: String, max: Double): Double? {
        val latin = buildString {
            for (c in text.trim()) {
                append(
                    when (c) {
                        in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                        in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                        ',', '\u066B', '\u060C' -> '.'
                        else -> c
                    },
                )
            }
        }
        if (!NUMBER.matches(latin) || latin.none { it in '0'..'9' }) return null
        val value = latin.toDoubleOrNull() ?: return null
        return value.takeIf { it > 0.0 && it <= max }
    }

    /** [value] as it is stored and shown in its field: Latin digits, a point, at most three decimals. */
    fun stored(value: Double): String =
        BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** "12.4" below 100 km, and "100" from there on. The digits are Latin in every language. */
    fun kilometres(metres: Int): String {
        val tenths = metres / 100
        return if (tenths < 1000) "${tenths / 10}.${tenths % 10}" else (tenths / 10).toString()
    }

    /** The whole hours and the minutes after them. */
    fun hoursAndMinutes(ms: Long): Pair<Int, Int> {
        val minutes = (ms / 60_000L).toInt()
        return minutes / 60 to minutes % 60
    }

    /**
     * The name of the currency beside the cost: what the driver [typed], or else the currency of the phone's
     * [region] as [page]'s language writes it. Empty when the region has none.
     */
    fun currencyName(typed: String, region: Locale, page: Locale): String {
        val own = typed.trim().take(MAX_CURRENCY_NAME).trim()
        if (own.isNotEmpty()) return own
        return try {
            Currency.getInstance(region)?.getSymbol(page).orEmpty()
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    private val NUMBER = Regex("""\d*\.?\d*""")
}
