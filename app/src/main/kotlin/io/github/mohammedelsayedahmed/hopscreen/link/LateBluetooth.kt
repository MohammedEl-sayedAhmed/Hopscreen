package io.github.mohammedelsayedahmed.hopscreen.link

/**
 * What to do when the car's Bluetooth music link comes up while the car link is already open (#233, AgDR-0026).
 *
 * The car sets up the phone's music when it gets AppStatus, the first message of the phone. When the music link
 * (A2DP) comes up later, the car sends `NeedAutoConnect` 0, and then it stops the music a few seconds after each start
 * (#131). So this class sends AppStatus one more time, [WAIT_MS] after both events. **No car has shown yet that this
 * repairs the music.** When the music still stops by itself, it asks for a notice that tells the driver to plug the
 * cable in again.
 *
 * One object for each opening of the car link. It has no clock and no Android types: each call gets the time in
 * milliseconds. After each call, the owner calls [tick] at the time that [nextDue] gives. All calls come from one thread.
 */
internal class LateBluetooth(
    private val openedAt: Long,
    /** The switch in Developer tools. Off: nothing is sent, and the log says what would have been sent. */
    private val repairOn: () -> Boolean,
    /** A phone call is on, or the assistant talks. */
    private val busy: () -> Boolean,
    /** The car shows the phone's picture (AgDR-0014). */
    private val pageOpen: () -> Boolean,
    private val sendAppStatus: () -> Unit,
    /** The music stopped by itself after a late Bluetooth connection. Can come more than once. */
    private val musicStopped: () -> Unit,
    log: (String) -> Unit,
) {
    private val log: (String) -> Unit = { log("late bluetooth: $it") }

    private class Stop(val startedAt: Long, val stoppedAt: Long, val touched: Boolean, val busy: Boolean, val pageOpen: Boolean)

    // The two events that belong together.
    private var a2dpUpAt: Long? = null
    private var zeroAt: Long? = null
    /** This rise of A2DP had its AppStatus, or its log line when the switch is off. */
    private var handled = false
    private var sendDue: Long? = null
    private var waitsForCall = false

    /** When AppStatus went out again, or would have with the switch on. The music is judged from then on. */
    private var decidedAt: Long? = null

    // The answer of the car.
    private var sentAt: Long? = null
    private var carInfoAgain = false

    // The music.
    private var playingSince: Long? = null
    private var touched = false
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
        sendDue = null
    }

    /** The car sent `BT_ADDR` with [needAutoConnect]; null when it is not a number. */
    fun carBluetooth(needAutoConnect: Int?, now: Long) {
        if (needAutoConnect != 0) return
        zeroAt = now
        plan(now)
    }

    private fun plan(now: Long) {
        if (handled || sendDue != null || a2dpUpAt == null || zeroAt == null) return
        waitsForCall = false
        sendDue = now + WAIT_MS
    }

    /** The car sent `CAR_INFO`, the first of its start messages. */
    fun carInfo() {
        if (sentAt != null) carInfoAgain = true
    }

    /** The car sent `VIDEO_CTRL` with `PlayStatus` 1, the last of its start messages. */
    fun videoStart(now: Long) {
        val sent = sentAt ?: return
        if (!carInfoAgain) return
        sentAt = null
        log("the car repeated its start messages, ${seconds(now - sent)} after AppStatus")
    }

    /** A new touch on the car's screen: a finger goes down. */
    fun carTouch() {
        if (playingSince != null) touched = true
    }

    /** Android Auto says that the music plays or not; null when that is not known, as after a new connection. */
    fun music(playing: Boolean?, now: Long) {
        when (playing) {
            true -> {
                stop = null
                if (playingSince == null) {
                    playingSince = now
                    touched = false
                }
            }
            false -> {
                playingSince?.let { if (decidedAt != null) stop = Stop(it, now, touched, busy(), pageOpen()) }
                playingSince = null
            }
            null -> {
                playingSince = null
                stop = null
            }
        }
    }

    /** When [tick] has work next, or null. */
    fun nextDue(): Long? = listOfNotNull(sendDue, answerDue(), stopDue(), playedDue()).minOrNull()

    private fun answerDue() = sentAt?.plus(ANSWER_MS)
    private fun stopDue() = stop?.let { it.stoppedAt + GAP_MS }
    private fun playedDue(): Long? {
        val decided = decidedAt ?: return null
        return playingSince?.takeIf { !playedLogged }?.let { maxOf(it, decided) + PLAYED_MS }
    }

    fun tick(now: Long) {
        if (due(answerDue(), now)) {
            sentAt = null
            log(if (carInfoAgain) "the car sent CAR_INFO again, but no VIDEO_CTRL in 3 s" else "no answer in 3 s")
        }
        if (due(stopDue(), now)) stop?.let {
            stop = null
            judge(it)
        }
        if (due(playedDue(), now)) {
            playedLogged = true
            log("music played for 15 s")
        }
        if (due(sendDue, now)) send(now)
    }

    private fun due(at: Long?, now: Long) = at != null && now >= at

    private fun send(now: Long) {
        if (busy()) {
            if (!waitsForCall) log("AppStatus waits: a call or the assistant is on")
            waitsForCall = true
            sendDue = now + WAIT_MS
            return
        }
        sendDue = null
        handled = true
        decidedAt = now
        playedLogged = false
        stop = null
        val why = "A2DP came up at ${sinceOpen(a2dpUpAt)} and NeedAutoConnect 0 came at ${sinceOpen(zeroAt)}"
        if (!repairOn()) {
            log("the switch is off. AppStatus would go out again ${sinceOpen(now)} after the link opened: $why")
            return
        }
        log("AppStatus goes out again ${sinceOpen(now)} after the link opened: $why")
        carInfoAgain = false
        sentAt = now
        sendAppStatus()
    }

    private fun judge(s: Stop) {
        val ran = s.stoppedAt - s.startedAt
        val decided = decidedAt ?: return
        // A stop after a longer run is a normal pause.
        if (ran > SELF_STOP_MS) return
        val normal = when {
            s.touched -> "the driver touched the car's screen"
            s.busy || busy() -> "a call or the assistant is on"
            !s.pageOpen -> "the car did not show the picture yet"
            s.startedAt < decided + SETTLE_MS -> "it started less than 5 s after the repair time"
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
        /** From the later of the two events to AppStatus. */
        const val WAIT_MS = 1_000L

        /** How long the car has for its answer. At a normal start it needs at most 0.6 s. */
        const val ANSWER_MS = 3_000L

        /** A stop after a run of at most this long can be a stop by the car. The longest one in the logs was 4.7 s. */
        const val SELF_STOP_MS = 12_000L

        /**
         * Music that plays again before this did not stop. Between two songs, Android Auto reports STOPPED and then
         * PLAYING at most 1.6 s later (car logs of December 2026).
         */
        const val GAP_MS = 2_000L

        /**
         * A run that starts this soon after the repair time is not judged. At a normal start, the car can pause the
         * first run too: the logs have it up to 4.7 s after the link opened.
         */
        const val SETTLE_MS = 5_000L

        const val PLAYED_MS = 15_000L

        /** `0.7 s`. No String.format: it can print Arabic digits. */
        private fun seconds(ms: Long) = "${ms / 1000}.${ms % 1000 / 100} s"
    }
}
