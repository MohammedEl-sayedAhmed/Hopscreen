package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {

    // ---- the car session ----

    private fun snapshot(link: CarLink = CarLink.NONE, phase: ConnectionPhase = ConnectionPhase.DISCONNECTED, wireless: WirelessPhase = WirelessPhase.IDLE) =
        ConnectionSnapshot(link = link, phase = phase, wireless = wireless)

    @Test
    fun `no car session when nothing is connected`() {
        assertFalse(isCarSessionActive(snapshot()))
        assertFalse(isCarSessionActive(snapshot(wireless = WirelessPhase.NOT_FOUND)))
        assertFalse(isCarSessionActive(snapshot(phase = ConnectionPhase.ERROR)))
    }

    @Test
    fun `a cable session counts from the start`() {
        assertTrue(isCarSessionActive(snapshot(link = CarLink.CABLE)))
        assertTrue(isCarSessionActive(snapshot(link = CarLink.CABLE, phase = ConnectionPhase.STREAMING)))
    }

    @Test
    fun `a wireless session counts while it searches, connects and streams`() {
        assertTrue(isCarSessionActive(snapshot(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING)))
        assertTrue(isCarSessionActive(snapshot(link = CarLink.WIRELESS, wireless = WirelessPhase.CONNECTING)))
        assertTrue(isCarSessionActive(snapshot(link = CarLink.WIRELESS, phase = ConnectionPhase.STREAMING)))
    }

    @Test
    fun `a connected phase counts even if the link is not set`() {
        assertTrue(isCarSessionActive(snapshot(phase = ConnectionPhase.ATTACHED)))
        assertTrue(isCarSessionActive(snapshot(phase = ConnectionPhase.RECONNECTING)))
    }

    @Test
    fun `nothing is shown or started during a car session`() {
        // The user asked or not, the app on screen or not: a session holds every offer back.
        for (manual in listOf(true, false)) for (visible in listOf(true, false)) {
            assertEquals(OfferAction.WAIT_FOR_SESSION, offerAction(manual, visible, sessionActive = true))
        }
    }

    @Test
    fun `after the session the update is offered`() {
        assertEquals(OfferAction.NOTIFY_INSTALL, offerAction(manual = false, appVisible = true, sessionActive = false))
        assertEquals(OfferAction.NOTIFY_INSTALL, offerAction(manual = false, appVisible = false, sessionActive = false))
        assertEquals(OfferAction.NOTIFY_INSTALL, offerAction(manual = true, appVisible = false, sessionActive = false))
        assertEquals(OfferAction.OPEN_INSTALLER, offerAction(manual = true, appVisible = true, sessionActive = false))
    }

    // ---- the network ----

    @Test
    fun `the background download waits for an unmetered network and a manual one may use any`() {
        assertEquals(DownloadNetwork.UNMETERED, downloadNetwork(manual = false))
        assertEquals(DownloadNetwork.ANY, downloadNetwork(manual = true))
    }

    // ---- what to do with a found version ----

    private val idle = UpdateState(pendingVersion = null, ready = null, rejectedVersion = null)

    @Test
    fun `a new version is downloaded`() {
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.1", idle, manual = false))
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.1", idle, manual = true))
    }

    @Test
    fun `a version that is stored is offered again, not downloaded again`() {
        val ready = idle.copy(ready = ReadyUpdate("1.0.1", preview = false, notified = true))
        assertEquals(OfferPlan.OFFER_READY, planOffer("1.0.1", ready, manual = false))
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.2", ready, manual = false))
    }

    @Test
    fun `a download that runs is not started twice`() {
        assertEquals(OfferPlan.WAIT_FOR_DOWNLOAD, planOffer("1.0.1", idle.copy(pendingVersion = "1.0.1"), manual = false))
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.2", idle.copy(pendingVersion = "1.0.1"), manual = false))
    }

    @Test
    fun `Check now replaces a Wi-Fi-only download of the same version that waits`() {
        val waiting = idle.copy(pendingVersion = "1.0.1", pendingManual = false, pendingState = DownloadState.WAITING)
        assertEquals(OfferPlan.REPLACE_DOWNLOAD, planOffer("1.0.1", waiting, manual = true))
        // The background check leaves it alone.
        assertEquals(OfferPlan.WAIT_FOR_DOWNLOAD, planOffer("1.0.1", waiting, manual = false))
        // A download that the user already started is not started again.
        assertEquals(OfferPlan.WAIT_FOR_DOWNLOAD, planOffer("1.0.1", idle.copy(pendingVersion = "1.0.1", pendingManual = true), manual = true))
        // Another version is a new download (the old one is removed when it starts).
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.2", waiting, manual = true))
    }

    @Test
    fun `a download that transfers data is never restarted by Check now`() {
        // The status of the stored download decides. Queued and paused wait for Wi-Fi. Running moves data.
        for (state in DownloadState.entries) {
            val pending = idle.copy(pendingVersion = "1.0.1", pendingManual = false, pendingState = state)
            val expected = if (state == DownloadState.WAITING) OfferPlan.REPLACE_DOWNLOAD else OfferPlan.WAIT_FOR_DOWNLOAD
            assertEquals(state.name, expected, planOffer("1.0.1", pending, manual = true))
            assertEquals(state.name, OfferPlan.WAIT_FOR_DOWNLOAD, planOffer("1.0.1", pending, manual = false))
        }
    }

    @Test
    fun `a version rejected for its size is not downloaded again each day`() {
        assertTrue(apkSizeProblem(MAX_APK_BYTES + 1) != null)
        val rejected = idle.copy(rejectedVersion = "1.0.1")
        assertEquals(OfferPlan.SKIP_REJECTED, planOffer("1.0.1", rejected, manual = false))
    }

    @Test
    fun `a version that failed the APK checks is not downloaded again each day`() {
        val rejected = idle.copy(rejectedVersion = "1.0.1-preview.3")
        assertEquals(OfferPlan.SKIP_REJECTED, planOffer("1.0.1-preview.3", rejected, manual = false))
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.1-preview.3", rejected, manual = true))
        assertEquals(OfferPlan.DOWNLOAD, planOffer("1.0.1-preview.4", rejected, manual = false))
    }

    @Test
    fun `a stored update that is installed or older is stale`() {
        assertTrue(isStale("1.0.1", "1.0.1"))
        assertTrue(isStale("1.0.1", "1.0.2"))
        assertTrue(isStale("1.0.1-preview.3", "1.0.1"))
        assertFalse(isStale("1.0.2", "1.0.1"))
        assertFalse(isStale("1.0.1", "1.0.1-preview.3"))
        assertTrue(isStale("not a version", "1.0.0"))
    }

    // ---- the daily job ----

    @Test
    fun `the job is scheduled when the setting is on and none exists`() {
        assertEquals(JobAction.SCHEDULE, jobAction(autoCheck = true, pending = false, current = false))
    }

    @Test
    fun `an existing current job is kept, so scheduling twice does nothing`() {
        assertEquals(JobAction.KEEP, jobAction(autoCheck = true, pending = true, current = true))
    }

    @Test
    fun `an outdated job is replaced`() {
        assertEquals(JobAction.SCHEDULE, jobAction(autoCheck = true, pending = true, current = false))
    }

    @Test
    fun `turning the setting off cancels the job`() {
        assertEquals(JobAction.CANCEL, jobAction(autoCheck = false, pending = true, current = true))
        assertEquals(JobAction.CANCEL, jobAction(autoCheck = false, pending = true, current = false))
        assertEquals(JobAction.NOTHING, jobAction(autoCheck = false, pending = false, current = false))
    }

    // ---- the job spec ----

    private val service = "io.github.mohammedelsayedahmed.hopscreen/.update.UpdateJobService"

    @Test
    fun `a pending job with the same service and spec version is the same job`() {
        assertNull(jobMismatch(hasPending = true, service = service, wantedService = service, specVersion = 1, wantedSpecVersion = 1))
    }

    @Test
    fun `a missing job, another service or another spec version is a mismatch with a reason`() {
        assertEquals("no pending job", jobMismatch(false, null, service, null, 1))
        assertTrue(jobMismatch(true, ".other.Service", service, 1, 1)!!.startsWith("service differs"))
        assertTrue(jobMismatch(true, service, service, null, 1)!!.startsWith("the job has no spec version"))
        assertTrue(jobMismatch(true, service, service, 1, 2)!!.startsWith("spec version differs (found 1, wanted 2)"))
    }

    @Test
    fun `a same job is kept on every start, a job from an older build is replaced once`() {
        val same = jobMismatch(true, service, service, 1, 1) == null
        assertEquals(JobAction.KEEP, jobAction(autoCheck = true, pending = true, current = same))
        val older = jobMismatch(true, service, service, null, 1) == null
        assertEquals(JobAction.SCHEDULE, jobAction(autoCheck = true, pending = true, current = older))
    }

    // ---- the check at app start ----

    @Test
    fun `the app start runs a check unless the setting is off or a new job was just scheduled`() {
        assertEquals(AppStartCheck.RUN, appStartCheck(autoCheck = true, scheduledNow = false))
        assertEquals(AppStartCheck.LEAVE_TO_JOB, appStartCheck(autoCheck = true, scheduledNow = true))
        assertEquals(AppStartCheck.NONE, appStartCheck(autoCheck = false, scheduledNow = false))
        assertEquals(AppStartCheck.NONE, appStartCheck(autoCheck = false, scheduledNow = true))
    }

    // ---- the ETag ----

    @Test
    fun `the stored ETag is sent only while its list is stored`() {
        assertEquals("W/\"abc\"", conditionalEtag("W/\"abc\"", "[]"))
        assertNull(conditionalEtag("W/\"abc\"", null))
        assertNull(conditionalEtag(null, "[]"))
        assertNull(conditionalEtag("  ", "[]"))
    }

    @Test
    fun `an answer is fresh, unchanged or a failure`() {
        assertEquals(ReleaseAnswer.FRESH, releaseAnswer(200, sentEtag = false))
        assertEquals(ReleaseAnswer.FRESH, releaseAnswer(200, sentEtag = true))
        assertEquals(ReleaseAnswer.UNCHANGED, releaseAnswer(304, sentEtag = true))
        // A 304 to a request without If-None-Match has no list to use.
        assertEquals(ReleaseAnswer.FAILED, releaseAnswer(304, sentEtag = false))
        assertEquals(ReleaseAnswer.FAILED, releaseAnswer(404, sentEtag = true))
        assertEquals(ReleaseAnswer.FAILED, releaseAnswer(403, sentEtag = false))
        assertEquals(ReleaseAnswer.FAILED, releaseAnswer(500, sentEtag = true))
    }

    // ---- an unreadable newest tag ----

    private fun entry(tag: String, prerelease: Boolean = false, draft: Boolean = false) =
        ReleaseEntry(tag, draft, prerelease, "https://example.invalid/$tag", null)

    @Test
    fun `the manual check names an unreadable newest tag`() {
        assertEquals("nightly", unreadableNewestTag(listOf(entry("nightly"), entry("v1.0.0")), UpdateChannel.STABLE))
        assertNull(unreadableNewestTag(listOf(entry("v1.0.1"), entry("nightly")), UpdateChannel.STABLE))
        assertNull(unreadableNewestTag(emptyList(), UpdateChannel.STABLE))
    }

    @Test
    fun `a draft or a pre-release outside the channel is not the newest`() {
        assertNull(unreadableNewestTag(listOf(entry("nightly", draft = true), entry("v1.0.0")), UpdateChannel.STABLE))
        assertNull(unreadableNewestTag(listOf(entry("nightly", prerelease = true), entry("v1.0.0")), UpdateChannel.STABLE))
        assertEquals("nightly", unreadableNewestTag(listOf(entry("nightly", prerelease = true), entry("v1.0.0")), UpdateChannel.PREVIEW))
    }

    // ---- a tap during a car session ----

    @Test
    fun `a tap on the notification waits while a car session runs`() {
        assertEquals(TapAction.WAIT_FOR_SESSION, tapAction(sessionActive = true))
        assertEquals(TapAction.INSTALL, tapAction(sessionActive = false))
    }

    // ---- the download address and size ----

    private val good = "https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1.0.1/Hopscreen-1.0.1.apk"
    private fun problem(url: String, size: Long? = 23_468_590) = apkTargetProblem(url, size, "MohammedEl-sayedAhmed", "Hopscreen")

    @Test
    fun `the release asset address of this repository is allowed`() {
        assertNull(problem(good))
        assertNull(problem(good, size = null))
        assertNull(problem(good, size = MAX_APK_BYTES))
    }

    @Test
    fun `another scheme, host or path is refused`() {
        assertEquals("the APK address is not https", problem(good.replace("https", "http")))
        assertEquals("the APK address is not https", problem("content://downloads/my_downloads"))
        assertEquals("the APK address is not on github.com", problem("https://example.invalid/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1/a.apk"))
        assertEquals("the APK address is not on github.com", problem("https://github.com.evil.example/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1/a.apk"))
        assertEquals("the APK address is not on github.com", problem("https://user@example.invalid@github.com/x"))
        assertEquals("the APK address is not a release download of this repository", problem("https://github.com/someone/else/releases/download/v1/a.apk"))
        assertEquals("the APK address is not a release download of this repository", problem("https://github.com/MohammedEl-sayedAhmed/Hopscreen/archive/main.zip"))
        assertEquals("the APK address is not a valid address", problem("https://github.com/a b"))
    }

    @Test
    fun `a dot segment is refused, plain or percent-encoded`() {
        val base = "https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases/download"
        for (path in listOf("../../../../other/repo/releases/download/v1/a.apk", "%2e%2e/%2E%2e/x/a.apk", ".%2e/a.apk", "%2E./a.apk", "./a.apk", "%2e/a.apk", "v1/../../a.apk")) {
            assertEquals(path, "the APK address has a dot segment", problem("$base/$path"))
        }
        // A path that only looks like it climbs but is a plain name is fine.
        assertNull(problem("$base/v1.0.1/Hopscreen..apk"))
        assertNull(problem("$base/v1.0.1/.hidden.apk"))
    }

    @Test
    fun `an encoded separator, a user name and a port are refused`() {
        val base = "https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases/download"
        assertEquals("the APK address has an encoded separator", problem("$base/v1%2F..%2Fa.apk"))
        assertEquals("the APK address has an encoded separator", problem("$base/v1%5Ca.apk"))
        assertEquals("the APK address has a user name or a port", problem("https://user@github.com/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1/a.apk"))
        assertEquals("the APK address has a user name or a port", problem("https://github.com:8443/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1/a.apk"))
        assertNull(problem("https://github.com:443/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1/a.apk"))
        assertEquals("the APK address is not on github.com", problem("https://github.com.evil/MohammedEl-sayedAhmed/Hopscreen/releases/download/v1/a.apk"))
    }

    @Test
    fun `an asset above the size cap is refused`() {
        assertTrue(problem(good, size = MAX_APK_BYTES + 1)!!.contains("above the cap"))
        assertNull(apkSizeProblem(23_468_590))
        assertNull(apkSizeProblem(MAX_APK_BYTES))
        assertTrue(apkSizeProblem(MAX_APK_BYTES + 1)!!.contains("above the cap"))
    }

    @Test
    fun `the asset size is read from the release list`() {
        val body = """[{"tag_name":"v1.0.1","assets":[{"name":"SHA256SUMS.txt","size":96,"browser_download_url":"https://example.invalid/s"},
            {"name":"Hopscreen-1.0.1.apk","size":23468590,"browser_download_url":"$good"}]},{"tag_name":"v1.0.0","assets":[]}]"""
        val releases = parseReleases(body)
        assertEquals(23_468_590L, releases[0].apkSize)
        assertEquals(good, releases[0].apkUrl)
        assertNull(releases[1].apkSize)
    }

    // ---- the log and errors ----

    @Test
    fun `the log reason holds no path and no address`() {
        assertEquals("IOException", logReason(java.io.IOException("/data/user/0/io.example/files/updates/update.apk: open failed: ENOENT")))
        assertEquals("FileNotFoundException", logReason(java.io.FileNotFoundException("https://api.github.com/repos/x/y/releases?per_page=50")))
        assertEquals("IllegalStateException: HTTP 404", logReason(IllegalStateException("HTTP 404")))
        assertEquals("IllegalArgumentException", logReason(IllegalArgumentException("Unknown URL content://downloads/my_downloads")))
    }

    @Test
    fun `a DownloadManager error is caught and logged, so the app start does not crash`() {
        val lines = mutableListOf<String>()
        val result = guarded({ lines += it }, "update 1.0.1 download") {
            throw IllegalArgumentException("Unknown URL content://downloads/my_downloads")
        }
        assertNull(result)
        assertEquals(listOf("update 1.0.1 download failed: IllegalArgumentException"), lines)
        assertEquals(5, guarded({ lines += it }, "x") { 5 })
        assertEquals(1, lines.size)
    }
}
