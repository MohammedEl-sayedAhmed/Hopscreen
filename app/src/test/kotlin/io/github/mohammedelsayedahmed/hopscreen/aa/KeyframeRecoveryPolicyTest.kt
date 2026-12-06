package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.KeyframeRecoveryPolicy.Action
import io.github.mohammedelsayedahmed.hopscreen.aa.KeyframeRecoveryPolicy.Trigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fake clock and fake counters: the test sets the time and the frame counts for each check. */
class KeyframeRecoveryPolicyTest {

    private var policy = KeyframeRecoveryPolicy()
    private var now = 10_000L
    private var fed = 0L
    private var decoded = 0L

    /** Moves the clock by [ms], with [feedFrames] frames in and [decodeFrames] frames out, then checks. */
    private fun tick(ms: Long = 500, feedFrames: Long = 15, decodeFrames: Long = 15): Action {
        now += ms
        fed += feedFrames
        decoded += decodeFrames
        return policy.check(now, fed, decoded)
    }

    private fun runHealthy(seconds: Int) = repeat(seconds * 2) { assertEquals(Action.None, tick()) }

    @Test
    fun `a healthy stream asks for nothing`() {
        tick() // start
        runHealthy(60)
    }

    @Test
    fun `frames go in, nothing comes out for 2 s, the policy asks for a keyframe`() {
        tick()
        runHealthy(5)
        assertEquals(Action.None, tick(decodeFrames = 0))
        assertEquals(Action.None, tick(decodeFrames = 0))
        assertEquals(Action.None, tick(decodeFrames = 0))
        val action = tick(decodeFrames = 0)
        assertEquals(Action.Request(Trigger.DECODER_STALL, 1, 2_000), action)
    }

    @Test
    fun `a still screen with no input frames is not a stall`() {
        tick()
        runHealthy(3)
        repeat(40) { assertEquals(Action.None, tick(feedFrames = 0, decodeFrames = 0)) }
    }

    @Test
    fun `video that resumes after a still screen needs a full 2 s of silence before it counts`() {
        tick()
        runHealthy(3)
        repeat(20) { tick(feedFrames = 0, decodeFrames = 0) }
        assertEquals(Action.None, tick(decodeFrames = 0))
        assertEquals(Action.None, tick(decodeFrames = 0))
        assertEquals(Action.None, tick(decodeFrames = 0))
        assertTrue(tick(decodeFrames = 0) is Action.Request)
    }

    @Test
    fun `no decoded frame ever, as at the start, does not count as a stall`() {
        tick()
        repeat(20) { assertEquals(Action.None, tick(decodeFrames = 0)) }
    }

    @Test
    fun `the picture comes back, the policy reports how long it took`() {
        tick()
        runHealthy(3)
        repeat(3) { tick(decodeFrames = 0) }
        assertTrue(tick(decodeFrames = 0) is Action.Request) // at +2000 ms
        assertEquals(Action.None, tick(decodeFrames = 0))
        assertEquals(Action.None, tick(decodeFrames = 0))
        val back = tick() // +1500 ms after the request
        assertEquals(Action.Recovered(Trigger.DECODER_STALL, 1_500, 1), back)
        // A second stall starts a new count. It waits 3 s after the recovery, not only 2 s.
        repeat(5) { assertEquals(Action.None, tick(decodeFrames = 0)) }
        assertEquals(Action.Request(Trigger.DECODER_STALL, 1, 3_000), tick(decodeFrames = 0))
    }

    @Test
    fun `an unanswered request is repeated after 3 s, then 6 s, then 12 s`() {
        policy = KeyframeRecoveryPolicy(maxCycles = 100)
        tick()
        runHealthy(3)
        repeat(3) { tick(decodeFrames = 0) }
        assertEquals(1, (tick(decodeFrames = 0) as Action.Request).number)
        fun waitUntilRequest(): Pair<Int, Long> {
            val start = now
            while (true) {
                val a = tick(decodeFrames = 0)
                if (a is Action.Request) return a.number to (now - start)
            }
        }
        assertEquals(2 to 3_000L, waitUntilRequest())
        assertEquals(3 to 6_000L, waitUntilRequest())
        assertEquals(4 to 12_000L, waitUntilRequest())
        assertEquals(5 to 24_000L, waitUntilRequest())
        assertEquals(6 to 30_000L, waitUntilRequest())
        assertEquals(7 to 30_000L, waitUntilRequest())
    }

    @Test
    fun `a loss before the decoder showed its first frame asks nothing`() {
        tick()
        assertEquals(0, policy.onVideoLoss(now))
    }

    @Test
    fun `a loss on the video channel asks at once`() {
        tick()
        runHealthy(1)
        assertEquals(1, policy.onVideoLoss(now))
    }

