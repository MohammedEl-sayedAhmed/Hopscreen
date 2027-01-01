package io.github.mohammedelsayedahmed.hopscreen.service

import io.github.mohammedelsayedahmed.hopscreen.link.QdTransport

/**
 * When to ask the driver to plug the cable in again. There are two reasons, each with its own text, and never two
 * notices at the same time.
 *
 * **The car stopped serving a late start (#158).** A cable start that Android lets through late can reach a
 * QDLink car that has stopped serving the link. In the drive log of #158 the start came 19.5 s after the
 * plug-in: the car answered the first messages, then stopped reading, and each new session on the same plug-in
 * read nothing. A start 5.5 s after the plug-in worked. The phone is the USB accessory, so only the car can start the link again,
 * and it does so on a new plug-in. No app can force that: a USB reset needs a system permission.
 * A first message that waited for Bluetooth comes late in the same way (`BluetoothWait`, #282).
 *
 * Only a session that the link's watchdog closed means that the car stopped. An unplug ends a session too,
 * with a failed read or write. The phone reports that end before or after it reports the unplug, so the end
 * alone does not show that the cable is out.
 *
 * **The car stops the music (#233).** That happens when the car's Bluetooth connected after the cable
 * (`LateBluetooth`). This notice comes at most one time for each plug-in, and it stays until the cable is out.
 *
 * [show] posts the first notice with the reason of the closed session, [showMusic] posts the second one, and [takeAway]
 * removes the one that shows. The service calls the functions on its main thread.
 */
internal class ReplugNotice(
    private val show: (closeReason: String) -> Unit,
    private val showMusic: () -> Unit,
    private val takeAway: () -> Unit,
) {
    private var pluggedIn = false
    private var lateStart = false
    private var carShowedPicture = false
    private var asked = false
    private var musicAsked = false

    /** A cable start reached the service [delayMs] after the plug-in; negative when the plug-in time is not known. */
    fun cableStarted(delayMs: Long) {
        pluggedIn = true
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
     * A session of this plug-in ended. Asks once when the car stopped serving it: the session started late or its
     * first message [waited] for Bluetooth, the car showed no picture, and the watchdog closed it.
     */
    fun sessionEnded(closeReason: String, waited: Boolean = false) {
        if (!pluggedIn || !(lateStart || waited)) return
        if (carShowedPicture || asked || musicAsked || !QdTransport.isWatchdog(closeReason)) return
        asked = true
        show(closeReason)
    }

    /** The music stopped by itself after a late Bluetooth connection. Asks one time for each plug-in. */
    fun musicStopped() {
        if (!pluggedIn || musicAsked) return
        clear()
        musicAsked = true
        showMusic()
    }

    /** The cable is out, or the service stops. A session of this plug-in that ends after this asks nothing. */
    fun plugInOver() {
        pluggedIn = false
        lateStart = false
        clear()
        if (musicAsked) {
            musicAsked = false
            takeAway()
        }
    }

    private fun clear() {
        if (!asked) return
        asked = false
        takeAway()
    }

    companion object {
        /** A start this long after the plug-in is late. A start that Android takes at once comes under 1 s after it. */
        const val LATE_START_MS = 3_000L

        /** True for a start [delayMs] after the plug-in that is late. A negative delay means that the plug-in time is not known. */
        fun isLateStart(delayMs: Long): Boolean = delayMs >= LATE_START_MS
    }
}
