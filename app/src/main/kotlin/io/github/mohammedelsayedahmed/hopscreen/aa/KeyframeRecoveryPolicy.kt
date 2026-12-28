package io.github.mohammedelsayedahmed.hopscreen.aa

/**
 * Decides when the app asks the phone for a new keyframe, and when the picture has come back (#83).
 *
 * A lost piece of a video message leaves the phone's video decoder with nothing to show until the
 * next keyframe, and Android Auto sends one only every 35-55 s. This class has no clock, no I/O
 * and no Android types. The caller passes the time and the frame counters, so a JVM test covers it.
 *
 * Two events ask for a keyframe:
 * - [onVideoLoss]: the message assembler dropped something on the video channel.
 * - [check] sees a stall: frames go into a live decoder, but it shows no new frame for [stallMs].
 *
 * Requests are rate limited:
 * - The wait after a request is [baseIntervalMs]. It doubles for each request that the picture did
 *   not answer, up to [maxIntervalMs]. A recovery resets the doubling.
 * - The next request also waits [baseIntervalMs] after a recovery, so two focus cycles never overlap.
 * - At most [maxCycles] requests in any [budgetWindowMs]. A release across a healthy stream is a
 *   known risk on some phones (see AgDR-0008), so the number of cycles has an end. A request that
 *   the budget refuses is noted once for each [SKIP_NOTE_INTERVAL_MS], see [takeSkipNote].
 *
 * Thread safe: the receive thread calls [onVideoLoss] and [onKeyframe], a timer thread calls [check].
 */
class KeyframeRecoveryPolicy(
    private val stallMs: Long = STALL_MS,
    private val baseIntervalMs: Long = BASE_INTERVAL_MS,
    private val maxIntervalMs: Long = MAX_INTERVAL_MS,
    private val maxCycles: Int = MAX_CYCLES,
    private val budgetWindowMs: Long = BUDGET_WINDOW_MS,
) {

    enum class Trigger(val text: String) {
        VIDEO_LOSS("lost video data"),
        DECODER_STALL("decoder stall"),
    }

    sealed interface Action {
        data object None : Action

        /** Ask the phone for a keyframe now. [stalledMs] is how long the decoder showed nothing. */
        data class Request(val trigger: Trigger, val number: Int, val stalledMs: Long) : Action

        /** The picture is back [tookMs] after the first unanswered request. */
        data class Recovered(val trigger: Trigger, val tookMs: Long, val requests: Int) : Action
    }

    private var lastRequestAt = Long.MIN_VALUE
    private var lastRecoveryAt = Long.MIN_VALUE
    private val cycleTimes = ArrayDeque<Long>()
    private var skipNote: String? = null
    private var lastSkipNoteAt = Long.MIN_VALUE
    private var requestsSinceRecovery = 0
    private var pendingTrigger: Trigger? = null
    private var pendingSince = 0L
    private var keyframeSinceRequest = false

    private var started = false
    private var lastDecoded = 0L
    private var lastFed = 0L
    private var lastFedAt = 0L
    private var lastProgressAt = 0L
    private var everProgressed = false

    /**
     * The assembler dropped video data. Returns the number of the request when the caller must ask
     * for a keyframe now, else 0. Before the decoder shows its first frame the answer is 0: the
     * stream is still starting, and a focus cycle then would only restart it.
     */
    @Synchronized
    fun onVideoLoss(nowMs: Long): Int {
        if (!everProgressed || !canRequest(nowMs)) return 0
        markRequest(nowMs, Trigger.VIDEO_LOSS)
        return requestsSinceRecovery
    }

    /** A note about a request that the cycle budget refused, at most one for each interval. Else null. */
    @Synchronized
    fun takeSkipNote(): String? = skipNote.also { skipNote = null }

    /** A keyframe arrived from the phone. */
    @Synchronized
    fun onKeyframe() {
        if (pendingTrigger != null) keyframeSinceRequest = true
    }

    /**
     * Call about every 500 ms. [fed] counts the frames put into a live decoder. [decoded] counts the
     * frames the decoder produced.
     */
    @Synchronized
    fun check(nowMs: Long, fed: Long, decoded: Long): Action {
        if (!started) {
            started = true
            lastDecoded = decoded
            lastFed = fed
            lastFedAt = nowMs
            lastProgressAt = nowMs
            return Action.None
        }
        val progressed = decoded != lastDecoded
        if (fed != lastFed) lastFedAt = nowMs
        lastDecoded = decoded
        lastFed = fed

        if (progressed) {
            lastProgressAt = nowMs
            everProgressed = true
            val trigger = pendingTrigger
            if (trigger != null && (trigger == Trigger.DECODER_STALL || keyframeSinceRequest)) {
                val action = Action.Recovered(trigger, nowMs - pendingSince, requestsSinceRecovery)
                pendingTrigger = null
                keyframeSinceRequest = false
                requestsSinceRecovery = 0
                lastRecoveryAt = nowMs
                return action
            }
            return Action.None
        }

        // No frames went in for a while: a still screen sends no video, so this is not a stall.
        if (nowMs - lastFedAt > IDLE_MS) {
            lastProgressAt = nowMs
            return Action.None
        }
        val stalledMs = nowMs - lastProgressAt
        if (everProgressed && stalledMs >= stallMs && canRequest(nowMs)) {
            markRequest(nowMs, Trigger.DECODER_STALL)
            return Action.Request(Trigger.DECODER_STALL, requestsSinceRecovery, stalledMs)
        }
        return Action.None
    }

    private fun canRequest(nowMs: Long): Boolean {
        val doublings = (requestsSinceRecovery - 1).coerceIn(0, MAX_DOUBLINGS)
        val wait = minOf(baseIntervalMs shl doublings, maxIntervalMs)
        if (lastRequestAt != Long.MIN_VALUE && nowMs - lastRequestAt < wait) return false
        if (lastRecoveryAt != Long.MIN_VALUE && nowMs - lastRecoveryAt < baseIntervalMs) return false
        while (cycleTimes.isNotEmpty() && nowMs - cycleTimes.first() >= budgetWindowMs) cycleTimes.removeFirst()
        if (cycleTimes.size >= maxCycles) {
            if (lastSkipNoteAt == Long.MIN_VALUE || nowMs - lastSkipNoteAt >= SKIP_NOTE_INTERVAL_MS) {
                lastSkipNoteAt = nowMs
                val oldest = cycleTimes.firstOrNull()
                val freeInMs = if (oldest == null) 0L else budgetWindowMs - (nowMs - oldest)
                skipNote = "$maxCycles focus cycles in the last ${budgetWindowMs / 60_000} min, " +
                    "next one possible in ${freeInMs / 1000} s"
            }
            return false
        }
        return true
    }

    private fun markRequest(nowMs: Long, trigger: Trigger) {
        lastRequestAt = nowMs
        cycleTimes.addLast(nowMs)
        requestsSinceRecovery++
        if (pendingTrigger == null) {
            pendingSince = nowMs
            keyframeSinceRequest = false
        }
        // A stall is the stronger sign: the picture is gone, not only damaged.
        if (pendingTrigger == null || trigger == Trigger.DECODER_STALL) pendingTrigger = trigger
    }

    companion object {
        /** Frames go in and nothing comes out for this long: the decoder is stalled. */
        const val STALL_MS = 2_000L
        const val BASE_INTERVAL_MS = 3_000L
        const val MAX_INTERVAL_MS = 30_000L

        /** At most this many focus cycles in any [BUDGET_WINDOW_MS]. The upstream source allows 3 for each session. */
        const val MAX_CYCLES = 3
        const val BUDGET_WINDOW_MS = 10 * 60_000L
        const val SKIP_NOTE_INTERVAL_MS = 30_000L

        /** No new input frame for this long means the screen is still, not that the decoder stalled. */
        const val IDLE_MS = 1_000L
        private const val MAX_DOUBLINGS = 10
    }
}