    @Test
    fun `losses inside the wait are not asked again`() {
        tick()
        runHealthy(1)
        assertEquals(1, policy.onVideoLoss(now))
        assertEquals(0, policy.onVideoLoss(now + 100))
        assertEquals(0, policy.onVideoLoss(now + 2_999))
        assertEquals(2, policy.onVideoLoss(now + 3_000))
    }

    @Test
    fun `a loss request is answered by the next keyframe, not by any frame`() {
        tick()
        runHealthy(2)
        assertEquals(1, policy.onVideoLoss(now))
        // The decoder keeps showing damaged frames: that is not a recovery.
        assertEquals(Action.None, tick())
        assertEquals(Action.None, tick())
        policy.onKeyframe()
        assertEquals(Action.Recovered(Trigger.VIDEO_LOSS, 1_500, 1), tick())
    }

    @Test
    fun `a keyframe with no open request does nothing`() {
        tick()
        runHealthy(1)
        policy.onKeyframe()
        runHealthy(1)
        assertEquals(1, policy.onVideoLoss(now))
        assertEquals(Action.None, tick()) // the earlier keyframe does not answer this request
    }

    @Test
    fun `a stall after a loss request makes the request a stall request`() {
        tick()
        runHealthy(3)
        assertEquals(1, policy.onVideoLoss(now))
        repeat(3) { tick(decodeFrames = 0) }
        // 3 s since the loss request: the stall may ask again.
        var request: Action.Request? = null
        repeat(4) { (tick(decodeFrames = 0) as? Action.Request)?.let { request = it } }
        assertEquals(Trigger.DECODER_STALL, request!!.trigger)
        assertEquals(2, request.number)
        // The picture returns without a keyframe: stall requests end on the first new frame.
        val back = tick() as Action.Recovered
        assertEquals(2, back.requests)
        assertEquals(Trigger.DECODER_STALL, back.trigger)
    }

    @Test
    fun `a recovery resets the wait`() {
        tick()
        runHealthy(3)
        assertEquals(1, policy.onVideoLoss(now))
        policy.onKeyframe()
        assertTrue(tick() is Action.Recovered)
        // The wait is back to 3 s, counted from the recovery. A request 10 ms later would overlap the cycle.
        assertEquals(0, policy.onVideoLoss(now + 10))
        assertEquals(0, policy.onVideoLoss(now + 2_999))
        assertEquals(1, policy.onVideoLoss(now + 3_000))
    }

    @Test
    fun `a request right after a recovery waits 3 s from the recovery`() {
        tick()
        runHealthy(2)
        assertEquals(1, policy.onVideoLoss(now))
        policy.onKeyframe()
        assertTrue(tick() is Action.Recovered)
        assertEquals(0, policy.onVideoLoss(now + 1))
    }

    @Test
    fun `at most 3 cycles in 10 minutes, then a skipped request is noted once`() {
        tick()
        runHealthy(1)
        val t0 = now
        assertEquals(1, policy.onVideoLoss(t0))
        assertEquals(2, policy.onVideoLoss(t0 + 3_000))
        assertEquals(3, policy.onVideoLoss(t0 + 9_000))
        assertEquals(null, policy.takeSkipNote())

        assertEquals(0, policy.onVideoLoss(t0 + 21_000))
        val note = policy.takeSkipNote()
        assertTrue(note, note!!.startsWith("3 focus cycles in the last 10 min"))
        // A refused request is noted once for each 30 s.
        assertEquals(0, policy.onVideoLoss(t0 + 22_000))
        assertEquals(null, policy.takeSkipNote())
        assertEquals(0, policy.onVideoLoss(t0 + 52_000))
        assertTrue(policy.takeSkipNote() != null)
    }

    @Test
    fun `the budget is free again when the oldest cycle is 10 minutes old`() {
        tick()
        runHealthy(1)
        val t0 = now
        assertEquals(1, policy.onVideoLoss(t0))
        assertEquals(2, policy.onVideoLoss(t0 + 3_000))
        assertEquals(3, policy.onVideoLoss(t0 + 9_000))
        assertEquals(0, policy.onVideoLoss(t0 + 599_999))
        assertEquals(4, policy.onVideoLoss(t0 + 600_000))
    }

    @Test
    fun `a stall that the budget refuses makes no request and is noted`() {
        policy = KeyframeRecoveryPolicy(maxCycles = 0)
        tick()
        runHealthy(3)
        repeat(8) { assertEquals(Action.None, tick(decodeFrames = 0)) }
        assertTrue(policy.takeSkipNote()!!.startsWith("0 focus cycles"))
    }
}
