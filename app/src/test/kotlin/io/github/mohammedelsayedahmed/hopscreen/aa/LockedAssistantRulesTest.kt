package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.LockedAssistantRules.Phone
import io.github.mohammedelsayedahmed.hopscreen.aa.LockedAssistantRules.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #204: when the voice key follows a start of the phone's own assistant, and the line that says why. All times are made up. */
class LockedAssistantRulesTest {

    private val rules = LockedAssistantRules()
    private val inCar =
        Phone(locked = true, screenOn = true, assistantTalks = false, call = false, androidAutoOnCar = true, lastKeyAgeMs = null)
    private val start = 1_000_000L

    /** The phone's assistant runs from [from] for [length] ms; then the wait ends. */
    private fun run(from: Long = start, length: Long = 2_000, locked: Boolean = true, phone: Phone = inCar): Verdict {
        assertNull(rules.started(from, locked))
        assertTrue(rules.ended(from + length))
        return rules.decide(phone)!!
    }

    private fun assertNothing(reason: String, verdict: Verdict) {
        assertFalse(verdict.line, verdict.sendKey)
        assertTrue(verdict.line, verdict.line.endsWith(": nothing sent, $reason"))
    }

    // --- the failure ---

    @Test
    fun `a short start on a locked phone without a microphone request sends the key`() {
        assertEquals(
            Verdict(true, "the phone's assistant ran 2000 ms, phone locked at the start: " +
                "sending the voice key, Android Auto did not ask for the microphone"),
            run(),
        )
    }

    @Test
    fun `one start gives one verdict`() {
        run()
        assertNull(rules.decide(inCar))
        assertFalse(rules.ended(start + 5_000))
        assertNull(rules.stopped(start + 5_000))
    }

    // --- each rule alone keeps the key back ---

    @Test
    fun `an unlocked phone sends nothing`() {
        val verdict = run(locked = false, phone = inCar.copy(locked = false))
        assertEquals("the phone's assistant ran 2000 ms, phone unlocked at the start: nothing sent, the phone is not locked", verdict.line)
        assertFalse(verdict.sendKey)
    }

    @Test
    fun `a phone that was unlocked at the start or is unlocked at the end sends nothing`() {
        assertNothing("the phone is not locked", run(locked = false))
        assertNothing("the phone is not locked", run(phone = inCar.copy(locked = false)))
    }

    @Test
    fun `an assistant that ran 4 s or more did its work`() {
        assertTrue(run(length = 3_999).sendKey)
        assertNothing("it did not stop early", run(from = start + 60_000, length = 4_000))
    }

    @Test
    fun `a dark screen sends nothing`() {
        assertNothing("the phone's screen is off", run(phone = inCar.copy(screenOn = false)))
    }

    @Test
    fun `a microphone request after the start sends nothing`() {
        rules.started(start, locked = true)
        rules.microphoneRequest(start + 30)
        rules.ended(start + 2_000)
        assertNothing("Android Auto used the microphone 30 ms after the start", rules.decide(inCar)!!)
    }

    @Test
    fun `a microphone request in the wait sends nothing`() {
        rules.started(start, locked = true)
        rules.ended(start + 2_000)
        rules.microphoneRequest(start + 2_100)
        assertNothing("Android Auto used the microphone 2100 ms after the start", rules.decide(inCar)!!)
    }

    @Test
    fun `a microphone request just before the start sends nothing`() {
        rules.microphoneRequest(start - 140)
        assertNothing("Android Auto used the microphone 140 ms before the start", run())
    }

    // Android Auto's own assistant speaks its answer: the mode is on again, with no new microphone request.

    /** Android Auto listened, and closed the microphone [quiet] ms before the answer. Then it speaks for [length] ms. */
    private fun answer(quiet: Long, length: Long): Verdict {
        rules.microphoneRequest(start - quiet - 5_000) // open
        rules.microphoneRequest(start - quiet) // close
        return run(length = length)
    }

    @Test
    fun `a short answer 3 and a half seconds after the microphone closed sends nothing`() {
        assertNothing("Android Auto used the microphone 3500 ms before the start", answer(quiet = 3_500, length = 2_600))
    }

