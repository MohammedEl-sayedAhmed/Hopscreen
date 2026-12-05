package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context

/**
 * The one place screens and controls log what the user does. Every call writes one `UI` line
 * into the shared timeline (see [DiagnosticLogger]), with a stable name such as
 * `home.open_android_auto` that does not change with the language or the layout.
 * Never pass typed text or other personal data as a name or a detail.
 */
object ActivityLog {
    // Holds the application context only (see init), so it outlives no screen.
    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile private var logger: DiagnosticLogger? = null
    @Volatile private var lastTapNanos = Long.MIN_VALUE
    @Volatile private var settingsScreenInFront = false
    @Volatile private var explicitSource: String? = null
    private const val TAP_WINDOW_NANOS = 3_000_000_000L

    fun init(context: Context) {
        if (logger == null) logger = DiagnosticLogger(context.applicationContext, "ui", LogCategory.UI)
    }

    /** A tap on a button, row, switch, chip, link or menu item. */
    fun tap(name: String, detail: String = "") {
        lastTapNanos = System.nanoTime()
        ui("tap $name", detail)
    }

    /** A screen opened inside an activity (Compose navigation). */
    fun screen(name: String) = ui("screen $name")

    /** A dialog shown, or the button that closed it. */
    fun dialog(name: String, answer: String? = null) = ui(if (answer == null) "dialog $name shown" else "dialog $name answer=$answer")

    /** An activity of this app opened, came to the front or left it. [editsSettings] marks the Advanced screen. */
    internal fun activityCreated(name: String, restored: Boolean) = ui("activity $name created restored=$restored")
    internal fun activityResumed(name: String, editsSettings: Boolean) {
        if (editsSettings) settingsScreenInFront = true
        ui("activity $name resumed")
    }
    internal fun activityPaused(name: String, editsSettings: Boolean) {
        if (editsSettings) settingsScreenInFront = false
        ui("activity $name paused")
    }
    internal fun appVisible(visible: Boolean) = ui(if (visible) "app foreground" else "app background")

    /**
     * Runs [block] with [source] as the source of every setting change it makes (for example
     * `one-time move` or `car profile`). Use it on the main thread only: Android calls the change
     * listener there, at once for a change made on the main thread and later for any other.
     */
    fun <T> withSettingSource(source: String, block: () -> T): T {
        val before = explicitSource
        explicitSource = source
        try {
            return block()
        } finally {
            explicitSource = before
        }
    }

    /**
     * `user` while the Advanced screen is in front (its switches change the value before the tap
     * reaches the log) or up to 3 s after a logged tap; else `app`. A source set with
     * [withSettingSource] wins.
     */
    internal fun settingSource(): String {
        explicitSource?.let { return it }
        val recentTap = lastTapNanos != Long.MIN_VALUE && System.nanoTime() - lastTapNanos < TAP_WINDOW_NANOS
        return if (settingsScreenInFront || recentTap) "user" else "app"
    }

    private fun ui(event: String, detail: String = "") {
        logger?.log(if (detail.isEmpty()) event else "$event $detail")
    }
}

/** Wraps [action] so it first logs a tap on [name]. For `onClick` parameters. */
fun tracked(name: String, detail: String = "", action: () -> Unit): () -> Unit = {
    ActivityLog.tap(name, detail)
    action()
}
