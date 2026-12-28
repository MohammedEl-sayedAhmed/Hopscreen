package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way between the start guide and Android Auto in Car Preview with the new car screen (#259). */
class PreviewFlowTest {

    private class Session : PreviewFlow.Session {
        override var gaveUp: Boolean? = null
        override var ended = false
        override var connected = true
        override var hadVideo = true
        override var quietMs = 0L
        var stopped = false
        override fun stop() { stopped = true; ended = true }
    }

    /** A phone with a clock of its own. [events] change it at their time. */
    private class Phone(var server: Boolean = true, private val events: Map<Long, Phone.() -> Unit> = emptyMap()) : PreviewFlow.Stage {
        var clock = 0L
        var tapped = false
        var carCame = false
        val steps = mutableListOf<String>()
        val sessions = mutableListOf<Session>()
        val session get() = sessions.last()
        /** What each new session is like. */
        var next: Session.() -> Unit = {}

        override fun now() = clock
        override fun pause(ms: Long): Boolean {
            val from = clock
            clock += ms
            events.filterKeys { it in (from + 1)..clock }.toSortedMap().values.forEach { it() }
            if (clock > 300_000) throw InterruptedException()
            return tapped.also { tapped = false }
        }
        override fun serverRuns() = server
        override fun show(screen: io.github.mohammedelsayedahmed.hopscreen.video.CarScreen) { steps += "${clock / 1000} $screen" }
        override fun start(): PreviewFlow.Session? {
            if (carCame) return null
            steps += "${clock / 1000} session"
            return Session().also(next).also { sessions += it }
        }

        /** Runs the flow until the end of the clock, or until it ends by itself. True for the second. */
        fun run(): Boolean = try { PreviewFlow(this).run(); true } catch (_: InterruptedException) { false }
    }

    @Test
    fun `a running server gives a session at once, and it stays`() {
        val phone = Phone()
        assertFalse(phone.run())
        assertEquals(listOf("0 STARTING", "2 session"), phone.steps)
        assertFalse(phone.session.stopped)
    }

    @Test
    fun `without a server the guide shows, and the session starts by itself when the server runs`() {
        val phone = Phone(server = false, events = mapOf(9_000L to { server = true }))
        phone.run()
        assertEquals(listOf("0 WAITING", "10 STARTING", "12 session"), phone.steps)
    }

    @Test
    fun `an end of the session shows the guide until a tap`() {
        val phone = Phone(events = mapOf(20_000L to { session.ended = true }, 60_000L to { tapped = true }))
        phone.run()
        assertEquals(listOf("0 STARTING", "2 session", "20 CLOSED", "60 STARTING", "62 session"), phone.steps)
    }

    @Test
    fun `a server that does not answer gets a new try after a restart or after some time`() {
        fun retry(silent: Boolean, restart: Boolean): List<String> {
            val events = mutableMapOf<Long, Phone.() -> Unit>(10_000L to { session.gaveUp = silent; next = {} })
            if (restart) { events[12_000L] = { server = false }; events[14_000L] = { server = true } }
            return Phone(events = events).also { it.run() }.steps.drop(2)
        }
        assertEquals(listOf("10 NOT_RESPONDING", "15 STARTING", "17 session"), retry(silent = false, restart = false))
        assertEquals(listOf("10 NOT_RESPONDING", "40 STARTING", "42 session"), retry(silent = true, restart = false))
        assertEquals(listOf("10 NOT_RESPONDING", "14 STARTING", "16 session"), retry(silent = true, restart = true))
    }

    @Test
    fun `a tap on the guide tries again at once`() {
        val phone = Phone(events = mapOf(10_000L to { session.gaveUp = true }, 13_000L to { tapped = true }))
        phone.run()
        assertEquals(listOf("10 NOT_RESPONDING", "13 STARTING", "15 session"), phone.steps.drop(2))
    }

    @Test
    fun `a lost server ends the session after 30 seconds and shows the guide`() {
        val phone = Phone(events = mapOf(10_000L to { session.connected = false; server = false }))
        phone.run()
        assertEquals(listOf("40 WAITING"), phone.steps.drop(2))
        assertTrue(phone.session.stopped)
    }

    @Test
    fun `a short break of the connection does not end the session`() {
        val events = mapOf<Long, Phone.() -> Unit>(
            10_000L to { session.connected = false }, 30_000L to { session.connected = true },
            50_000L to { session.connected = false }, 70_000L to { session.connected = true },
        )
        val phone = Phone(events = events)
        phone.run()
        assertEquals(1, phone.sessions.size)
        assertFalse(phone.session.stopped)
    }

    @Test
    fun `no picture for a minute shows that Android Auto does not respond`() {
        val phone = Phone(events = mapOf(30_000L to { session.quietMs = 60_001; next = {} }))
        phone.next = { hadVideo = false; connected = false }
        phone.run()
        assertEquals("30 NOT_RESPONDING", phone.steps[2])
        assertTrue(phone.sessions.first().stopped)
    }

    @Test
    fun `the flow ends when a car has Android Auto`() {
        val atOnce = Phone().apply { carCame = true }
        assertTrue(atOnce.run())
        assertEquals(listOf("0 STARTING"), atOnce.steps)
        val later = Phone(events = mapOf(20_000L to { session.ended = true; carCame = true }, 30_000L to { tapped = true }))
        assertTrue(later.run())
        assertEquals(1, later.sessions.size)
    }

    @Test
    fun `a car comes first, and so does a session that waits for the car's next link`() {
        fun blocked(phase: ConnectionPhase, sessionRuns: Boolean = false) =
            PreviewFlow.carHasAndroidAuto(ConnectionSnapshot(phase = phase), sessionRuns)
        val car = setOf(ConnectionPhase.ATTACHED, ConnectionPhase.STREAMING, ConnectionPhase.RECONNECTING)
        for (phase in ConnectionPhase.entries) {
            assertEquals("$phase", phase in car, blocked(phase))
            assertTrue("$phase", blocked(phase, sessionRuns = true))
        }
    }
}
