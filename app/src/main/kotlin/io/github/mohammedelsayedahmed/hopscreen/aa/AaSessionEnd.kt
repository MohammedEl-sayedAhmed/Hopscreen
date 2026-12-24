package io.github.mohammedelsayedahmed.hopscreen.aa

import java.io.EOFException
import java.net.SocketException

/**
 * Decides how an Android Auto session that ended in an exception is logged (#147). After a stop, a closed
 * connection is the normal end: one line, no trace. Every other exception goes to [failure].
 *
 * At a cable pull, Android Auto can close the connection some milliseconds before the car link stops the session.
 * So an `EOFException` in a session that still runs waits for [settle]. The session loop calls it after its retry
 * wait, or at once when a stop ends that wait. Used on the session thread only.
 */
internal class AaSessionEnd(
    private val log: (String) -> Unit,
    private val failure: (Exception) -> Unit,
) {
    private var waiting: EOFException? = null

    fun ended(e: Exception, stopped: Boolean) {
        when {
            stopped && (e is EOFException || e is SocketException) -> normalEnd(e)
            e is EOFException -> waiting = e
            else -> failure(e)
        }
    }

    /** Logs an end that waits: normal if the session is [stopped] by now, else a failure. */
    fun settle(stopped: Boolean) {
        val e = waiting ?: return
        waiting = null
        if (stopped) normalEnd(e) else failure(e)
    }

    private fun normalEnd(e: Exception) = log("session ended with the stop: connection closed (${e.javaClass.simpleName})")
}
