package io.github.mohammedelsayedahmed.hopscreen.update

/** What to do when DownloadManager reports that a download ended. */
internal enum class InstallAction {
    /** Not the update download. Do nothing. */
    IGNORE,

    /** The download succeeded and the file is there. Move it to private storage and check it ([checkApk]). */
    VERIFY,

    /** The download failed or the file is missing. */
    NOTIFY_FAILED,
}

/** [pendingId] is [NO_PENDING_DOWNLOAD] when no update download is waiting. */
internal const val NO_PENDING_DOWNLOAD = -1L

/** [successful] is DownloadManager's `STATUS_SUCCESSFUL` for this download. */
internal fun decide(downloadId: Long, pendingId: Long, successful: Boolean, fileExists: Boolean): InstallAction = when {
    pendingId == NO_PENDING_DOWNLOAD || downloadId != pendingId -> InstallAction.IGNORE
    !successful || !fileExists -> InstallAction.NOTIFY_FAILED
    else -> InstallAction.VERIFY
}
