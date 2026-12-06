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
 * Requests are rate limited. The wait after a request is [baseIntervalMs]. It doubles for each
 * request that the picture did not answer, up to [maxIntervalMs]. A recovery resets it.
 *
 * Thread safe: the receive thread calls [onVideoLoss] and [onKeyframe], a timer thread calls [check].
 */
class KeyframeRecoveryPolicy(
    private val stallMs: Long = STALL_MS,
    private val baseIntervalMs: Long = BASE_INTERVAL_MS,
    private val maxIntervalMs: Long = MAX_INTERVAL_MS,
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
     * The assembler dropped video data. Returns true when the caller must ask for a keyframe now.
     * Before the decoder shows its first frame the answer is false: the stream is still starting,
     * and a focus cycle then would only restart it.
     */
    @Synchronized
    fun onVideoLoss(nowMs: Long): Boolean {
        if (!everProgressed || !canRequest(nowMs)) return false
        markRequest(nowMs, Trigger.VIDEO_LOSS)
        return true
    }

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

    /** The number of the request that [onVideoLoss] just allowed, for the log line. */
    @Synchronized
    fun requestNumber(): Int = requestsSinceRecovery

    private fun canRequest(nowMs: Long): Boolean {
        if (requestsSinceRecovery == 0) return true
        val doublings = (requestsSinceRecovery - 1).coerceAtMost(MAX_DOUBLINGS)
        val wait = minOf(baseIntervalMs shl doublings, maxIntervalMs)
        return nowMs - lastRequestAt >= wait
    }

    private fun markRequest(nowMs: Long, trigger: Trigger) {
        lastRequestAt = nowMs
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
     */
    fun endsSession(mode: Long?, reason: Long?, videoThisConnection: Boolean, nowMs: Long): Boolean =
        mode == 2L && reason != 1L && videoThisConnection && !isOpen(nowMs)

    companion object {
        /** The gap between release and retake is 400 ms. This leaves room for a slow sender thread. */
        const val MAX_CYCLE_MS = 1_500L
        const val AFTER_RETAKE_MS = 2_000L
    }
}
