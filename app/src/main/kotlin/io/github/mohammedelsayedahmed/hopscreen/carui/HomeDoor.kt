package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/**
 * Whether Home shows. Without Android Auto it always does. While Android Auto runs, the exit icon opens it and
 * "All apps" closes it. [log] gets one line for each change, with the reason and nothing else.
 */
internal class HomeDoor(private val log: (String) -> Unit) {
    var open = false
        private set

    /** Android Auto's session, or null while none shows. */
    private var session: Any? = null

    /** Android Auto does not show. [screen] says why. */
    fun withoutAndroidAuto(screen: CarScreen) {
        session = null
        set(true, "Android Auto is ${screen.name}")
    }

    /** Android Auto shows. A new session comes to the front, and the same one leaves Home as it is. */
    fun withAndroidAuto(session: Any) {
        if (this.session === session) return
        this.session = session
        set(false, "Android Auto starts")
    }

    fun exitIcon() {
        if (session != null) set(true, "exit icon")
    }

    fun allApps() {
        if (session != null) set(false, "All apps")
    }

    /** The screen has a new size, and Home has no layout for it. */
    fun noLayout() = set(false, "no layout for this size")

    private fun set(open: Boolean, reason: String) {
        if (this.open == open) return
        this.open = open
        log("Home ${if (open) "opens" else "closes"}: $reason")
    }
}
