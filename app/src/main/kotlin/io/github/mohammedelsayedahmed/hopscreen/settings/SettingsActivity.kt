package io.github.mohammedelsayedahmed.hopscreen.settings

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.R
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        ActivityLog.tap("advanced.up")
        finish()
        return true
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms io.github.mohammedelsayedahmed.hopscreen.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
            "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
            "aa_auto_crop", "video_downscale_720p",
        )
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                updateDpiSummary()
                val reconnect = io.github.mohammedelsayedahmed.hopscreen.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(requireContext(), "Reconnecting Android Auto with the new setting…", Toast.LENGTH_SHORT).show()
                    reconnect()
                }
            }
        }

        override fun onResume() {
            super.onResume()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(io.github.mohammedelsayedahmed.hopscreen.R.xml.root_preferences, rootKey)
            updateDpiSummary()

            findPreference<Preference>("developer_tools")?.setOnPreferenceClickListener { // tap logged by logTaps()
                startActivity(Intent(requireContext(), io.github.mohammedelsayedahmed.hopscreen.diagnostics.DeveloperToolsActivity::class.java))
                true
            }
            findPreference<Preference>("car_profiles")?.setOnPreferenceClickListener { // tap logged by logTaps()
                showCarProfilesDialog()
                true
            }
            findPreference<Preference>("check_for_updates_now")?.setOnPreferenceClickListener { // tap logged by logTaps()
                io.github.mohammedelsayedahmed.hopscreen.update.UpdateChecker.checkNow(requireContext(), manual = true)
                true
            }
            logTaps(preferenceScreen)
        }

        /** Logs a tap on every row of [group], before the row's own action. Value changes are logged by SettingsLog. */
        private fun logTaps(group: androidx.preference.PreferenceGroup) {
            for (i in 0 until group.preferenceCount) {
                val pref = group.getPreference(i)
                val own = pref.onPreferenceClickListener
                pref.setOnPreferenceClickListener { p ->
                    ActivityLog.tap("advanced.${p.key ?: "row$i"}")
                    own?.onPreferenceClick(p) ?: false
                }
                if (pref is androidx.preference.PreferenceGroup) logTaps(pref)
            }
        }

        private fun showCarProfilesDialog() {
            val context = requireContext()
            val profiles = CarProfiles.listProfiles(context)
            val items = (profiles + "+ Save current settings as...").toTypedArray()
            ActivityLog.dialog("car_profiles")
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle("Car profiles")
                .setItems(items) { _, index ->
                    ActivityLog.dialog("car_profiles", if (index == profiles.size) "save_new" else "profile${index + 1}")
                    if (index == profiles.size) {
                        promptSaveProfile()
                    } else {
                        showProfileActionsDialog(profiles[index])
                    }
                }
                .setNegativeButton("Close") { _, _ -> ActivityLog.dialog("car_profiles", "close") }
                .setOnCancelListener { ActivityLog.dialog("car_profiles", "cancel") }
                .show()
        }

        private fun promptSaveProfile() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply { hint = "e.g. My Car" }
            // The dialog's own side margins, so the field lines up with the title.
            val side = (24 * resources.displayMetrics.density).toInt()
            val field = android.widget.FrameLayout(context).apply {
                setPadding(side, 0, side, 0)
                addView(input)
            }
            ActivityLog.dialog("save_profile")
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle("Save current settings as")
                .setView(field)
                .setPositiveButton("Save") { _, _ ->
                    // The name is typed text, so only its length goes to the log.
                    ActivityLog.dialog("save_profile", "save name_length=${input.text.trim().length}")
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        CarProfiles.saveProfile(context, name)
                        Toast.makeText(context, "Saved \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel") { _, _ -> ActivityLog.dialog("save_profile", "cancel") }
                .setOnCancelListener { ActivityLog.dialog("save_profile", "cancel") }
                .show()
        }

        private fun showProfileActionsDialog(name: String) {
            val context = requireContext()
            ActivityLog.dialog("profile_actions")
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(name)
                .setItems(arrayOf("Load", "Delete")) { _, which ->
                    ActivityLog.dialog("profile_actions", if (which == 0) "load" else "delete")
                    if (which == 0) {
                        ActivityLog.withSettingSource("car profile") { CarProfiles.loadProfile(context, name) }
                        Toast.makeText(context, context.getString(R.string.settings_profile_loaded, name), Toast.LENGTH_SHORT).show()
                    } else {
                        CarProfiles.deleteProfile(context, name)
                        Toast.makeText(context, "Deleted \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel") { _, _ -> ActivityLog.dialog("profile_actions", "cancel") }
                .setOnCancelListener { ActivityLog.dialog("profile_actions", "cancel") }
                .show()
        }

        /**
         * Shows the actual computed density value so the owner can see what's
         * really being sent while calibrating manually -- empirically (not
         * the simple dp=px*density/160 model originally assumed), a HIGHER
         * declared density makes AA's UI look SMALLER on a real car screen,
         * confirmed from live testing. No confirmed correct target value
         * yet, so this doesn't change the formula, just makes the current
         * number visible instead of hidden.
         */
        private fun updateDpiSummary() {
            val context = requireContext()
            val config = io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery.configFromSettings(context)
            findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.summary =
                "Scale density to the chosen resolution (currently sending density=${config.density})"
            findPreference<Preference>("video_dpi_manual")?.summary =
                "Only used when auto-detect is off (currently sending density=${config.density})"
        }
    }
}
