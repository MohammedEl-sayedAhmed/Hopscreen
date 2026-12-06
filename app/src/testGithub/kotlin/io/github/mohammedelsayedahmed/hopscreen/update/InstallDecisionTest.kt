package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.DownloadManager
import org.junit.Assert.assertEquals
import org.junit.Test

class InstallDecisionTest {

    @Test
    fun `a successful update download with the file there is checked`() {
        assertEquals(InstallAction.VERIFY, decide(downloadId = 42, pendingId = 42, DownloadState.SUCCESSFUL, fileExists = true))
    }

    @Test
    fun `a download that failed is a failure even if a file is there`() {
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, DownloadState.FAILED, fileExists = true))
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, DownloadState.FAILED, fileExists = false))
        // DownloadManager has no such download any more.
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, DownloadState.UNKNOWN, fileExists = false))
    }

    @Test
    fun `a missing file is a failure`() {
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, DownloadState.SUCCESSFUL, fileExists = false))
    }

    @Test
    fun `a completion broadcast for a download that still runs changes nothing`() {
        // The receiver is exported: another app can send DOWNLOAD_COMPLETE with the right id.
        assertEquals(InstallAction.IGNORE, decide(42, 42, DownloadState.RUNNING, fileExists = true))
        assertEquals(InstallAction.IGNORE, decide(42, 42, DownloadState.RUNNING, fileExists = false))
        assertEquals(InstallAction.IGNORE, decide(42, 42, DownloadState.WAITING, fileExists = true))
    }

    @Test
    fun `a failed question to DownloadManager changes nothing, so the state and the partial file stay`() {
        assertEquals(InstallAction.IGNORE, decide(42, 42, DownloadState.QUERY_FAILED, fileExists = true))
        assertEquals(InstallAction.IGNORE, decide(42, 42, DownloadState.QUERY_FAILED, fileExists = false))
        // "No such download" is a different answer and is a failure of the update.
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, DownloadState.UNKNOWN, fileExists = false))
    }

    @Test
    fun `DownloadManager statuses map to the states`() {
        assertEquals(DownloadState.WAITING, downloadState(DownloadManager.STATUS_PENDING))
        assertEquals(DownloadState.RUNNING, downloadState(DownloadManager.STATUS_RUNNING))
        assertEquals(DownloadState.WAITING, downloadState(DownloadManager.STATUS_PAUSED))
        assertEquals(DownloadState.QUERY_FAILED, downloadState(null))
        assertEquals(DownloadState.SUCCESSFUL, downloadState(DownloadManager.STATUS_SUCCESSFUL))
        assertEquals(DownloadState.FAILED, downloadState(DownloadManager.STATUS_FAILED))
        assertEquals(DownloadState.UNKNOWN, downloadState(-1))
    }

    @Test
    fun `another download is ignored`() {
        assertEquals(InstallAction.IGNORE, decide(7, 42, DownloadState.SUCCESSFUL, fileExists = true))
        assertEquals(InstallAction.IGNORE, decide(7, 42, DownloadState.FAILED, fileExists = false))
    }

    @Test
    fun `nothing is checked when no update download is pending`() {
        assertEquals(InstallAction.IGNORE, decide(42, NO_PENDING_DOWNLOAD, DownloadState.SUCCESSFUL, fileExists = true))
        // A broadcast without an id reads -1, which must not match "nothing pending".
        assertEquals(InstallAction.IGNORE, decide(-1, NO_PENDING_DOWNLOAD, DownloadState.SUCCESSFUL, fileExists = true))
    }
}
