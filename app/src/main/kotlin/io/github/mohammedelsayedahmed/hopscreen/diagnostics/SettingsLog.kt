package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * Logs every change to the app's settings with the old and the new value, and where it came
 * from (see [ActivityLog.settingSource]): `user`, `app`, or the source a caller names with
 * [ActivityLog.withSettingSource]. At start it logs every setting's value once.
 * A change of a car test answer is not logged here: its tap line already names the test and the result.
 * The method and the Asr rule of the prayer times are never logged.
 */
object SettingsLog {
    private const val MAX_VALUE = 200

    // SharedPreferences keeps its listeners in a weak map; this field keeps ours alive.
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val known = HashMap<String, Any?>()

    fun start(context: Context) {
        if (listener != null) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val logger = DiagnosticLogger(context, "settings", LogCategory.SETTING)
        known.putAll(prefs.all.filterKeys(::logged))
        logger.log("snapshot (${known.size} settings)")
        known.keys.sorted().forEach { logger.log("  ${describe(it, null, known[it]).removeSuffix(" (set)")}") }
        listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            val source = ActivityLog.settingSource()
            if (key == null) {
                logger.log("all settings cleared, source=$source")
                known.clear()
                return@OnSharedPreferenceChangeListener
            }
            if (CarTests.isAnswerKey(key) || !logged(key)) return@OnSharedPreferenceChangeListener
            val new = p.all[key]
            val old = known[key]
            if (new == null) known.remove(key) else known[key] = new
            logger.log("${describe(key, old, new)}, source=$source")
        }.also { prefs.registerOnSharedPreferenceChangeListener(it) }
    }

    /** False for a setting whose value stays out of every log (#258). */
    internal fun logged(key: String): Boolean = key !in AppSettings.UNLOGGED_KEYS

    /** `key: old -> new`, with long values cut and sets sorted. */
    internal fun describe(key: String, old: Any?, new: Any?): String = when {
        old == null && new != null -> "$key = ${show(new)} (set)"
        new == null -> "$key removed (was ${show(old)})"
        else -> "$key: ${show(old)} -> ${show(new)}"
    }

    private fun show(value: Any?): String {
        val text = when (value) {
            is Set<*> -> value.map { it.toString() }.sorted().joinToString(prefix = "[", postfix = "]")
            is String -> "\"$value\""
            else -> value.toString()
        }
        return if (text.length <= MAX_VALUE) text else text.take(MAX_VALUE) + "…(${text.length} chars)"
    }
}
