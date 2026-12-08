package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder

/**
 * Whether the car shows the phone's picture in this session (#40, AgDR-0014). It is off at link-up. A key-frame
 * request from a QDLink car, or the first touch from any car, turns it on. The phone sees no sign that the car
 * leaves the picture, so only the end of the session turns it off.
 */
class CarPictureSignal(private val publish: (Boolean) -> Unit = ::publishToState) {
    private var shown = false

    /** The car proved it shows the picture. Repeated calls change nothing. */
    @Synchronized
    fun onShown() {
        if (shown) return
        shown = true
        publish(true)
    }

    /** The session starts or ends. */
    @Synchronized
    fun clear() {
        shown = false
        publish(false)
    }

    private companion object {
        fun publishToState(shown: Boolean) = ConnectionStateHolder.update { it.copy(carShowsPicture = shown) }
    }
}
