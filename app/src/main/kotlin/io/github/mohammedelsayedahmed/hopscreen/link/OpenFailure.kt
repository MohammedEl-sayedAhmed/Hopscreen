package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection

/**
 * Why a cable start could not open the USB accessory (#147). [line] is what the log gets: one line when no accessory
 * is attached, because each reconnect try after a cable pull ends that way, and the stack trace for an [unexpected] error.
 */
internal class OpenFailure private constructor(
    val reason: String,
    val line: String,
    val notAttached: Boolean,
    val unexpected: Boolean,
) {
    companion object {
        /** [reconnectTry] is 0 for a start that is no reconnect try. A null [error] means that Android returned no accessory. */
        fun of(reconnectTry: Int, error: Exception?): OpenFailure {
            val notAttached = UsbAccessoryConnection.isNotAttached(error)
            val unexpected = error != null && !notAttached
            val reason = when {
                error == null -> "openAccessory() returned null"
                notAttached -> "no accessory attached"
                else -> "openAccessory() failed: ${error.javaClass.simpleName}"
            }
            val what = if (reconnectTry > 0) "reconnect try $reconnectTry failed" else "cable start failed"
            return OpenFailure(reason, "$what: ${if (unexpected) error!!.stackTraceToString() else reason}", notAttached, unexpected)
        }
    }
}
