package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog.Music
import io.github.mohammedelsayedahmed.hopscreen.link.BluetoothWait.Companion.seconds

/**
 * Sees when the car stops the music because its Bluetooth connected late (#131, #233), and asks for a notice that tells
 * the driver to plug the cable in again. That is the only thing that helped each time.
 *
 * When the car's Bluetooth comes up after AppStatus, the first message of the phone, the car sends `NeedAutoConnect` 0,
 * and then it stops the music a few seconds after each start. A music link (A2DP) that comes up late is not enough as a
 * sign: in 5 links of the logs the car then sent 1, and the music was normal. So this class waits for both, A2DP and the
 * 0, and judges the music only after that. [BluetoothWait] tries to keep this from happening (AgDR-0038).
 *
 * One object for each opening of the car link. It has no clock and no Android types: each call gets the time in
 * milliseconds. After each call, the owner calls [tick] at the time that [nextDue] gives. All calls come from one thread.
 */
internal class LateBluetooth(
    private val openedAt: Long,
    /** A phone call is on, or the assistant talks. The phone reports the assistant only from Android 16 QPR2 on. */
    private val busy: () -> Boolean,
    /** The car shows the phone's picture (AgDR-0014). */
    private val pageOpen: () -> Boolean,
    /** The music stopped by itself after a late Bluetooth connection. Can come more than once. */
    private val musicStopped: () -> Unit,
    log: (String) -> Unit,
) {
    private val log: (String) -> Unit = { log("late bluetooth: $it") }

    private class Stop(val startedAt: Long, val stoppedAt: Long, val touched: Boolean, val busy: Boolean, val pageOpen: Boolean)

    // The two events that belong together.
    private var a2dpUpAt: Long? = null
    private var zeroAt: Long? = null
    /** This rise of A2DP had its 0 already. */
    private var handled = false
    private var lateDue: Long? = null

    /** When the late connection was sure. The music is judged from then on. */
    private var lateAt: Long? = null

    // The music.
    private var playingSince: Long? = null
    private var touched = false
    /** The start of a run that ended with STOPPED, and that end. The next song goes on with the run. */
    private var lastRun: Pair<Long, Long>? = null
    private var stop: Stop? = null
    private var playedLogged = false

    /** The phone's Bluetooth music output came up. An output that was there when the link opened does not count. */
    fun a2dpUp(now: Long) {
        a2dpUpAt = now
        handled = false
        plan(now)
    }

    /** The output is gone. The car sends a new 0 for the next one, so the old one no longer counts. */
    fun a2dpDown() {
        a2dpUpAt = null
        zeroAt = null
        lateDue = null
    }

    /** The car sent `BT_ADDR` with [needAutoConnect]; null when it is not a number. */
    fun carBluetooth(needAutoConnect: Int?, now: Long) {
        if (needAutoConnect != 0) return
        zeroAt = now
        plan(now)
    }

    private fun plan(now: Long) {
        if (handled || lateDue != null || a2dpUpAt == null || zeroAt == null) return
        lateDue = now + SURE_MS
    }

    /** A new touch on the car's screen: a finger goes down. */
    fun carTouch() {
        if (playingSince != null) touched = true
    }

    /** The playback state from Android Auto; null when it is not known, as after a new connection. */
    fun music(state: Music?, now: Long) {
        when (state) {
            Music.PLAYING -> {
                stop = null
                if (playingSince == null) {
                    // STOPPED and then PLAYING is the next song of the same run. After PAUSED, a new run starts.
                    val before = lastRun?.takeIf { (_, end) -> now - end < GAP_MS }
                    playingSince = before?.first ?: now
                    if (before == null) touched = false
                }
                lastRun = null
            }
            Music.PAUSED, Music.STOPPED -> {
                val since = playingSince
                if (since != null && lateAt != null) stop = Stop(since, now, touched, busy(), pageOpen())
                lastRun = if (since != null && state == Music.STOPPED) since to now else null
                playingSince = null
            }
            null -> {
                playingSince = null
                lastRun = null
                stop = null
            }
        }
    }

    /** When [tick] has work next, or null. */
    fun nextDue(): Long? = listOfNotNull(lateDue, stopDue(), playedDue()).minOrNull()

    private fun stopDue() = stop?.let { it.stoppedAt + GAP_MS }
    private fun playedDue(): Long? {
        val late = lateAt ?: return null
        return playingSince?.takeIf { !playedLogged }?.let { maxOf(it, late) + PLAYED_MS }
    }

    fun tick(now: Long) {
        if (due(stopDue(), now)) stop?.let {
            stop = null
            judge(it)
        }
        if (due(playedDue(), now)) {
            playedLogged = true
            log("music played for 15 s")
        }
        if (due(lateDue, now)) connectedLate(now)
    }

    private fun due(at: Long?, now: Long) = at != null && now >= at

    private fun connectedLate(now: Long) {
        // A call and the assistant pause the music too, so the judging starts after them.
        if (busy()) {
            lateDue = now + SURE_MS
            return
        }
        lateDue = null
        handled = true
        lateAt = now
        playedLogged = false
        stop = null
        log("the car's Bluetooth connected late: A2DP came up at ${sinceOpen(a2dpUpAt)} and NeedAutoConnect 0 came at ${sinceOpen(zeroAt)}")
        zeroAt = null // One 0 counts for one time only.
    }

    private fun judge(s: Stop) {
        val ran = s.stoppedAt - s.startedAt
        val late = lateAt ?: return
        // A stop after a longer run is a normal pause. From PLAYED_MS on, the log has its line already.
        if (ran > SELF_STOP_MS) {
            if (ran < PLAYED_MS) log("music stopped after ${seconds(ran)}, not counted: it played longer than 12 s")
            return
        }
        val normal = when {
            s.touched -> "the driver touched the car's screen"
            s.busy || busy() -> "a call or the assistant is on"
            !s.pageOpen -> "the car did not show the picture yet"
            s.startedAt < late + SETTLE_MS -> "it started less than 5 s after the late connection was sure"
            else -> null
        }
        if (normal != null) {
            log("music stopped after ${seconds(ran)}, not counted: $normal")
            return
        }
        log("music stopped by itself after ${seconds(ran)}")
        musicStopped()
    }

    private fun sinceOpen(at: Long?) = if (at == null) "?" else seconds(at - openedAt)

    companion object {
        /** From the later of the two events until the late connection is sure. An output that goes away before counts for nothing. */
        const val SURE_MS = 1_000L

        /** A stop after a run of at most this long can be a stop by the car. The longest one in the logs was 4.7 s. */
        const val SELF_STOP_MS = 12_000L

        /**
         * Music that plays again before this did not stop. Between two songs, Android Auto reports STOPPED and then
         * PLAYING. In the car logs from 10 December 2026 on, that took at most 1.6 s after a run of 12 s or less, with
         * one exception at the start of a link. After longer runs, it took more than 2 s in 11 of 327 cases. Such a run
         * is too long to count anyway ([SELF_STOP_MS]).
         */
        const val GAP_MS = 2_000L

        /**
         * A run that starts this soon after the late connection is not judged. At a normal start, the car can pause the
         * first run too. In 7 of 62 links of the logs, it did so for [GAP_MS] or longer with the QDLink page open. These runs
         * began less than 4 s after the link opened, and the pause came at 4.3 to 4.7 s.
         */
        const val SETTLE_MS = 5_000L

        const val PLAYED_MS = 15_000L
    }
}
