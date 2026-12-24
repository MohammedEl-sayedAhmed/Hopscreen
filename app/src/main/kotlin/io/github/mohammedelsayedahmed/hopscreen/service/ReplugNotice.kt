package io.github.mohammedelsayedahmed.hopscreen.service

/**
 * When to ask the driver to plug the cable in again (#158).
 *
 * A cable start that Android lets through late can reach a QDLink car that has stopped serving the
 * link. In the drive log of #158 the start came 19.5 s after the plug-in: the car answered the first
 * messages, then read nothing, and each new session on the same plug-in read nothing. A start 5.5 s
 * after the plug-in worked. The phone is the USB accessory, so only the car can start the link again,
 * and it does so on a new plug-in. No app can force that: a USB reset needs a system permission.
 */
internal object ReplugNotice {
    /** A start this long after the plug-in is late. A start that Android takes at once comes under 1 s after it. */
    const val LATE_START_MS = 3_000L

    /** True for a start [delayMs] after the plug-in that is late. A negative delay means that the plug-in time is not known. */
    fun isLateStart(delayMs: Long): Boolean = delayMs >= LATE_START_MS

    /**
     * True when the driver must plug the cable in again: a session that started late ended with a transport
     * failure (the car stopped reading or answering) before the car showed the picture, and the app did not
     * ask yet for this plug-in.
     */
    fun shouldAsk(lateStart: Boolean, transportFailure: Boolean, carShowedPicture: Boolean, alreadyAsked: Boolean): Boolean =
        lateStart && transportFailure && !carShowedPicture && !alreadyAsked
}
