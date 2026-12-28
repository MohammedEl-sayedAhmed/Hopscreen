package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaKeys
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall.State
import io.github.mohammedelsayedahmed.hopscreen.aa.KeyResult

/** What the Phone button of the bar says about the calls. */
internal enum class PhoneCall { NONE, RINGS, RUNS }

/**
 * Which call the car screen shows (#257, docs/car-screen.md). [call] is the one on the card of Home, and [phone] is the
 * look of the Phone button. No text form shows the caller: [CarCall] prints only its state.
 */
internal data class CallLook(val call: CarCall?, val phone: PhoneCall) {
    /**
     * The call for the strip over Android Auto. Null while anything rings: Android Auto shows its own card there, and
     * the key for "hang up" can reject the ringing call.
     */
    val running get() = call.takeIf { phone == PhoneCall.RUNS }

    /** True when [button] stands under [call]: Decline and Answer while it rings, and Hang up while it runs. */
    fun has(button: CallButton) = phone == if (button == CallButton.HANG_UP) PhoneCall.RUNS else PhoneCall.RINGS

    /** True when [other] has the same buttons for the same caller. The phone names a call only by its number and name. */
    fun sameButtons(other: CallLook): Boolean {
        if (phone != other.phone) return false
        val mine = call ?: return other.call == null
        val theirs = other.call ?: return false
        return mine.number == theirs.number && (mine.number != null || mine.name == theirs.name)
    }

    companion object {
        val NONE = CallLook(null, PhoneCall.NONE)

        /** A ringing call comes first, then one that is not on hold. A state that nobody knows shows nothing. */
        fun of(calls: List<CarCall>): CallLook {
            calls.firstOrNull { it.state == State.RINGING }?.let { return CallLook(it, PhoneCall.RINGS) }
            val runs = calls.firstOrNull { it.state == State.ACTIVE || it.state == State.CONFERENCE || it.state == State.MUTED }
                ?: calls.firstOrNull { it.state == State.ON_HOLD }
                ?: return NONE
            return CallLook(runs, PhoneCall.RUNS)
        }
    }
}

/** The call time at [nowMs], a time of [AaCarData.nowMs]: "2:14", then "1:02:14". Null while the start is not known. */
internal fun CarCall.timeAt(nowMs: Long): String? = startedAtMs?.let { songTime(nowMs - it) }

/** How long the time of [timeAt] stays as it is. */
internal fun CarCall.msToNextSecond(nowMs: Long): Long {
    val runsFor = (nowMs - (startedAtMs ?: nowMs)).coerceAtLeast(0)
    return 1_000 - runsFor % 1_000
}

/** The buttons of a call. [log] goes into the log, so it never changes. */
internal enum class CallButton(val log: String, val keycode: Int) {
    ANSWER("answer", AaKeys.KEYCODE_CALL),
    DECLINE("decline", AaKeys.KEYCODE_ENDCALL),
    HANG_UP("hang up", AaKeys.KEYCODE_ENDCALL),
}

/**
 * Sends the key of a call button, and never for a call that the driver did not mean. [sendKey] says what became of one
 * key. Each press writes one line to [log], with the button and the key, and nothing about the caller.
 *
 * A press does nothing in three cases:
 * - within [gapMs] after a press that was taken: Hang up comes where Answer stood, and a double tap must never end two calls.
 * - within [gapMs] after [show] brought another call or other buttons: the finger was on its way to what stood there
 *   before. Of two calls, the second one takes the place of the first when that one ends.
 * - when its button does not show: the page is drawn a moment after the calls change.
 */
internal class CallButtons(
    private val sendKey: (keycode: Int) -> KeyResult,
    private val log: (String) -> Unit,
    private val now: () -> Long = AaCarData::nowMs,
    private val gapMs: Long = GAP_MS,
) {
    private var lastAt: Long? = null
    private var shown = CallLook.NONE
    private var shownAt: Long? = null

    /** The calls now look like [look]. A new state or a new time of the same call changes no button. */
    @Synchronized
    fun show(look: CallLook) {
        if (!look.sameButtons(shown)) shownAt = now()
        shown = look
    }

    /** True when the key went out. */
    @Synchronized
    fun press(button: CallButton): Boolean {
        val at = now()
        if (!shown.has(button)) {
            log("call button ${button.log}: ignored, it does not show")
            return false
        }
        val shownFor = shownAt?.let { at - it }
        if (shownFor != null && shownFor in 0 until gapMs) {
            log("call button ${button.log}: ignored, $shownFor ms after the call or its buttons changed")
            return false
        }
        val age = lastAt?.let { at - it }
        if (age != null && age in 0 until gapMs) {
            log("call button ${button.log}: ignored, $age ms after the last press")
            return false
        }
        lastAt = at
        val result = sendKey(button.keycode)
        log("call button ${button.log}: key ${button.keycode} ${result.log}")
        return result == KeyResult.SENT
    }

    companion object {
        const val GAP_MS = 1_000L
    }
}
