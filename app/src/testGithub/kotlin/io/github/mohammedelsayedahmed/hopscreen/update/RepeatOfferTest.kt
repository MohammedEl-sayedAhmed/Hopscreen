package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A stored update that was offered and not installed, for example because the user cancelled Android's installer.
 * An automatic check offers it again, at most once in 20 hours (AgDR-0018).
 */
class RepeatOfferTest {

    private val minute = 60_000L
    private val hour = 60 * minute

    /** The moment of the first offer. A made-up time: 2026-12-08 17:00:39 UTC. */
    private val posted = 1_796_749_239_000L

    private fun offered(atMs: Long? = posted) = ReadyUpdate("1.0.1-preview.15", preview = true, notified = true, notifiedAtMs = atMs)

    /** What an automatic check (the app start or the daily job) does at [nowMs]. */
    private fun automatic(ready: ReadyUpdate, nowMs: Long, look: ListLook = ListLook.STILL_OFFERED) =
        readyOffer(ready, manual = false, look = look, nowMs = nowMs)

    // ---- the rule ----

    @Test
    fun `an update that was not offered yet is offered at once`() {
        val fresh = ReadyUpdate("1.0.1", preview = false, notified = false)
        assertEquals(ReadyOffer.OFFER, automatic(fresh, posted))
        // The offer after a car session runs without a look at the release list.
        assertEquals(ReadyOffer.OFFER, automatic(fresh, posted, ListLook.NOT_OFFERED))
        // A check that could not read the list still makes a first offer.
        assertEquals(ReadyOffer.OFFER, automatic(fresh, posted, ListLook.CHECK_FAILED))
        // A tap during a car session marks the update "not offered". The time of the earlier offer stays and must not hold the new offer back.
        assertEquals(ReadyOffer.OFFER, automatic(fresh.copy(notifiedAtMs = posted), posted + minute))
    }

    @Test
    fun `an automatic check does not repeat the offer within 20 hours`() {
        assertEquals(ReadyOffer.TOO_SOON, automatic(offered(), posted))
        // The app start two minutes after the cancelled install.
        assertEquals(ReadyOffer.TOO_SOON, automatic(offered(), posted + 2 * minute))
        assertEquals(ReadyOffer.TOO_SOON, automatic(offered(), posted + 20 * hour - 1))
    }

