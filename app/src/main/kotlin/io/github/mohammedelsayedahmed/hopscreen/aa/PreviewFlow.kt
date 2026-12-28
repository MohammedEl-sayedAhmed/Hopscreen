package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.link.CarSession
import io.github.mohammedelsayedahmed.hopscreen.link.ServerRestartWatch
import io.github.mohammedelsayedahmed.hopscreen.ui.isCarConnected
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/**
 * The way from the start guide to Android Auto and back, for Car Preview with the new car screen (#259). The steps and
 * the pages are the ones of a car link. [CarSession] keeps its own flow, because that one also serves the wireless
 * change of links, the notices for a driver and the restart of a frozen picture. The preview needs none of these: the
 * tester sees the page and can go back.
 *
 * [run] blocks. It ends when [Stage.start] gives no session, or with an [InterruptedException] when its thread is
 * interrupted.
 */
internal class PreviewFlow(private val stage: Stage) {

    /** What the flow needs from the phone. */
    interface Stage {
        /** Milliseconds of a clock that never goes back. */
        fun now(): Long
        /** Waits. True, and at once, when somebody taps the button of the start guide. */
        fun pause(ms: Long): Boolean
        fun serverRuns(): Boolean
        fun show(screen: CarScreen)
        /** Starts a session and shows its picture. Null when Android Auto belongs to a car now. */
        fun start(): Session?
    }

    /** One session with Android Auto. */
    interface Session {
        /** Null while the session tries. True when the server took the connection and never answered. */
        val gaveUp: Boolean?
        val ended: Boolean
        val connected: Boolean
        val hadVideo: Boolean
        /** The time since the last picture, or since the start. */
        val quietMs: Long
        fun stop()
    }

    private enum class End { EXIT, NO_ANSWER, SILENT_SERVER, SERVER_LOST }

    fun run() {
        while (true) {
            waitForServer()
            stage.show(CarScreen.STARTING)
            // Android Auto needs a moment to close the session before.
            stage.pause(AFTER_A_SESSION_MS)
            val session = stage.start() ?: return
            when (watch(session)) {
                End.EXIT -> {
                    stage.show(CarScreen.CLOSED)
                    while (!stage.pause(SERVER_POLL_MS)) Unit
                }
                End.NO_ANSWER -> waitForRestart(silentServer = false)
                End.SILENT_SERVER -> waitForRestart(silentServer = true)
                End.SERVER_LOST -> Unit
            }
        }
    }

    private fun waitForServer() {
        if (stage.serverRuns()) return
        stage.show(CarScreen.WAITING)
        while (!stage.serverRuns()) stage.pause(SERVER_POLL_MS)
    }

    /** A server that did not answer is worth a new try after a restart, after some time, or when the tester asks for it. */
    private fun waitForRestart(silentServer: Boolean) {
        stage.show(CarScreen.NOT_RESPONDING)
        val restart = ServerRestartWatch(stage.now(), ServerRestartWatch.retryMs(silentServer))
        do {
            val asked = stage.pause(WATCH_MS)
        } while (!asked && !restart.shouldOpen(stage.serverRuns(), stage.now()))
    }

    /** Waits for the end of [session]. A session that lost its server never ends by itself, because it always tries again. */
    private fun watch(session: Session): End {
        var lostAt: Long? = null
        while (true) {
            stage.pause(WATCH_MS)
            session.gaveUp?.let { silent -> return if (silent) End.SILENT_SERVER else End.NO_ANSWER }
            if (session.ended) return End.EXIT
            if (!session.hadVideo && session.quietMs > FIRST_PICTURE_MS) return End.NO_ANSWER.also { session.stop() }
            if (session.hadVideo && !session.connected) {
                val since = lostAt ?: stage.now().also { lostAt = it }
                if (CarSession.lostServer(connectionActive = false, inactiveForMs = stage.now() - since)) return End.SERVER_LOST.also { session.stop() }
            } else {
                lostAt = null
            }
        }
    }

    companion object {
        private const val AFTER_A_SESSION_MS = 2_000L
        private const val SERVER_POLL_MS = 2_000L
        private const val WATCH_MS = 1_000L
        private const val FIRST_PICTURE_MS = 60_000L

        /** True when the preview must leave Android Auto alone: a car is connected, or its session waits for the next link. */
        fun carHasAndroidAuto(car: ConnectionSnapshot, sessionRuns: Boolean) = car.phase.isCarConnected() || sessionRuns
    }
}
