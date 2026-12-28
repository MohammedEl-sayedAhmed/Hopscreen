package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.aa.AaKeys
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall.State
import io.github.mohammedelsayedahmed.hopscreen.aa.KeyResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up callers. The numbers are from the range that is kept free for films. */
private const val NAME = "Mama"
private const val NUMBER = "+44 7700 900123"

private fun call(state: State, name: String? = NAME, startedAtMs: Long? = if (state == State.RINGING) null else 1_000) =
    CarCall(state, name, NUMBER, startedAtMs)

class CallLookTest {

    @Test
    fun `no call shows nothing`() {
        assertSame(CallLook.NONE, CallLook.of(emptyList()))
        assertNull(CallLook.NONE.call)
        assertNull(CallLook.NONE.running)
        assertEquals(PhoneCall.NONE, CallLook.NONE.phone)
    }

    @Test
    fun `a call that rings has a card and a ring, and no strip`() {
        val rings = call(State.RINGING)
        val look = CallLook.of(listOf(rings))
        assertSame(rings, look.call)
        assertEquals(PhoneCall.RINGS, look.phone)
        assertNull(look.running)
    }

    @Test
    fun `a call that runs has a card and a strip`() {
        for (state in listOf(State.ACTIVE, State.CONFERENCE, State.MUTED, State.ON_HOLD)) {
            val runs = call(state)
            val look = CallLook.of(listOf(runs))
            assertSame(state.name, runs, look.call)
            assertSame(state.name, runs, look.running)
            assertEquals(state.name, PhoneCall.RUNS, look.phone)
        }
    }

    @Test
    fun `a call that rings while another one runs shows first, and the strip hides`() {
        val rings = call(State.RINGING, "Emergency Maintenance Engineer")
        for (calls in listOf(listOf(call(State.ACTIVE), rings), listOf(rings, call(State.ACTIVE)))) {
            val look = CallLook.of(calls)
            assertSame(rings, look.call)
            assertEquals(PhoneCall.RINGS, look.phone)
            assertNull("Android Auto shows its own card, and the key for hang up can reject the ringing call", look.running)
        }
    }

    @Test
    fun `of two calls that run, the one that is not on hold shows`() {
        val held = call(State.ON_HOLD)
        for (state in listOf(State.ACTIVE, State.CONFERENCE, State.MUTED)) {
            val talks = call(state, "Emergency Maintenance Engineer")
            for (calls in listOf(listOf(held, talks), listOf(talks, held))) {
                val look = CallLook.of(calls)
                assertSame(talks, look.call)
                assertSame(talks, look.running)
                assertEquals(PhoneCall.RUNS, look.phone)
            }
        }
    }

    @Test
    fun `a call in a state that nobody knows shows nothing`() {
        assertEquals(CallLook.NONE, CallLook.of(listOf(call(State.UNKNOWN, startedAtMs = null))))
        val runs = call(State.ACTIVE)
        assertSame(runs, CallLook.of(listOf(call(State.UNKNOWN, startedAtMs = null), runs)).call)
    }

    @Test
    fun `the call time counts from the start of the call`() {
        val runs = call(State.ACTIVE, startedAtMs = 5_000)
        assertEquals("0:00", runs.timeAt(5_000))
        assertEquals("0:00", runs.timeAt(5_999))
        assertEquals("2:14", runs.timeAt(5_000 + 134_000))
        assertEquals("59:59", runs.timeAt(5_000 + 3_599_999))
        assertEquals("1:02:14", runs.timeAt(5_000 + 3_734_000))
        assertEquals("a clock that went back", "0:00", runs.timeAt(4_000))
    }

    @Test
    fun `a call without a known start has no time`() {
        assertNull(call(State.ACTIVE, startedAtMs = null).timeAt(9_000))
        assertNull(call(State.RINGING).timeAt(9_000))
    }

    @Test
    fun `the next second of the call time comes when the shown one ends`() {
        val runs = call(State.ACTIVE, startedAtMs = 5_000)
        assertEquals(1_000L, runs.msToNextSecond(5_000))
        assertEquals(1L, runs.msToNextSecond(5_999))
        assertEquals(600L, runs.msToNextSecond(134_400 + 5_000))
        assertEquals("a clock that went back", 1_000L, runs.msToNextSecond(4_000))
    }

    @Test
    fun `no text form shows the caller`() {
        val look = CallLook.of(listOf(call(State.ACTIVE), call(State.RINGING, "Emergency Maintenance Engineer")))
        val text = "$look ${look.call} ${look.running} ${CallLook.of(listOf(call(State.ON_HOLD)))}"
        for (personal in listOf(NAME, NUMBER, "Emergency", "7700")) assertFalse(text, personal in text)
    }

    // --- the buttons ---

    private val sent = mutableListOf<Int>()
    private val lines = mutableListOf<String>()
    private var nowMs = 50_000L
    private var result = KeyResult.SENT
    private val buttons = CallButtons(sendKey = { sent += it; result }, log = { lines += it }, now = { nowMs })

    @Test
    fun `Answer sends key 5, and Decline and Hang up send key 6`() {
        assertEquals(AaKeys.KEYCODE_CALL, CallButton.ANSWER.keycode)
        for (button in CallButton.entries) {
            assertTrue(buttons.press(button))
            nowMs += 1_000
        }
        assertEquals(listOf(5, 6, 6), sent)
        assertEquals(
            listOf(
                "call button answer: key 5 down+up sent",
                "call button decline: key 6 down+up sent",
                "call button hang up: key 6 down+up sent",
            ),
            lines,
        )
    }

    @Test
    fun `the new car screen declares the keys of the call buttons`() {
        CallButton.entries.forEach { assertTrue(it.log, it.keycode in AaKeys.SUPPORTED_WITH_NEW_SCREEN) }
    }

    @Test
    fun `a second press within one second sends nothing, so a double tap never ends two calls`() {
        assertTrue(buttons.press(CallButton.ANSWER))
        nowMs += 300
        assertFalse("Hang up stands where Answer stood", buttons.press(CallButton.HANG_UP))
        nowMs += 699
        assertFalse(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(5), sent)
        nowMs += 1
        assertTrue("one second after the first press, not after the last ignored one", buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(5, 6), sent)
        assertEquals("call button hang up: ignored, 300 ms after the last press", lines[1])
    }

    @Test
    fun `a key that did not go out is said and logged`() {
        result = KeyResult.NO_SESSION
        assertFalse(buttons.press(CallButton.HANG_UP))
        nowMs += 1_000
        result = KeyResult.FAILED
        assertFalse(buttons.press(CallButton.HANG_UP))
        assertEquals(
            listOf(
                "call button hang up: key 6 not sent, no Android Auto session that takes it",
                "call button hang up: key 6 send failed",
            ),
            lines,
        )
    }

    @Test
    fun `the log of the buttons never has the caller`() {
        buttons.press(CallButton.ANSWER)
        buttons.press(CallButton.DECLINE)
        for (line in lines) for (personal in listOf(NAME, NUMBER)) assertFalse(line, personal in line)
    }
}
