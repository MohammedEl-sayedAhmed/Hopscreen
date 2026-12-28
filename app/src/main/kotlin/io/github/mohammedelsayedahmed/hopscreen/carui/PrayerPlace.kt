package io.github.mohammedelsayedahmed.hopscreen.carui

/** Where the phone was. Not a data class: its text must not hold the place, because a log could print it. */
internal class GeoPlace(val latitude: Double, val longitude: Double)

/**
 * The last place that Android gave, for the prayer times. While the phone is locked or another app is in front, Android
 * can refuse the place, and that is the normal state of a drive. The place lives only here, in the app's process.
 */
internal class PrayerPlace {
    @Volatile
    private var last: GeoPlace? = null

    /** The place that [ask] gives now, or else the last one. While the prayer times are not [on], nobody asks and nothing stays. */
    fun read(on: () -> Boolean, ask: () -> GeoPlace?): GeoPlace? {
        if (!on()) {
            forget()
            return null
        }
        ask()?.let { last = it }
        // The driver can turn them off while Android answers.
        if (!on()) forget()
        return last
    }

    fun forget() {
        last = null
    }

    companion object {
        val shared = PrayerPlace()
    }
}
