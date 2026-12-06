package io.github.mohammedelsayedahmed.hopscreen.update

import org.junit.Assert.assertEquals
import org.junit.Test

class InstallDecisionTest {

    @Test
    fun `the update download with the app on screen opens the installer`() {
        assertEquals(InstallAction.OPEN_INSTALLER, decide(downloadId = 42, pendingId = 42, fileExists = true, appVisible = true))
    }

    @Test
    fun `the update download with the app in the background posts the install notification`() {
        assertEquals(InstallAction.NOTIFY_INSTALL, decide(downloadId = 42, pendingId = 42, fileExists = true, appVisible = false))
    }

    @Test
    fun `a missing file posts the failure notification, on screen or not`() {
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, fileExists = false, appVisible = true))
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, fileExists = false, appVisible = false))
    }

    @Test
    fun `another download is ignored`() {
        assertEquals(InstallAction.IGNORE, decide(7, 42, fileExists = true, appVisible = true))
        assertEquals(InstallAction.IGNORE, decide(7, 42, fileExists = false, appVisible = false))
    }

    @Test
    fun `nothing is installed when no update download is pending`() {
        assertEquals(InstallAction.IGNORE, decide(42, NO_PENDING_DOWNLOAD, fileExists = true, appVisible = true))
        // A broadcast without an id reads -1, which must not match "nothing pending".
        assertEquals(InstallAction.IGNORE, decide(-1, NO_PENDING_DOWNLOAD, fileExists = true, appVisible = false))
    }
}
