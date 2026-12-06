package io.github.mohammedelsayedahmed.hopscreen.update

import org.junit.Assert.assertEquals
import org.junit.Test

class InstallDecisionTest {

    @Test
    fun `a successful update download with the file there is checked`() {
        assertEquals(InstallAction.VERIFY, decide(downloadId = 42, pendingId = 42, successful = true, fileExists = true))
    }

    @Test
    fun `a download that did not succeed is a failure even if a file is there`() {
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, successful = false, fileExists = true))
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, successful = false, fileExists = false))
    }

    @Test
    fun `a missing file is a failure`() {
        assertEquals(InstallAction.NOTIFY_FAILED, decide(42, 42, successful = true, fileExists = false))
    }

    @Test
    fun `another download is ignored`() {
        assertEquals(InstallAction.IGNORE, decide(7, 42, successful = true, fileExists = true))
        assertEquals(InstallAction.IGNORE, decide(7, 42, successful = false, fileExists = false))
    }

    @Test
    fun `nothing is checked when no update download is pending`() {
        assertEquals(InstallAction.IGNORE, decide(42, NO_PENDING_DOWNLOAD, successful = true, fileExists = true))
        // A broadcast without an id reads -1, which must not match "nothing pending".
        assertEquals(InstallAction.IGNORE, decide(-1, NO_PENDING_DOWNLOAD, successful = true, fileExists = true))
    }
}
