package io.github.mohammedelsayedahmed.hopscreen.link

/**
 * Whether the first message to a QDLink car waits for the phone's Bluetooth, and for how long (#282, AgDR-0038).
 *
 * When the car's Bluetooth connects after AppStatus, the first message, the car stops the music a few seconds after
 * each start (#131). A new plug-in with Bluetooth already up helped each time. So the app holds AppStatus back until
 * both of the phone's Bluetooth sound outputs are there: A2DP for music and SCO for calls.
 * **No car has shown yet that this keeps the music.** A late first message can also make the car stop the whole link
 * (#158), so the wait has a limit, and one link that the car stopped ends the waits. Turning the switch on
 * starts them again.
 *
 * One object for each opening of the car link. It has no clock and no Android types: each call gets the time in
 * milliseconds. After each call, the owner calls [tick] at the time that [nextDue] gives. All calls come from one thread.
 */
internal class BluetoothWait(
    /** When the cable went in. The limit counts from here, so a start that Android held back waits less, or not at all. */
    private val pluggedInAt: Long,
    private val memory: Memory,
    /** Sends the first message. Called one time, and only after [start] returned true. */
    private val sendFirst: () -> Unit,
    log: (String) -> Unit,
) {
    /** What the phone keeps from link to link. */
    interface Memory {
        /** A link with a QDLink car had both outputs at the same time. */
        var hadOutputs: Boolean
        /** Waits in a row that ended with no Bluetooth. */
        var missedWaits: Int
        /** The car stopped a link after a wait. Only the switch sets it back. */
        var refused: Boolean
    }

    private val log: (String) -> Unit = { log("late bluetooth: $it") }
    private var waitsSince: Long? = null
    /** When the first message went out after a wait. */
    private var sentAt: Long? = null
    private var missedHere = false

    /** The link opened. True: the first message waits, and [sendFirst] comes later. False: send it now. */
    fun start(now: Long, switchOn: Boolean, bluetoothOn: Boolean, outputsUp: Boolean): Boolean {
        if (outputsUp) remember()
        val noWait = when {
            !switchOn -> "the switch is off"
            outputsUp -> "both Bluetooth outputs are up"
            !bluetoothOn -> "Bluetooth is off"
            memory.refused -> "the car stopped an earlier link after a wait"
            !memory.hadOutputs -> "no earlier link had both Bluetooth outputs"
            memory.missedWaits >= MAX_MISSED -> "the last $MAX_MISSED waits ended with no Bluetooth"
            now >= pluggedInAt + LIMIT_MS -> "the cable went in ${seconds(now - pluggedInAt)} ago"
            else -> null
        }
        if (noWait != null) {
            log("the first message does not wait: $noWait")
            return false
        }
        waitsSince = now
        log("the first message waits for Bluetooth, at most ${seconds(pluggedInAt + LIMIT_MS - now)}")
        return true
    }

    /** Both outputs are up now. */
    fun outputsUp(now: Long) {
        remember()
        send(now, "both Bluetooth outputs are up")
    }

    private fun remember() {
        if (!memory.hadOutputs) memory.hadOutputs = true
        // Outputs that come after a missed wait of the same link are too late for it, so they do not undo the miss.
        if (!missedHere && memory.missedWaits != 0) memory.missedWaits = 0
    }

    /** When [tick] has work, or null. */
    fun nextDue(): Long? = if (waitsSince == null) null else pluggedInAt + LIMIT_MS

    fun tick(now: Long) {
        val due = nextDue() ?: return
        if (now < due) return
        missedHere = true
        memory.missedWaits++
        send(now, "no Bluetooth ${seconds(LIMIT_MS)} after the plug-in")
    }

    private fun send(now: Long, why: String) {
        val since = waitsSince ?: return
        waitsSince = null
        sentAt = now
        log("the first message waited ${seconds(now - since)}: $why")
        sendFirst()
    }

    /**
     * The link ended. [byWatchdog]: the car stopped reading or answering. An unplug and a tap on Stop are no such end.
     * [carShowedPicture]: the car showed the phone's picture in this link.
     */
    fun linkEnded(now: Long, byWatchdog: Boolean, carShowedPicture: Boolean) {
        waitsSince?.let {
            waitsSince = null
            log("the first message waited ${seconds(now - it)}: the link ended before it")
        }
        val sent = sentAt ?: return
        if (!byWatchdog || carShowedPicture || now - sent > REFUSAL_MS) return
        memory.refused = true
        log("the car stopped the link after the wait, so no later link waits")
    }

    companion object {
        /**
         * The latest time for the first message, from the plug-in on. In 11 of 12 links with the fault, both outputs were
         * up within 10 s, and in the last one at 12.0 s. A first message after 5.7 s was fine, and after 19.8 s the car
         * stopped reading (#158). Nothing is known between the two, so this is a cap and no safe value.
         */
        const val LIMIT_MS = 12_000L

        const val MAX_MISSED = 3

        /**
         * A car that stops the link this soon after the first message did not take the wait. The watchdogs need at most
         * about 30 s for it. A link can also run for an hour with the QDLink page closed, and then end when the car turns
         * off. That says nothing about the wait.
         */
        const val REFUSAL_MS = 60_000L

        /** `0.7 s`. No String.format: it can print Arabic digits. */
        fun seconds(ms: Long) = "${ms / 1000}.${ms % 1000 / 100} s"
    }
}
