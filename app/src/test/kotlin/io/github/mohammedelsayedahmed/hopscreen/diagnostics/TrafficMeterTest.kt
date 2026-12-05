package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficMeterTest {
    private var now = 0L
    private val lines = mutableListOf<String>()
    private val meter = TrafficMeter(emit = { lines += it }, clock = { now })

    @Test
    fun `messages in one second become one line`() {
        repeat(30) { now = it * 33L; meter.add("video-tx", 1000) }
        meter.add("heartbeat-rx", 20)
        now = 1_002
        meter.add("video-tx", 1000)
        assertEquals(listOf("traffic 1.002s: video-tx 30x 30000B | heartbeat-rx 1x 20B"), lines)
    }

    @Test
    fun `a quiet second writes nothing, and the timer ends a window without a new message`() {
        meter.add("touch-move-rx", 19)
        now = 500
        meter.flushIfDue()
        assertEquals(emptyList<String>(), lines)
        now = 1_000
        meter.flushIfDue()
        now = 3_000
        meter.flushIfDue()
        assertEquals(listOf("traffic 1.000s: touch-move-rx 1x 19B"), lines)
    }

    @Test
    fun `flush writes the open window at the end of a session`() {
        meter.add("ping-rx", 8)
        now = 250
        meter.flush()
        meter.flush()
        assertEquals(listOf("traffic 0.250s: ping-rx 1x 8B"), lines)
    }
}
