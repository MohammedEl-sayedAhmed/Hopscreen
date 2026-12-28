package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * AA has no mid-session resolution/DPI renegotiation (CONFIRMED -- see
 * claude/roadmap.md's updated research notes citing mrmees/open-android-auto's
 * own protocol docs): changing resolution, orientation, frame rate or DPI
 * requires tearing the session down and reconnecting. [CarSession] sets
 * [onVideoSettingsChanged] while an AA session is active and clears it when
 * not, so the Advanced screens can trigger an automatic
 * reconnect without either side needing a direct reference to the other
 * (there's no app-wide singleton for the active `CarSession`).
 */
object AaReconnectBus {
    @Volatile
    var onVideoSettingsChanged: (() -> Unit)? = null

    private var waits = false

    /**
     * Runs [write], which changes a setting on the car's screen (#263). The change counts at the next connection, also
     * while a page of the phone app is open that would reconnect now. Main thread only: Android then calls the
     * listeners of the settings inside [write].
     */
    fun atNextConnection(write: () -> Unit) {
        waits = true
        try {
            write()
        } finally {
            waits = false
        }
    }

    /** True when a change of the setting [key] asks for a new session now. */
    fun reconnectsFor(key: String?): Boolean = !waits && key in AppSettings.VIDEO_SETTING_KEYS
}
