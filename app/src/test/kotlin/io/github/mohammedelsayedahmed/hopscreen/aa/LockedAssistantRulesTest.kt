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
    private val inCar = Phone(locked = true, call = false, androidAutoOnCar = true)
    private val start = 1_000_000L

    /** The phone's assistant runs from [from] for [length] ms; then the wait ends. */
    private fun run(from: Long = start, length: Long = 2_000, locked: Boolean = true, phone: Phone = inCar): Verdict {
        assertNull(rules.started(from, locked))
        assertTrue(rules.ended(from + length))
        return rules.decide(from + length + LockedAssistantRules.SETTLE_MS, phone)!!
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
        assertNull(rules.decide(start + 5_000, inCar))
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
    fun `a microphone request after the start sends nothing`() {
        rules.started(start, locked = true)
        rules.microphoneRequest(start + 30)
        rules.ended(start + 2_000)
        assertNothing("Android Auto used the microphone 30 ms after the start", rules.decide(start + 2_400, inCar)!!)
    }

    @Test
    fun `a microphone request in the wait sends nothing`() {
        rules.started(start, locked = true)
        rules.ended(start + 2_000)
        rules.microphoneRequest(start + 2_100)
        assertNothing("Android Auto used the microphone 2100 ms after the start", rules.decide(start + 2_400, inCar)!!)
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
    fun `an answer that follows the listening at once gives each start its own line`() {
        rules.started(start, locked = true)
        rules.microphoneRequest(start + 20)
        rules.microphoneRequest(start + 5_000)
        rules.ended(start + 8_500)
        assertNothing("it started again 50 ms after its end", rules.started(start + 8_550, locked = true)!!)
        rules.ended(start + 11_150)
        assertNothing("Android Auto used the microphone 3550 ms before the start", rules.decide(start + 11_550, inCar)!!)
    }

    @Test
    fun `a microphone request more than 30 s before the start does not count`() {
        rules.microphoneRequest(start - 30_000)
        assertNothing("Android Auto used the microphone 30000 ms before the start", run())
        assertTrue(run(from = start + 1).sendKey)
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
        val first = run()
        assertTrue(first.sendKey)
        rules.keySent(start + 2_400)
        assertNothing("the last voice key is only 10000 ms old", run(from = start + 10_000))
        assertTrue(run(from = start + 10_001).sendKey)
    }

    // --- one verdict for each start ---

    @Test
    fun `a new start in the wait replaces the old one`() {
        rules.started(start, locked = true)
        rules.ended(start + 1_000)
        assertNothing("it started again 60 ms after its end", rules.started(start + 1_060, locked = true)!!)
        assertNull("the new one still runs", rules.decide(start + 1_400, inCar))
        rules.ended(start + 3_060)
        assertTrue(rules.decide(start + 3_460, inCar)!!.line.startsWith("the phone's assistant ran 2000 ms"))
    }

    @Test
    fun `a repeated start or end changes nothing`() {
        assertFalse(rules.ended(start - 10))
        rules.started(start, locked = true)
        assertNull(rules.started(start + 500, locked = false))
        assertTrue(rules.ended(start + 1_000))
        assertFalse(rules.ended(start + 1_200))
        assertEquals(true, rules.decide(start + 1_400, inCar)?.sendKey)
    }

    @Test
    fun `a start that the end of the car link cuts off still gets its line`() {
        rules.started(start, locked = true)
        val verdict = rules.stopped(start + 700)!!
        assertEquals("the phone's assistant ran 700 ms, phone locked at the start: nothing sent, the car link went down", verdict.line)
        assertNull(rules.decide(start + 1_100, inCar))
    }
}