/**
 * The time around our own focus cycle (#83). The phone may answer our NATIVE release with a
 * `VIDEO_FOCUS_REQUEST` of its own, and the session handler ends the session on such a request in
 * NATIVE mode. Inside this window the handler stays PROJECTED and keeps the session.
 *
 * The window opens when the cycle starts and lasts until [afterRetakeMs] after the PROJECTED
 * message went out. If the retake never goes out, the window still closes at
 * [maxCycleMs] + [afterRetakeMs] after the start, so a failed cycle cannot keep the old
 * behaviour off for good. Thread safe.
 */
class FocusCycleWindow(
    private val maxCycleMs: Long = MAX_CYCLE_MS,
    private val afterRetakeMs: Long = AFTER_RETAKE_MS,
) {
    private var openUntil = Long.MIN_VALUE

    /** The cycle starts now: the NATIVE release is about to go out. */
    @Synchronized
    fun begin(nowMs: Long) {
        openUntil = maxOf(openUntil, nowMs + maxCycleMs + afterRetakeMs)
    }

    /** The PROJECTED message went out now. */
    @Synchronized
    fun retaken(nowMs: Long) {
        openUntil = nowMs + afterRetakeMs
    }

    @Synchronized
    fun isOpen(nowMs: Long): Boolean = nowMs < openUntil

    /**
     * Whether a `VIDEO_FOCUS_REQUEST` ends the session. NATIVE (2) is the driver's Exit, unless the
     * reason is PHONE_SCREEN_OFF (1). Phones also send one at startup, so it counts only after video
     * arrived on this connection. Inside our own focus cycle it never ends the session.
     *
     * [openHome] runs only for the driver's Exit. It returns true when our own Home page takes the screen (#250,
     * AgDR-0029): then the session goes on below it.
     */
    fun endsSession(
        mode: Long?, reason: Long?, videoThisConnection: Boolean, nowMs: Long, openHome: () -> Boolean = { false },
    ): Boolean = mode == 2L && reason != 1L && videoThisConnection && !isOpen(nowMs) && !openHome()

    companion object {
        /** The gap between release and retake is 400 ms. This leaves room for a slow sender thread. */
        const val MAX_CYCLE_MS = 1_500L
        const val AFTER_RETAKE_MS = 2_000L
    }
}
