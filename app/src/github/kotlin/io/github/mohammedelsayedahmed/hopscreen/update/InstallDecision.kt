package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.DownloadManager

/** What to do when DownloadManager reports that a download ended. */
internal enum class InstallAction {
    /** Not the update download, or a download that has not ended. Do nothing. */
    IGNORE,

    /** The download succeeded and the file is there. Move it to private storage and check it ([checkApk]). */
    VERIFY,

    /** The download failed or the file is missing. */
    NOTIFY_FAILED,
}

/** DownloadManager's status of one download, reduced to what the update flow needs. */
internal enum class DownloadState {
    /** Transferring data. */
    RUNNING,

    /** Queued or paused, for example while it waits for an unmetered network. */
    WAITING,
    SUCCESSFUL,
    FAILED,

    /** DownloadManager has no such download. */
    UNKNOWN,

    /** The question to DownloadManager failed. Nothing is known, so nothing may change. */
    QUERY_FAILED,
}

/** [status] is a `DownloadManager.STATUS_*` value, -1 when DownloadManager has no such download, or null when the query failed. */
internal fun downloadState(status: Int?): DownloadState = when (status) {
    null -> DownloadState.QUERY_FAILED
    DownloadManager.STATUS_RUNNING -> DownloadState.RUNNING
    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> DownloadState.WAITING
    DownloadManager.STATUS_SUCCESSFUL -> DownloadState.SUCCESSFUL
    DownloadManager.STATUS_FAILED -> DownloadState.FAILED
    else -> DownloadState.UNKNOWN
}

/** [pendingId] is [NO_PENDING_DOWNLOAD] when no update download is waiting. */
internal const val NO_PENDING_DOWNLOAD = -1L

/**
 * The receiver is exported, so any app can send a completion broadcast. It counts only when the id is the
 * pending one and DownloadManager says the download ended: a broadcast for a download that still runs, or a failed question to DownloadManager, changes nothing.
 */
internal fun decide(downloadId: Long, pendingId: Long, state: DownloadState, fileExists: Boolean): InstallAction = when {
    pendingId == NO_PENDING_DOWNLOAD || downloadId != pendingId -> InstallAction.IGNORE
    state == DownloadState.RUNNING || state == DownloadState.WAITING || state == DownloadState.QUERY_FAILED -> InstallAction.IGNORE
    state != DownloadState.SUCCESSFUL || !fileExists -> InstallAction.NOTIFY_FAILED
    else -> InstallAction.VERIFY
}