    @Test
    fun `an automatic check repeats the offer after 20 hours`() {
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 20 * hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 24 * hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 30 * 24 * hour))
        assertEquals(20 * hour, REPEAT_OFFER_MS)
    }

    @Test
    fun `the daily job repeats the offer at its next run, also when that run comes early`() {
        // The job has a period of one day and the default flex, so Android can run it a few hours early in its window.
        // The first offer came from the run at `posted`. The next run comes 21 hours later.
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 21 * hour))
    }

    @Test
    fun `an offer from an older build, with no stored time, is repeated at the next automatic check`() {
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(atMs = null), posted))
    }

    @Test
    fun `a clock that was set back does not hold the offer back`() {
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted - 1))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted - 365 * 24 * hour))
    }

    @Test
    fun `an offer is not repeated when the check did not see the version as the newest release`() {
        // The release was withdrawn, or the user left the channel.
        assertEquals(ReadyOffer.NOT_LISTED, automatic(offered(), posted + 48 * hour, ListLook.NOT_OFFERED))
        assertEquals(ReadyOffer.NOT_LISTED, automatic(offered(atMs = null), posted, ListLook.NOT_OFFERED))
    }

    @Test
    fun `a check that could not read the release list makes no repeat and names its own reason`() {
        // No network, or an HTTP error. The log shows CHECK_FAILED, not NOT_LISTED.
        assertEquals(ReadyOffer.CHECK_FAILED, automatic(offered(), posted + 48 * hour, ListLook.CHECK_FAILED))
        assertEquals(ReadyOffer.CHECK_FAILED, automatic(offered(atMs = null), posted, ListLook.CHECK_FAILED))
    }

    @Test
    fun `Check now offers the stored update at any time`() {
        for (ready in listOf(offered(), offered(atMs = null), offered().copy(notified = false))) {
            for (look in ListLook.entries) {
                assertEquals(ReadyOffer.OFFER, readyOffer(ready, manual = true, look = look, nowMs = posted + minute))
            }
        }
    }

    @Test
    fun `a repeat that is due still waits for the car session to end`() {
        // The checker asks readyOffer first and offerAction next. A session holds a repeat back like any other offer.
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 20 * hour))
        for (visible in listOf(true, false)) {
            assertEquals(OfferAction.WAIT_FOR_SESSION, offerAction(manual = false, appVisible = visible, sessionActive = true))
            // Outside a session an automatic repeat is the notification, never the installer.
            assertEquals(OfferAction.NOTIFY_INSTALL, offerAction(manual = false, appVisible = visible, sessionActive = false))
        }
    }

    // ---- what the check passes to the rule ----

    @Test
    fun `a check that finds the stored version still offered allows a repeat`() {
        // The OFFER_READY path of the background check. If it stopped passing STILL_OFFERED, no repeat would ever come.
        assertEquals(ReadyAsk(manual = false, look = ListLook.STILL_OFFERED), readyAsk(failed = false, plan = OfferPlan.OFFER_READY, manual = false))
        assertEquals(ReadyAsk(manual = true, look = ListLook.STILL_OFFERED), readyAsk(failed = false, plan = OfferPlan.OFFER_READY, manual = true))
        // The whole path, from the plan to the rule: a repeat is due.
        val ask = readyAsk(failed = false, plan = planOffer("1.0.1-preview.15", UpdateState(null, offered(), null), manual = false), manual = false)!!
        assertEquals(ReadyOffer.OFFER_AGAIN, readyOffer(offered(), ask.manual, ask.look, posted + 20 * hour))
    }

    @Test
    fun `a check that finds nothing newer allows no repeat`() {
        // The channel offers nothing newer than the installed app: the stored version was withdrawn, or the user left the channel.
        for (manual in listOf(true, false)) {
            assertEquals(ReadyAsk(manual = false, look = ListLook.NOT_OFFERED), readyAsk(failed = false, plan = null, manual = manual))
        }
    }

    @Test
    fun `a check that could not read the list says so`() {
        for (manual in listOf(true, false)) {
            assertEquals(ReadyAsk(manual = false, look = ListLook.CHECK_FAILED), readyAsk(failed = true, plan = null, manual = manual))
        }
    }

    @Test
    fun `a check that downloads or waits for a newer release asks nothing about the stored update`() {
        for (plan in listOf(OfferPlan.WAIT_FOR_DOWNLOAD, OfferPlan.REPLACE_DOWNLOAD, OfferPlan.SKIP_REJECTED, OfferPlan.DOWNLOAD)) {
            assertNull(readyAsk(failed = false, plan = plan, manual = false))
        }
    }

    // ---- the notification ----

    @Test
    fun `a repeat is quiet while the earlier notification still shows, and a first offer alerts`() {
        assertEquals(NoticeSpec(UpdateNotice.READY, onlyAlertOnce = true), readyNotice(ReadyOffer.OFFER_AGAIN))
        assertEquals(NoticeSpec(UpdateNotice.READY, onlyAlertOnce = false), readyNotice(ReadyOffer.OFFER))
        assertFalse(FAILED_NOTICE.onlyAlertOnce)
    }

    @Test
    fun `a failure notice has its own slot, so a repeat does not replace it`() {
        assertNotEquals(UpdateNotice.READY.id, FAILED_NOTICE.notice.id)
        assertEquals(UpdateNotice.FAILED, FAILED_NOTICE.notice)
    }

    /**
     * The `*_ID = <number>` constants of the shared code files that post notifications. Today: 1 (the link service),
     * 3 (the Android Auto server) and 4 ("open the app to reconnect").
     */
    private fun mainNotificationIds(): Set<Int> {
        val constant = Regex("""const val \w*_ID = (\d+)""")
        return File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { it.readText() }
            .filter { it.contains(".notify(") || it.contains("startForeground(") }
            .flatMap { text -> constant.findAll(text).map { it.groupValues[1].toInt() } }
            .toSet()
    }

    @Test
    fun `the update notifications do not use the IDs of the other notifications of the app`() {
        val mainIds = mainNotificationIds()
        // The scan must find the known IDs, or it proves nothing.
        assertTrue("found $mainIds", mainIds.containsAll(setOf(1, 3, 4)))
        for (notice in UpdateNotice.entries) assertFalse("${notice.name} uses ${notice.id}", notice.id in mainIds)
        assertEquals(UpdateNotice.entries.size, UpdateNotice.entries.map { it.id }.toSet().size)
    }

    // ---- the stored state ----

    /**
     * The update state of a build without the repeat, after the user cancelled the installer: the update is stored
     * and marked as offered, and no time is stored. The values are made up, in the shape of the real file.
     */
    private fun stateAfterCancel() = FakeSharedPreferences(
        mapOf(
            "ready_version" to "1.0.1-preview.15",
            "ready_preview" to true,
            "ready_notified" to true,
            "releases_etag" to "W/\"0123456789abcdef\"",
        ),
    )

    @Test
    fun `the state that an older build left after a cancelled install is offered again`() {
        val ready = UpdateChecker.storedReady(stateAfterCancel())
        assertEquals(ReadyUpdate("1.0.1-preview.15", preview = true, notified = true, notifiedAtMs = null), ready)
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(ready!!, posted))
    }

    @Test
    fun `the time of each offer is stored, and the next automatic offer comes 20 hours after it`() {
        val prefs = stateAfterCancel()
        UpdateChecker.markNotified(prefs, posted)
        val ready = UpdateChecker.storedReady(prefs)
        assertEquals(ReadyUpdate("1.0.1-preview.15", preview = true, notified = true, notifiedAtMs = posted), ready)
        assertEquals(ReadyOffer.TOO_SOON, automatic(ready!!, posted + hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(ready, posted + 20 * hour))
        // The second offer moves the time on.
        UpdateChecker.markNotified(prefs, posted + 20 * hour)
        val second = UpdateChecker.storedReady(prefs)!!
        assertEquals(ReadyOffer.TOO_SOON, automatic(second, posted + 39 * hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(second, posted + 40 * hour))
    }

    @Test
    fun `an update that is stored and not offered yet has no time`() {
        val prefs = FakeSharedPreferences(mapOf("ready_version" to "1.0.1", "ready_preview" to false, "ready_notified" to false))
        val ready = UpdateChecker.storedReady(prefs)
        assertEquals(ReadyUpdate("1.0.1", preview = false, notified = false, notifiedAtMs = null), ready)
        assertEquals(ReadyOffer.OFFER, automatic(ready!!, posted))
    }

    @Test
    fun `no stored version means no update to offer`() {
        assertNull(UpdateChecker.storedReady(FakeSharedPreferences()))
        // A time alone is not an update.
        assertNull(UpdateChecker.storedReady(FakeSharedPreferences(mapOf("ready_notified_at" to posted))))
    }
}