    @Test
    fun `an answer that lasts 4 point 9 s sends nothing`() {
        assertNothing("it did not stop early", answer(quiet = 3_400, length = 4_900))
    }

    @Test
    fun `a short answer that starts 11 s after the microphone closed sends nothing`() {
        assertNothing("Android Auto used the microphone 11000 ms before the start", answer(quiet = 11_000, length = 2_000))
    }

    @Test
    fun `an answer that follows the listening at once is the same talk`() {
        rules.started(start, locked = true)
        rules.microphoneRequest(start + 20)
        rules.microphoneRequest(start + 5_000)
        rules.ended(start + 8_500)
        assertNothing("it started again 50 ms after its end", rules.started(start + 8_550, locked = true)!!)
        rules.ended(start + 11_150)
        assertEquals(
            "the phone's assistant ran 11150 ms in 2 runs, phone locked at the start: nothing sent, it did not stop early",
            rules.decide(inCar)!!.line,
        )
    }

    @Test
    fun `a microphone request more than 30 s before the start does not count`() {
        rules.microphoneRequest(start - 30_000)
        assertNothing("Android Auto used the microphone 30000 ms before the start", run())
        assertTrue(LockedAssistantRules().let { fresh ->
            fresh.microphoneRequest(start - 30_001)
            fresh.started(start, locked = true)
            fresh.ended(start + 2_000)
            fresh.decide(inCar)!!.sendKey
        })
    }

    // --- one talk can have several runs, and one answer several talks ---

    /** Runs of one length each, with these gaps between them. Gives the verdict that the last wait ends with. */
    private fun talk(vararg runs: Long, gap: Long = 50, locked: (Int) -> Boolean = { true }): Verdict {
        var at = start
        runs.forEachIndexed { index, length ->
            assertEquals(index > 0, rules.started(at, locked(index)) != null)
            assertTrue(rules.ended(at + length))
            at += length + gap
        }
        return rules.decide(inCar)!!
    }

    @Test
    fun `a talk of 11 s in two runs without a microphone request sends nothing`() {
        val verdict = talk(8_500, 2_600)
        assertNothing("it did not stop early", verdict)
        assertTrue(verdict.line, verdict.line.startsWith("the phone's assistant ran 11150 ms in 2 runs, phone locked at the start"))
    }

    @Test
    fun `two short runs count together`() {
        assertNothing("it did not stop early", talk(3_000, 3_000))
    }

    @Test
    fun `the lock state is that of the first run`() {
        assertNothing("the phone is not locked", talk(1_000, 1_000, locked = { it > 0 }))
        assertTrue(LockedAssistantRulesTest().talk(1_000, 1_000, locked = { it == 0 }).sendKey)
    }

    @Test
    fun `a microphone request in the first of two short runs sends nothing`() {
        rules.started(start, locked = true)
        rules.microphoneRequest(start + 20)
        rules.ended(start + 1_000)
        rules.started(start + 1_050, locked = true)
        rules.ended(start + 2_050)
        assertNothing("Android Auto used the microphone 20 ms after the start", rules.decide(inCar)!!)
    }

    @Test
    fun `an answer longer than 30 s with a short last run sends nothing`() {
        rules.started(start, locked = true)
        rules.microphoneRequest(start + 20)
        rules.microphoneRequest(start + 4_000)
        rules.ended(start + 34_000)
        rules.started(start + 34_050, locked = true)
        rules.ended(start + 36_550)
        assertNothing("it did not stop early", rules.decide(inCar)!!)
    }

    @Test
    fun `an answer of 46 s in four talks sends nothing`() {
        rules.microphoneRequest(start - 1_000)
        assertNothing("it did not stop early", run(length = 20_000))
        assertNothing("it did not stop early", run(from = start + 20_500, length = 14_000))
        assertNothing("an assistant did its work until 600 ms before the start", run(from = start + 35_100, length = 2_900))
        assertNothing("it did not stop early", run(from = start + 38_600, length = 7_400))
    }

    @Test
    fun `a mode that restarts while the microphone is open for 43 s sends nothing`() {
        rules.microphoneRequest(start)
        assertNothing("it did not stop early", run(from = start + 10, length = 40_000))
        assertNothing("an assistant did its work until 500 ms before the start", run(from = start + 40_510, length = 2_500))
    }

