package io.github.mohammedelsayedahmed.hopscreen.carscreen

import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import kotlinx.coroutines.flow.MutableStateFlow

/** The screen sizes that the checks use for our own pages. Each one has a layout. */
internal val SCREENS = listOf(1760 to 720, 1280 to 720, 1024 to 600, 800 to 480)

/** One screen size with a language and with day or night. */
internal class Look(val width: Int, val height: Int, val language: String, val night: Boolean) {
    val arabic get() = language.startsWith("ar")

    /** For the name of a picture, such as "en-day". */
    val name get() = "${language.take(2)}-${if (night) "night" else "day"}"

    override fun toString() = "$name on $width x $height"
}

/**
 * Runs [what] in the looks in which a person must see a page of ours: all sizes by day in English, and the wide and one
 * narrow size also by night and in Arabic. [what] opens its car screen and then calls [nightLook].
 */
internal fun Bench.inEachLook(what: Bench.(Look) -> Unit) {
    val two = listOf(1760 to 720, 1024 to 600)
    phone.setLanguage(ENGLISH)
    for ((width, height) in SCREENS) what(Look(width, height, ENGLISH, night = false))
    for ((width, height) in two) what(Look(width, height, ENGLISH, night = true))
    phone.setLanguage(ARABIC)
    for ((width, height) in two) what(Look(width, height, ARABIC, night = false))
    phone.setLanguage(ENGLISH)
}

/**
 * The colours of day or night, for the car screen that is open now. Without a location, the app knows neither, and a new
 * car screen forgets the last answer.
 */
@Suppress("UNCHECKED_CAST")
internal fun nightLook(night: Boolean) {
    val latest = NightMode::class.java.getDeclaredField("latest").apply { isAccessible = true }.get(NightMode) as MutableStateFlow<Boolean?>
    latest.value = night
}

internal const val ENGLISH = "en-US"
internal const val ARABIC = "ar-EG"
