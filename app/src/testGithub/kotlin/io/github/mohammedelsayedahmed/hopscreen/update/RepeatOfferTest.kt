package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A stored update that was offered and not installed, for example because the user cancelled Android's installer.
 * An automatic check offers it again, at most once in 24 hours (AgDR-0018).
 */
class RepeatOfferTest {

    private val minute = 60_000L
    private val hour = 60 * minute

    /** The moment of the first offer. A made-up time: 2026-12-08 17:00:39 UTC. */
    private val posted = 1_796_749_239_000L

    private fun offered(atMs: Long? = posted) = ReadyUpdate("1.0.1-preview.15", preview = true, notified = true, notifiedAtMs = atMs)

    /** What an automatic check (the app start or the daily job) does at [nowMs]. */
    private fun automatic(ready: ReadyUpdate, nowMs: Long, stillOffered: Boolean = true) =
        readyOffer(ready, manual = false, stillOffered = stillOffered, nowMs = nowMs)

    // ---- the rule ----

    @Test
    fun `an update that was not offered yet is offered at once`() {
        val fresh = ReadyUpdate("1.0.1", preview = false, notified = false)
        assertEquals(ReadyOffer.OFFER, automatic(fresh, posted))
        // The offer after a car session runs without a look at the release list.
        assertEquals(ReadyOffer.OFFER, automatic(fresh, posted, stillOffered = false))
        // A tap during a car session marks the update "not offered". The time of the earlier offer stays and must not hold the new offer back.
        assertEquals(ReadyOffer.OFFER, automatic(fresh.copy(notifiedAtMs = posted), posted + minute))
    }

    @Test
    fun `an automatic check does not repeat the offer within 24 hours`() {
        assertEquals(ReadyOffer.TOO_SOON, automatic(offered(), posted))
        // The app start two minutes after the cancelled install.
        assertEquals(ReadyOffer.TOO_SOON, automatic(offered(), posted + 2 * minute))
        assertEquals(ReadyOffer.TOO_SOON, automatic(offered(), posted + 24 * hour - 1))
    }

    @Test
    fun `an automatic check repeats the offer after 24 hours`() {
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 24 * hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 30 * 24 * hour))
        assertEquals(24 * hour, REPEAT_OFFER_MS)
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
        // The release list could not be read, the release was withdrawn, or the user left the channel.
        assertEquals(ReadyOffer.NOT_LISTED, automatic(offered(), posted + 48 * hour, stillOffered = false))
        assertEquals(ReadyOffer.NOT_LISTED, automatic(offered(atMs = null), posted, stillOffered = false))
    }

    @Test
    fun `Check now offers the stored update at any time`() {
        for (ready in listOf(offered(), offered(atMs = null), offered().copy(notified = false))) {
            for (stillOffered in listOf(true, false)) {
                assertEquals(ReadyOffer.OFFER, readyOffer(ready, manual = true, stillOffered = stillOffered, nowMs = posted + minute))
            }
        }
    }

    @Test
    fun `a repeat that is due still waits for the car session to end`() {
        // The checker asks readyOffer first and offerAction next. A session holds a repeat back like any other offer.
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(offered(), posted + 24 * hour))
        for (visible in listOf(true, false)) {
            assertEquals(OfferAction.WAIT_FOR_SESSION, offerAction(manual = false, appVisible = visible, sessionActive = true))
            // Outside a session an automatic repeat is the notification, never the installer.
            assertEquals(OfferAction.NOTIFY_INSTALL, offerAction(manual = false, appVisible = visible, sessionActive = false))
        }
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
    fun `the time of each offer is stored, and the next automatic offer comes 24 hours after it`() {
        val prefs = stateAfterCancel()
        UpdateChecker.markNotified(prefs, posted)
        val ready = UpdateChecker.storedReady(prefs)
        assertEquals(ReadyUpdate("1.0.1-preview.15", preview = true, notified = true, notifiedAtMs = posted), ready)
        assertEquals(ReadyOffer.TOO_SOON, automatic(ready!!, posted + hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(ready, posted + 24 * hour))
        // The second offer moves the time on.
        UpdateChecker.markNotified(prefs, posted + 24 * hour)
        val second = UpdateChecker.storedReady(prefs)!!
        assertEquals(ReadyOffer.TOO_SOON, automatic(second, posted + 47 * hour))
        assertEquals(ReadyOffer.OFFER_AGAIN, automatic(second, posted + 48 * hour))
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
