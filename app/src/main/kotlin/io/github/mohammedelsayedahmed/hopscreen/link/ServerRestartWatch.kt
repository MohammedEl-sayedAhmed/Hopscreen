package io.github.mohammedelsayedahmed.hopscreen.link

/**
 * Decides when Android Auto's server is worth a new try after the "isn't responding" hint (#216). A silent server
 * answers only after a restart, so the try comes when the port was free and is taken again. A restart can be too
 * fast for the checks to see, so a port that stays taken gets a try after [RETRY_MS].
 */
internal class ServerRestartWatch(private val startedAt: Long) {
    private var wasFree = false

    /** Call with each check of the port. [now] is on the same clock as [startedAt], in ms. */
    fun shouldOpen(portTaken: Boolean, now: Long): Boolean {
        if (!portTaken) wasFree = true
        return portTaken && (wasFree || now - startedAt >= RETRY_MS)
    }

    companion object {
        const val RETRY_MS = 30_000L
    }
}
