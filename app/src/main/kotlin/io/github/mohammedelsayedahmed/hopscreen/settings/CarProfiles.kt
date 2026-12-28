package io.github.mohammedelsayedahmed.hopscreen.settings

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Named snapshots of the video/AA settings that actually vary per car
 * (screen shape, resolution, DPI, fill mode, bitrate, audio routing) --
 * multi-car management from claude/roadmap.md's feasibility check, scoped
 * down to "save/load a settings snapshot by name" rather than a full
 * per-car device/connection registry, which this app has no concept of
 * (CarbitLink doesn't identify *which* car is connected, just that one is).
 */
object CarProfiles {
    private const val PREFS_FILE = "car_profiles"

    /** Keys worth remembering per car; everything else in Settings is phone-wide, not car-specific. */
    internal val PROFILE_KEYS = listOf(
        "car_orientation",
        "video_resolution_mode",
        "video_resolution_custom_width",
        "video_resolution_custom_height",
        "video_frame_rate",
        "video_bitrate_kbps",
        "video_dpi_auto",
        "video_dpi_manual",
        AppSettings.KEY_UI_SIZE,
        "aa_fill_mode",
        "aa_auto_crop",
        "aa_picture_size",
        "aa_audio_route",
    )

    private fun store(context: Context) = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
    private fun logger(context: Context) = io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger(context, "car-profiles")

    fun listProfiles(context: Context): List<String> =
        store(context).all.keys.sorted()

    fun saveProfile(context: Context, name: String) {
        if (name.isBlank()) return
        val snapshot = JSONObject()
        for ((key, value) in snapshotValues(PreferenceManagerCompat.default(context))) snapshot.put(key, value)
        store(context).edit().putString(name.trim(), snapshot.toString()).apply()
        // The name is typed text, so the log gets only its length.
        logger(context).log("saved profile (name ${name.trim().length} chars): $snapshot")
    }

    /**
     * The value in effect for every profile key: the stored value, or the default that the
     * settings readers use when nothing is stored. A settings screen stores a value only when the
     * user changes it, so a profile must not depend on a stored value being there.
     */
    internal fun snapshotValues(prefs: SharedPreferences): Map<String, Any> {
        val stored = prefs.all
        val values = LinkedHashMap<String, Any>()
        for (key in PROFILE_KEYS) {
            val default = AppSettings.PROFILE_DEFAULTS.getValue(key)
            values[key] = when (val value = stored[key]) {
                null -> default
                is Boolean, is String -> value
                else -> value.toString()
            }
        }
        return values
    }

    /**
     * Writes the values that [snapshot] holds. A key missing from it (a profile from an older version) is left
     * as it is. Only the size differs: a profile from before that key loads with the default size.
     */
    internal fun restoreValues(snapshot: Map<String, Any>, editor: SharedPreferences.Editor) {
        for (key in PROFILE_KEYS) {
            when (val value = snapshot[key] ?: continue) {
                is Boolean -> editor.putBoolean(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        if (snapshot.isNotEmpty() && AppSettings.KEY_UI_SIZE !in snapshot) {
            editor.putString(AppSettings.KEY_UI_SIZE, AppSettings.PROFILE_DEFAULTS.getValue(AppSettings.KEY_UI_SIZE).toString())
        }
    }

    /** Returns false if [name] isn't a saved profile. */
    fun loadProfile(context: Context, name: String): Boolean {
        val json = store(context).getString(name, null) ?: return false
        val snapshot = JSONObject(json)
        val values = HashMap<String, Any>()
        for (key in PROFILE_KEYS) if (snapshot.has(key)) values[key] = snapshot.get(key)
        val editor = PreferenceManagerCompat.default(context).edit()
        restoreValues(values, editor)
        editor.apply()
        logger(context).log("loaded profile (name ${name.length} chars): $snapshot")
        return true
    }

    fun deleteProfile(context: Context, name: String) {
        store(context).edit().remove(name).apply()
        logger(context).log("deleted profile (name ${name.length} chars)")
    }
}

/** Thin wrapper so CarProfiles doesn't need an androidx.preference import for one call. */
private object PreferenceManagerCompat {
    fun default(context: Context) = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
}
