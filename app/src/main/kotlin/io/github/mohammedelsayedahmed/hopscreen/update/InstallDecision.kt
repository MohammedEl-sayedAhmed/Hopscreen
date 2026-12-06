package io.github.mohammedelsayedahmed.hopscreen.update

/** What to do when DownloadManager reports that a download ended. */
internal enum class InstallAction {
    /** Not the update download. Do nothing. */
    IGNORE,

    /** The app is on screen. Start the system installer at once. */
    OPEN_INSTALLER,

    /** The app is in the background. Android 10+ blocks an activity start, so post a "Tap to install" notification. */
    NOTIFY_INSTALL,

    /** The APK is missing. Post an "Update download failed" notification. */
    NOTIFY_FAILED,
}

/** [pendingId] is [NO_PENDING_DOWNLOAD] when no update download is waiting. */
internal const val NO_PENDING_DOWNLOAD = -1L

internal fun decide(downloadId: Long, pendingId: Long, fileExists: Boolean, appVisible: Boolean): InstallAction = when {
    pendingId == NO_PENDING_DOWNLOAD || downloadId != pendingId -> InstallAction.IGNORE
    !fileExists -> InstallAction.NOTIFY_FAILED
    appVisible -> InstallAction.OPEN_INSTALLER
    else -> InstallAction.NOTIFY_INSTALL
}
