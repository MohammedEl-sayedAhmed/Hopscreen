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

    private val mamaRings = CallLook.of(listOf(call(State.RINGING)))
    private val mamaRuns = CallLook.of(listOf(call(State.ACTIVE)))
    private val engineer = CarCall(State.ACTIVE, "Emergency Maintenance Engineer", "+44 7700 900456", 2_000)

    /** The buttons of [look] show, and long enough to take a press. */
    private fun shows(look: CallLook) {
        buttons.show(look)
        nowMs += 1_000
    }

    @Test
    fun `Answer sends key 5, and Decline and Hang up send key 6`() {
        assertEquals(AaKeys.KEYCODE_CALL, CallButton.ANSWER.keycode)
        shows(mamaRings)
        for (button in listOf(CallButton.ANSWER, CallButton.DECLINE)) {
            assertTrue(buttons.press(button))
            nowMs += 1_000
        }
        shows(mamaRuns)
        assertTrue(buttons.press(CallButton.HANG_UP))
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
        shows(CallLook.of(listOf(call(State.ACTIVE), call(State.ON_HOLD, "Emergency Maintenance Engineer"))))
        assertTrue(buttons.press(CallButton.HANG_UP))
        nowMs += 300
        assertFalse(buttons.press(CallButton.HANG_UP))
        nowMs += 699
        assertFalse(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(6), sent)
        nowMs += 1
        assertTrue("one second after the first press, not after the last ignored one", buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(6, 6), sent)
        assertEquals("call button hang up: ignored, 300 ms after the last press", lines[1])
    }

    @Test
    fun `Hang up that comes where Answer stood takes no press of a double tap`() {
        shows(mamaRings)
        assertTrue(buttons.press(CallButton.ANSWER))
        nowMs += 200
        buttons.show(mamaRuns)
        nowMs += 100
        assertFalse(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(5), sent)
    }

    @Test
    fun `a button takes no press in the first second after another call came under it`() {
        // The finger is on its way to Hang up for Mama. She ends the call herself, and the call on hold takes her place.
        shows(CallLook.of(listOf(call(State.ACTIVE), engineer.copy(state = State.ON_HOLD))))
        buttons.show(CallLook.of(listOf(engineer)))
        nowMs += 400
        assertFalse("this would end the wrong call", buttons.press(CallButton.HANG_UP))
        nowMs += 599
        assertFalse(buttons.press(CallButton.HANG_UP))
        assertEquals(emptyList<Int>(), sent)
        assertEquals("call button hang up: ignored, 400 ms after the call or its place changed", lines[0])
        nowMs += 1
        assertTrue(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(6), sent)
    }

    @Test
    fun `a button takes no press in the first second after it took the place of another button`() {
        // Decline and Answer come where the music buttons stood, and where Hang up stood.
        for (before in listOf(CallLook.NONE, CallLook.of(listOf(engineer)))) {
            shows(before)
            buttons.show(CallLook.of(listOf(engineer, call(State.RINGING))))
            nowMs += 999
            assertFalse(buttons.press(CallButton.ANSWER))
            assertFalse(buttons.press(CallButton.DECLINE))
            nowMs += 1
        }
        // Hang up comes where Decline stood: the caller gave up, and the other call goes on.
        buttons.show(CallLook.of(listOf(engineer)))
        nowMs += 999
        assertFalse("this would end the wrong call", buttons.press(CallButton.HANG_UP))
        assertEquals(emptyList<Int>(), sent)
    }

    @Test
    fun `the same call in a new state keeps its button`() {
        shows(mamaRuns)
        for (state in listOf(State.MUTED, State.ON_HOLD, State.CONFERENCE, State.ACTIVE)) {
            buttons.show(CallLook.of(listOf(call(state, startedAtMs = 1_500))))
        }
        assertTrue(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(6), sent)
    }

    @Test
    fun `a button takes no press in the first second after one of two hidden callers ended the call`() {
        val hidden = CarCall(State.ACTIVE, null, null, 1_000)
        val other = CarCall(State.ON_HOLD, null, null, 9_000)
        shows(CallLook.of(listOf(hidden, other)))
        assertTrue("the buttons are locked", buttons.show(CallLook.of(listOf(other.copy(state = State.ACTIVE)))))
        nowMs += 999
        assertFalse("this would end the wrong call", buttons.press(CallButton.HANG_UP))
        nowMs += 1
        assertTrue(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(6), sent)
    }

    @Test
    fun `a button takes no press in the first second after Home opened under the finger`() {
        shows(mamaRuns)
        buttons.lock()
        nowMs += 999
        assertFalse(buttons.press(CallButton.HANG_UP))
        nowMs += 1
        assertTrue(buttons.press(CallButton.HANG_UP))
        assertEquals(listOf(6), sent)
    }

    @Test
    fun `a name without a letter is a number`() {
        fun textOf(name: String?, number: String? = NUMBER) = CarCall(State.ACTIVE, name, number, null).callerText()
        for (name in listOf("+44 7700 900456", "(07700) 900-456", "٠٧٧٠٠ ٩٠٠٤٥٦", "*100#")) {
            assertEquals(name, textOf(name)?.text)
            assertEquals(name, true, textOf(name)?.isNumber)
        }
        for (name in listOf(NAME, "ماما", "Mama 2", "妈妈")) {
            assertEquals(name, textOf(name)?.text)
            assertEquals(name, false, textOf(name)?.isNumber)
        }
        for (name in listOf(null, "", " ")) {
            assertEquals(NUMBER, textOf(name)?.text)
            assertEquals(true, textOf(name)?.isNumber)
            assertNull("a hidden caller", textOf(name, number = null))
        }
    }

    @Test
    fun `callers without a number are told apart by their names and by how many they are`() {
        val hidden = CarCall(State.ACTIVE, null, null, 1_000)
        assertTrue("one call with a new time", CallLook.of(listOf(hidden)).sameButtons(CallLook.of(listOf(hidden.copy(startedAtMs = 9_000)))))
        assertFalse("two calls", CallLook.of(listOf(hidden, hidden)).sameButtons(CallLook.of(listOf(hidden))))
        assertFalse(CallLook.of(listOf(hidden)).sameButtons(CallLook.of(listOf(hidden.copy(name = "Mama")))))
        assertTrue("a name that the phone finds later", mamaRuns.sameButtons(CallLook.of(listOf(call(State.ACTIVE, name = null)))))
        assertFalse(mamaRuns.sameButtons(mamaRings))
        assertTrue(CallLook.NONE.sameButtons(CallLook.of(emptyList())))
    }

    @Test
    fun `a button that no longer shows sends nothing`() {
        // The page is drawn a moment after the calls change. A press in that moment is for the button of before.
        shows(mamaRuns)
        shows(CallLook.of(listOf(call(State.ACTIVE), engineer.copy(state = State.RINGING))))
        assertFalse("key 6 would reject the call that rings", buttons.press(CallButton.HANG_UP))
        shows(mamaRuns)
        assertFalse(buttons.press(CallButton.ANSWER))
        assertFalse(buttons.press(CallButton.DECLINE))
        shows(CallLook.NONE)
        CallButton.entries.forEach { assertFalse(it.log, buttons.press(it)) }
        assertEquals(emptyList<Int>(), sent)
        assertEquals("call button hang up: ignored, it does not show", lines[0])
    }

    @Test
    fun `a key that did not go out is said and logged`() {
        shows(mamaRuns)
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
        buttons.show(mamaRings)
        buttons.press(CallButton.ANSWER)
        nowMs += 1_000
        buttons.press(CallButton.ANSWER)
        buttons.press(CallButton.DECLINE)
        buttons.press(CallButton.HANG_UP)
        assertEquals(4, lines.size)
        for (line in lines) for (personal in listOf(NAME, NUMBER, "7700")) assertFalse(line, personal in line)
    }
}
