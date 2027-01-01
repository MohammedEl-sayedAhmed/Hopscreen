package io.github.mohammedelsayedahmed.hopscreen.drive

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripCostTest {

    @Test
    fun `the cost is distance times fuel use times price, in whole units`() {
        // The drawing: 12.4 km at 9.7 litres for 100 km and 15 a litre.
        assertEquals(18L, TripCost.of(12_400, 9.7, 15.0))
        assertEquals(120L, TripCost.of(100_000, 8.0, 15.0))
        assertEquals(0L, TripCost.of(0, 8.0, 15.0))
        // 0.5 goes up.
        assertEquals(1L, TripCost.of(10_000, 5.0, 1.0))
    }

    @Test
    fun `no cost without both numbers`() {
        assertNull(TripCost.of(12_400, null, 15.0))
        assertNull(TripCost.of(12_400, 9.7, null))
        assertNull(TripCost.of(12_400, null, null))
    }

    @Test
    fun `a typed number can have a point or a comma`() {
        assertEquals(7.5, TripCost.parse("7.5", 100.0)!!, 0.0)
        assertEquals(7.5, TripCost.parse("7,5", 100.0)!!, 0.0)
        assertEquals(15.0, TripCost.parse(" 15 ", 100.0)!!, 0.0)
        assertEquals(0.5, TripCost.parse(".5", 100.0)!!, 0.0)
        assertEquals(5.0, TripCost.parse("5.", 100.0)!!, 0.0)
    }

    @Test
    fun `a typed number can have Arabic digits and the Arabic decimal sign`() {
        assertEquals(7.5, TripCost.parse("٧٫٥", 100.0)!!, 0.0)
        assertEquals(15.25, TripCost.parse("١٥٫٢٥", 100.0)!!, 0.0)
        assertEquals(7.5, TripCost.parse("٧,٥", 100.0)!!, 0.0)
        assertEquals(7.5, TripCost.parse("٧.٥", 100.0)!!, 0.0)
        // The digits of a Persian keyboard, and the comma of an Arabic one.
        assertEquals(7.5, TripCost.parse("۷٫۵", 100.0)!!, 0.0)
        assertEquals(7.5, TripCost.parse("٧،٥", 100.0)!!, 0.0)
        assertEquals(12.0, TripCost.parse("1٢", 100.0)!!, 0.0)
    }

    @Test
    fun `a text that is no number above 0 gives nothing`() {
        for (text in listOf("", " ", "abc", "1.2.3", "7,5,0", "-5", "0", "0.0", ".", "7 5", "1e3", "٧٫٥ لتر", "NaN")) {
            assertNull("\"$text\"", TripCost.parse(text, 100.0))
        }
    }

    @Test
    fun `a number above its limit gives nothing`() {
        assertEquals(100.0, TripCost.parse("100", 100.0)!!, 0.0)
        assertNull(TripCost.parse("100.1", 100.0))
        assertNull(TripCost.parse("99999999999999999999", 100.0))
    }

    @Test
    fun `the stored form has Latin digits, a point, and no zeros at the end`() {
        assertEquals("7.5", TripCost.stored(7.5))
        assertEquals("15", TripCost.stored(15.0))
        assertEquals("15.25", TripCost.stored(15.25))
        assertEquals("0.125", TripCost.stored(0.1249))
        assertEquals("12500", TripCost.stored(12500.0))
        // What was stored reads back as the same number.
        assertEquals(7.5, TripCost.parse(TripCost.stored(7.5), 100.0)!!, 0.0)
    }

    @Test
    fun `the distance has one decimal below 100 km and none from 100 km`() {
        assertEquals("0.0", TripCost.kilometres(0))
        assertEquals("0.0", TripCost.kilometres(99))
        assertEquals("12.4", TripCost.kilometres(12_400))
        assertEquals("12.4", TripCost.kilometres(12_499))
        assertEquals("99.9", TripCost.kilometres(99_999))
        assertEquals("100", TripCost.kilometres(100_000))
        assertEquals("1234", TripCost.kilometres(1_234_567))
    }

    @Test
    fun `the time is whole minutes, and hours from 60 minutes`() {
        assertEquals(0 to 0, TripCost.hoursAndMinutes(59_999))
        assertEquals(0 to 26, TripCost.hoursAndMinutes(26 * 60_000L + 30_000))
        assertEquals(1 to 0, TripCost.hoursAndMinutes(60 * 60_000L))
        assertEquals(3 to 5, TripCost.hoursAndMinutes(185 * 60_000L))
    }

    @Test
    fun `the currency is the one of the phone's region, in the language of the page`() {
        val egypt = Locale.forLanguageTag("ar-EG")
        assertEquals("EGP", TripCost.currencyName("", egypt, Locale.ENGLISH))
        assertEquals("EGP", TripCost.currencyName("  ", Locale.forLanguageTag("en-EG"), Locale.ENGLISH))
        assertEquals("SAR", TripCost.currencyName("", Locale.forLanguageTag("ar-SA"), Locale.ENGLISH))
    }

    @Test
    fun `a name that the driver typed wins, and it stays short`() {
        val egypt = Locale.forLanguageTag("ar-EG")
        assertEquals("LE", TripCost.currencyName(" LE ", egypt, Locale.ENGLISH))
        assertEquals("جنيه", TripCost.currencyName("جنيه", egypt, Locale.ENGLISH))
        assertEquals("abcdef", TripCost.currencyName("abcdefgh", egypt, Locale.ENGLISH))
    }

    @Test
    fun `a region without a currency gives no name`() {
        assertEquals("", TripCost.currencyName("", Locale.forLanguageTag("ar"), Locale.ENGLISH))
        assertEquals("", TripCost.currencyName("", Locale.forLanguageTag("en-001"), Locale.ENGLISH))
        assertEquals("", TripCost.currencyName("", Locale.forLanguageTag("en-AQ"), Locale.ENGLISH))
    }
}
