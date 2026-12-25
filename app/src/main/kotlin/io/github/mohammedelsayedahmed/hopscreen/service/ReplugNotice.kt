package io.github.mohammedelsayedahmed.hopscreen.service

/**
 * When to ask the driver to plug the cable in again (#158).
 *
 * A cable start that Android lets through late can reach a QDLink car that has stopped serving the
 * link. In the drive log of #158 the start came 19.5 s after the plug-in: the car answered the first
 * messages, then stopped reading, and each new session on the same plug-in read nothing. A start 5.5 s
 * after the plug-in worked. The phone is the USB accessory, so only the car can start the link again,
 * and it does so on a new plug-in. No app can force that: a USB reset needs a system permission.
 *
 * Only a session that the link's watchdog closed means that the car stopped. An unplug ends a session too,
 * with a failed read or write. The phone reports that end before or after it reports the unplug, so the end
 * alone does not show that the cable is out.
 *
 * [show] posts the notice with the reason of the closed session, and [takeAway] removes it. The service calls
 * the functions on its main thread.
 */
internal class ReplugNotice(private val show: (closeReason: String) -> Unit, private val takeAway: () -> Unit) {
    private var lateStart = false
    private var carShowedPicture = false
    private var asked = false

    /** A cable start reached the service [delayMs] after the plug-in; negative when the plug-in time is not known. */
    fun cableStarted(delayMs: Long) {
        lateStart = isLateStart(delayMs)
        carShowedPicture = false
        clear()
    }

    /** The car shows the picture: the link works, so the notice is wrong now. */
    fun carShowsPicture() {
        carShowedPicture = true
        clear()
    }

    /**
     * A session of this plug-in ended. Asks once when the car stopped serving it: the session started late,
     * the car showed no picture, and the watchdog closed it.
     */
    fun sessionEnded(closeReason: String) {
        if (!lateStart || carShowedPicture || asked || !closeReason.startsWith(WATCHDOG)) return
        asked = true
        show(closeReason)
    }

    /** The cable is out, or the service stops. A session of this plug-in that ends after this asks nothing. */
    fun plugInOver() {
        lateStart = false
        clear()
    }

    private fun clear() {
        if (!asked) return
        asked = false
        takeAway()
    }

    companion object {
        /** A start this long after the plug-in is late. A start that Android takes at once comes under 1 s after it. */
        const val LATE_START_MS = 3_000L

        /** How the reason of a session starts when the car stopped reading or answering (`QdTransport.watchdog`). */
        private const val WATCHDOG = "watchdog"

        /** True for a start [delayMs] after the plug-in that is late. A negative delay means that the plug-in time is not known. */
        fun isLateStart(delayMs: Long): Boolean = delayMs >= LATE_START_MS
    }
}
