package io.github.mohammedelsayedahmed.hopscreen.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fake clock is the `now` argument. */
class FocusCycleWindowTest {

    private val window = FocusCycleWindow()

    @Test
    fun `the window is closed before any cycle`() {
        assertFalse(window.isOpen(0))
        assertFalse(window.isOpen(1_000_000))
    }

    @Test
    fun `the window is open from the release until 2 s after the retake`() {
        window.begin(10_000)
        assertTrue(window.isOpen(10_000))
        assertTrue(window.isOpen(10_400))
        window.retaken(10_400)
        assertTrue(window.isOpen(12_399))
        assertFalse(window.isOpen(12_400))
    }

    @Test
    fun `a retake that comes late moves the end of the window with it`() {
        window.begin(10_000)
        window.retaken(11_200)
        assertTrue(window.isOpen(13_199))
        assertFalse(window.isOpen(13_200))
    }

    @Test
    fun `a cycle whose retake never goes out still closes`() {
        window.begin(10_000)
        assertTrue(window.isOpen(11_499 + 2_000))
        assertFalse(window.isOpen(10_000 + 1_500 + 2_000))
    }

    @Test
    fun `a second cycle opens the window again`() {
        window.begin(10_000)
        window.retaken(10_400)
        assertFalse(window.isOpen(20_000))
        window.begin(20_000)
        assertTrue(window.isOpen(20_100))
        window.retaken(20_400)
        assertTrue(window.isOpen(22_399))
        assertFalse(window.isOpen(22_400))
    }

    @Test
    fun `a NATIVE request ends the session outside the window, as before`() {
        assertTrue(window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 5_000))
        assertTrue(window.endsSession(mode = 2, reason = null, videoThisConnection = true, nowMs = 5_000))
    }

    @Test
    fun `the old exceptions still hold outside the window`() {
        assertFalse(window.endsSession(mode = 2, reason = 1, videoThisConnection = true, nowMs = 5_000))
        assertFalse(window.endsSession(mode = 2, reason = 0, videoThisConnection = false, nowMs = 5_000))
        assertFalse(window.endsSession(mode = 1, reason = 0, videoThisConnection = true, nowMs = 5_000))
    }

    @Test
    fun `a NATIVE request inside our cycle keeps the session until 2 s after the retake`() {
        window.begin(10_000)
        assertFalse(window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 10_200))
        window.retaken(10_400)
        assertFalse(window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 12_399))
        assertTrue(window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 12_400))
    }

    @Test
    fun `Home keeps the session, and without Home the exit icon ends it as before`() {
        assertFalse(window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 5_000) { true })
        assertTrue(window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 5_000) { false })
    }

    @Test
    fun `only the exit icon opens Home`() {
        var opened = 0
        val openHome = { opened++; true }
        // The phone's screen went off, the request at the start of a session, and Android Auto that takes the screen.
        window.endsSession(mode = 2, reason = 1, videoThisConnection = true, nowMs = 5_000, openHome)
        window.endsSession(mode = 2, reason = 0, videoThisConnection = false, nowMs = 5_000, openHome)
        window.endsSession(mode = 1, reason = 0, videoThisConnection = true, nowMs = 5_000, openHome)
        // An answer to our own focus cycle.
        window.begin(10_000)
        window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 10_200, openHome)
        assertEquals(0, opened)
        window.retaken(10_400)
        window.endsSession(mode = 2, reason = 0, videoThisConnection = true, nowMs = 12_400, openHome)
        assertEquals(1, opened)
    }
}