    @Test
    fun `a failed try in the 30 s does not delay the rescue of the next one`() {
        val workEnd = start + 4_000
        run(length = 4_000)
        assertNothing("an assistant did its work until 20000 ms before the start", run(from = workEnd + 20_000))
        assertTrue(run(from = workEnd + 35_000).sendKey)
    }

    @Test
    fun `an answer that goes on in many short talks stays covered after the 30 s`() {
        run(length = 4_000)
        for (i in 0 until 20) {
            assertNothing("an assistant did its work until 500 ms before the start", run(from = start + 4_500 + i * 3_000L, length = 2_500))
        }
    }

    @Test
    fun `only a talk that begins within 2 s of the work goes on with the same answer`() {
        run(length = 4_000)
        assertNothing("an assistant did its work until 2000 ms before the start", run(from = start + 6_000)) // Until 8 s.
        assertNothing("an assistant did its work until 2001 ms before the start", run(from = start + 10_001))
        assertNothing("an assistant did its work until 30000 ms before the start", run(from = start + 38_000))
        assertTrue(run(from = start + 38_001).sendKey)
    }

    @Test
    fun `a short talk after a microphone request starts the 30 s again`() {
        rules.microphoneRequest(start - 25_000)
        assertNothing("Android Auto used the microphone 25000 ms before the start", run())
        assertNothing("an assistant did its work until 10000 ms before the start", run(from = start + 12_000))
    }

    @Test
    fun `a long talk that the end of the car link cuts off did its work too`() {
        rules.started(start, locked = true)
        rules.stopped(start + 9_000)
        assertNothing("an assistant did its work until 1000 ms before the start", run(from = start + 10_000))
    }

    @Test
    fun `an assistant that talks at the decision sends nothing and stays one talk`() {
        rules.started(start, locked = true)
        rules.ended(start + 2_000)
        assertNothing("an assistant talks again", rules.decide(inCar.copy(assistantTalks = true))!!)
        assertNull("its message comes late", rules.started(start + 2_410, locked = true))
        rules.ended(start + 4_500)
        assertNothing("it did not stop early", rules.decide(inCar)!!)
    }

    @Test
    fun `a phone call sends nothing`() {
        assertNothing("there is a phone call", run(phone = inCar.copy(call = true)))
    }

    @Test
    fun `without Android Auto on the car screen nothing is sent`() {
        assertNothing("the car does not show Android Auto", run(phone = inCar.copy(androidAutoOnCar = false)))
    }

    @Test
    fun `a second key waits more than 10 s`() {
        assertNothing("the last voice key is only 10000 ms old", run(phone = inCar.copy(lastKeyAgeMs = 10_000)))
        assertTrue(run(from = start + 60_000, phone = inCar.copy(lastKeyAgeMs = 10_001)).sendKey)
    }

    // --- one verdict for each run ---

    @Test
    fun `a new start in the wait gives the run before it a line and goes on with the talk`() {
        rules.started(start, locked = true)
        rules.ended(start + 1_000)
        assertNothing("it started again 60 ms after its end", rules.started(start + 1_060, locked = true)!!)
        assertNull("the new one still runs", rules.decide(inCar))
        rules.ended(start + 3_060)
        assertTrue(rules.decide(inCar)!!.line.startsWith("the phone's assistant ran 3060 ms in 2 runs"))
    }

    @Test
    fun `a repeated start or end changes nothing`() {
        assertFalse(rules.ended(start - 10))
        rules.started(start, locked = true)
        assertNull(rules.started(start + 500, locked = false))
        assertTrue(rules.ended(start + 1_000))
        assertFalse(rules.ended(start + 1_200))
        assertEquals(true, rules.decide(inCar)?.sendKey)
    }

    @Test
    fun `a start that the end of the car link cuts off still gets its line`() {
        rules.started(start, locked = true)
        val verdict = rules.stopped(start + 700)!!
        assertEquals("the phone's assistant ran 700 ms, phone locked at the start: nothing sent, the car link went down", verdict.line)
        assertNull(rules.decide(inCar))
    }
}
