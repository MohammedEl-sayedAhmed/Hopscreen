package io.github.mohammedelsayedahmed.hopscreen.usage

import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import io.github.mohammedelsayedahmed.hopscreen.ui.CarKind
import io.github.mohammedelsayedahmed.hopscreen.ui.carKind

/** What one change of the link state counts, and whether a car link started with it. */
internal data class SessionStep(val counts: List<Pair<WeekCount, Int>>, val linkStarted: Boolean = false)

/**
 * The session counts of `week_summary`, from the changes of [ConnectionSnapshot] alone. [Usage] calls [update] on
 * its own thread, in the order of the changes, with the time of each change, so this class needs no lock.
 *
 * A session runs from the link start (the link leaves [CarLink.NONE]: a cable session starts, or a wireless search
 * starts) to the link end (the link is [CarLink.NONE] again). A replug or a reconnect that the service makes in the
 * meantime is part of the same session. For each session:
 * - the first streaming phase counts `sessions`, its link (`sessions_cable` or `sessions_wireless`), its protocol
 *   (`sessions_qdlink` for a cable to a QDLink head unit, else `sessions_carbitlink`), and one `to_stream_*` range
 *   by the seconds from the link start;
 * - each later streaming phase counts `reconnects`;
 * - the first proof that the car shows the picture counts `sessions_picture`;
 * - the minutes in the streaming phase count `minutes`;
 * - a session that ends with no streaming phase counts `link_failures`, except a wireless search that found no car
 *   or found Wi-Fi off. A search that found no car counts `wireless_not_found`.
 */
internal class UsageSessions(start: ConnectionSnapshot = ConnectionSnapshot()) {

    private var last = start
    private var startMs = 0L
    private var streamed = false
    private var picture = false
    private var streamSinceMs: Long? = null
    private var streamMs = 0L
    private var minutesCounted = 0

    /** The counts of the change from the last snapshot to [now], at [atMs] (a clock that does not jump). */
    fun update(now: ConnectionSnapshot, atMs: Long): SessionStep {
        val before = last
        last = now
        val counts = ArrayList<Pair<WeekCount, Int>>()
        val started = before.link == CarLink.NONE && now.link != CarLink.NONE
        if (started) {
            startMs = atMs
            streamed = false
            picture = false
            streamSinceMs = null
            streamMs = 0L
            minutesCounted = 0
        }
        if (now.wireless == WirelessPhase.NOT_FOUND && before.wireless != WirelessPhase.NOT_FOUND) {
            counts += WeekCount.WIRELESS_NOT_FOUND to 1
        }
        val inSession = now.link != CarLink.NONE
        val streaming = inSession && now.phase == ConnectionPhase.STREAMING
        if (streaming && streamSinceMs == null) {
            streamSinceMs = atMs
            if (!streamed) {
                streamed = true
                counts += firstStream(now, atMs - startMs)
            } else {
                counts += WeekCount.RECONNECTS to 1
            }
        }
        if (!streaming && streamSinceMs != null) {
            streamMs += atMs - streamSinceMs!!
            streamSinceMs = null
            counts += minutes(roundUp = false)
        }
        if (inSession && now.carShowsPicture && !picture) {
            picture = true
            counts += WeekCount.SESSIONS_PICTURE to 1
        }
        if (before.link != CarLink.NONE && !inSession) {
            counts += minutes(roundUp = true)
            val noCar = now.wireless == WirelessPhase.NOT_FOUND || now.wireless == WirelessPhase.WIFI_OFF
            if (!streamed && !noCar) counts += WeekCount.LINK_FAILURES to 1
        }
        return SessionStep(counts.filter { it.second > 0 }, started)
    }

    /** The counts of the first streaming phase of a session, [elapsedMs] after the link start. */
    private fun firstStream(s: ConnectionSnapshot, elapsedMs: Long): List<Pair<WeekCount, Int>> = listOf(
        WeekCount.SESSIONS to 1,
        (if (s.link == CarLink.WIRELESS) WeekCount.SESSIONS_WIRELESS else WeekCount.SESSIONS_CABLE) to 1,
        (if (carKind(s) == CarKind.QDLINK) WeekCount.SESSIONS_QDLINK else WeekCount.SESSIONS_CARBITLINK) to 1,
        toStream(elapsedMs) to 1,
    )

    /**
     * The whole minutes of streaming in this session that are not counted yet. A streaming phase that ends counts the
     * whole minutes so far; the session end rounds the rest to the nearest minute.
     */
    private fun minutes(roundUp: Boolean): Pair<WeekCount, Int> {
        val total = ((streamMs + if (roundUp) MINUTE_MS / 2 else 0L) / MINUTE_MS).toInt()
        val n = total - minutesCounted
        minutesCounted = total
        return WeekCount.MINUTES to n
    }

    companion object {
        private const val MINUTE_MS = 60_000L

        /** The `to_stream_*` range of [elapsedMs] from the link start to the streaming phase. */
        fun toStream(elapsedMs: Long): WeekCount {
            val s = elapsedMs.coerceAtLeast(0L) / 1000
            return when {
                s < 10 -> WeekCount.TO_STREAM_0_9
                s < 30 -> WeekCount.TO_STREAM_10_29
                s < 60 -> WeekCount.TO_STREAM_30_59
                else -> WeekCount.TO_STREAM_60_PLUS
            }
        }
    }
}
