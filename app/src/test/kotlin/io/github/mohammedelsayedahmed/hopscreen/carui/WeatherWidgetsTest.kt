package io.github.mohammedelsayedahmed.hopscreen.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherWidgetsTest {

    private fun offer(packageName: String, className: String = "$packageName.Provider", app: String = "App", widget: String = "Widget") =
        WidgetOffer(packageName, className, app, widget)

    @Test
    fun `a widget is a weather widget when one of its four names says so`() {
        assertTrue(WeatherWidgets.isWeather(offer("org.example.weather")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", className = "org.example.sky.WeatherWidgetProvider")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", app = "Sky Weather")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", widget = "5-day forecast")))
        assertFalse(WeatherWidgets.isWeather(offer("org.example.notes", app = "Notes", widget = "Quick note")))
    }

    @Test
    fun `the word counts in capital letters, in Arabic and in three more languages`() {
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", app = "WEATHER NOW")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", widget = "الطقس")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", app = "Météo locale")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", app = "Meteo")))
        assertTrue(WeatherWidgets.isWeather(offer("org.example.sky", app = "Wetter")))
    }

    @Test
    fun `a known weather app counts without the word`() {
        for (known in listOf("com.sec.android.daemonapp", "com.windyty.android", "no.nrk.yr")) {
            assertTrue(known, WeatherWidgets.isWeather(offer(known, className = "x.Provider", app = "Sky", widget = "Now")))
        }
    }

    @Test
    fun `the lists hold each widget once, sorted by app and widget, and never Hopscreen's own`() {
        val own = "io.example.own"
        val lists = WeatherWidgets.sort(
            listOf(
                offer("org.example.notes", app = "Notes", widget = "Quick note"),
                offer("org.example.weather", className = "b", app = "Zenith Weather", widget = "Small"),
                offer("org.example.weather", className = "a", app = "Zenith Weather", widget = "Large"),
                offer("org.example.clock", app = "alarm", widget = "Clock"),
                offer("org.example.sky", app = "Sky Weather", widget = "Today"),
                offer(own, app = "Own weather", widget = "Weather"),
            ),
            own,
        )
        assertEquals(listOf("Sky Weather" to "Today", "Zenith Weather" to "Large", "Zenith Weather" to "Small"), lists.weather.map { it.app to it.widget })
        assertEquals(listOf("alarm", "Notes"), lists.others.map { it.app })
    }

    @Test
    fun `the stored name is the one that Android gives a widget`() {
        assertEquals("org.example.weather/org.example.weather.Provider", offer("org.example.weather").key)
    }

    @Test
    fun `the line of a choice names the app, and the widget only when it says more`() {
        assertEquals("Sky Weather", offer("a", app = "Sky Weather", widget = "Sky Weather").title)
        assertEquals("Sky Weather", offer("a", app = "Sky Weather", widget = "sky weather").title)
        assertEquals("Sky Weather", offer("a", app = "Sky Weather", widget = " ").title)
        assertEquals("Sky Weather, Today", offer("a", app = "Sky Weather", widget = "Today").title)
    }
}
