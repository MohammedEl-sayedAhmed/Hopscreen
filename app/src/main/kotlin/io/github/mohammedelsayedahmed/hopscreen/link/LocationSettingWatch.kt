package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.SharedPreferences
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * Watches "Send location to the car" for one car session (#3, AgDR-0017), so turning it off stops the
 * location updates at once. [start] registers the listener, a change of the setting calls [settingChanged],
 * and [end] removes the listener and then calls [stop].
 */
internal class LocationSettingWatch(
    private val prefs: () -> SharedPreferences,
    private val settingChanged: () -> Unit,
    private val stop: () -> Unit,
) {
    // SharedPreferences keeps its listeners in a weak map; this field keeps ours alive for the session.
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun start() {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AppSettings.KEY_SEND_LOCATION_TO_CAR) settingChanged()
        }
        listener = l
        prefs().registerOnSharedPreferenceChangeListener(l)
    }

    fun end() {
        listener?.let { prefs().unregisterOnSharedPreferenceChangeListener(it) }
        listener = null
        stop()
    }
}
