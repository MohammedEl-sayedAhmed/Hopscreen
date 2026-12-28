package io.github.mohammedelsayedahmed.hopscreen.carui

import java.util.Locale

/** A widget that an app on the phone offers: the two names in its code, and the two names that a person reads. */
internal data class WidgetOffer(val packageName: String, val className: String, val app: String, val widget: String) {
    /** The stored name of a choice: the text of Android's `ComponentName`. */
    val key get() = "$packageName/$className"

    /** One line for the choice: the app, and the widget when its name says more. */
    val title get() = if (widget.isBlank() || widget.equals(app, ignoreCase = true)) app else "$app, $widget"
}

/**
 * Which widgets show the weather (#262). Android has no category for a weather app, so the names decide: a word for
 * weather in the name of the app or of the widget, as a person reads them or as the code has them. Some weather apps
 * have no such word, so a short list names them. No list is complete: the page on the phone offers all other widgets too.
 */
internal object WeatherWidgets {
    /** The names in the code are English. The names for a person are in the phone's language. */
    private val WORDS = listOf("weather", "forecast", "meteo", "météo", "wetter", "طقس")

    /** Weather apps whose names do not say so. The ids are from their store pages, but for Samsung's own app. */
    private val KNOWN = setOf(
        "com.sec.android.daemonapp", // Samsung Weather
        "com.windyty.android", // Windy.com
        "co.windyapp.android", // Windy.app
        "no.nrk.yr", // Yr
        "cz.ackee.ventusky", // Ventusky
        "widget.dd.com.overdrop.free", // Overdrop
        "com.lucky_apps.RainViewer", // RainViewer
    )

    class Lists(val weather: List<WidgetOffer>, val others: List<WidgetOffer>)

    fun isWeather(offer: WidgetOffer): Boolean =
        offer.packageName in KNOWN || listOf(offer.packageName, offer.className, offer.app, offer.widget).any(::says)

    /** Both lists by app and then by widget, without the widgets of [own], which is this app. */
    fun sort(offers: List<WidgetOffer>, own: String): Lists {
        val (weather, others) = offers.filter { it.packageName != own }.distinctBy { it.key }
            .sortedWith(compareBy({ it.app.lowercase(Locale.ROOT) }, { it.widget.lowercase(Locale.ROOT) }, { it.key }))
            .partition(::isWeather)
        return Lists(weather, others)
    }

    private fun says(name: String): Boolean {
        val small = name.lowercase(Locale.ROOT)
        return WORDS.any { it in small }
    }
}
