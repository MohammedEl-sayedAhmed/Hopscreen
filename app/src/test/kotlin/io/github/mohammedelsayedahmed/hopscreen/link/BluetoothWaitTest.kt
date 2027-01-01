package io.github.mohammedelsayedahmed.hopscreen.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #282: when the first message to the car waits for the phone's Bluetooth. Times are in milliseconds after the plug-in. */
class BluetoothWaitTest {
    private class FakeMemory(
        override var hadOutputs: Boolean = false,
        override var missedWaits: Int = 0,
        override var refused: Boolean = false,
    ) : BluetoothWait.Memory

    private val memory = FakeMemory(hadOutputs = true)
    private val lines = mutableListOf<String>()

    /** One link with the car, which opens [openedAt] after the plug-in. */
    private inner class Link(
        private val openedAt: Long = 200,
        switchOn: Boolean = true,
        bluetoothOn: Boolean = true,
        outputsUp: Boolean = false,
    ) {
        val sentAt = mutableListOf<Long>()
        private var now = openedAt
        private val rules = BluetoothWait(PLUG_IN, memory, sendFirst = { sentAt += now }, log = { lines += it })
        val waits = rules.start(PLUG_IN + openedAt, switchOn, bluetoothOn, outputsUp)

        /** Lets the time run to [ms] with every tick on its time, as the watch does. */
        fun at(ms: Long): Link {
            while (true) {
                val due = rules.nextDue()?.minus(PLUG_IN) ?: break
                if (due > ms) break
                now = maxOf(now, due)
                rules.tick(PLUG_IN + now)
            }
            now = ms
            return this
        }

        fun outputsUp(ms: Long) = at(ms).also { rules.outputsUp(PLUG_IN + ms) }
        fun ends(ms: Long, byWatchdog: Boolean = false, picture: Boolean = false) =
            at(ms).also { rules.linkEnded(PLUG_IN + ms, byWatchdog, picture) }
        fun nextDue() = rules.nextDue()
    }

    private fun missedLink() = Link().also { assertTrue(it.waits) }.at(60_000).ends(60_000)

    @Test
    fun `the first message waits until both outputs are up`() {
        val link = Link()
        assertTrue(link.waits)
        link.at(5_199)
        assertEquals(emptyList<Long>(), link.sentAt)
        link.outputsUp(5_200)
        assertEquals(listOf(5_200L), link.sentAt)
        // A later drop and a new connection send nothing again.
        link.outputsUp(50_000).at(60_000)

        assertEquals(listOf(5_200L), link.sentAt)
        assertNull(link.nextDue())
        assertEquals(
            listOf(
                "late bluetooth: the first message waits for Bluetooth, at most 9.8 s",
                "late bluetooth: the first message waited 5.0 s: both Bluetooth outputs are up",
            ),
            lines,
        )
    }

    @Test
    fun `without Bluetooth the first message goes out 10 s after the plug-in`() {
        val link = Link().at(9_999)
        assertEquals(emptyList<Long>(), link.sentAt)
        link.at(60_000)

        assertEquals(listOf(10_000L), link.sentAt)
        assertEquals("late bluetooth: the first message waited 9.8 s: no Bluetooth 10.0 s after the plug-in", lines.last())
    }

    @Test
    fun `a start that Android held back waits only for the rest of the 10 s, or not at all`() {
        assertEquals(listOf(10_000L), Link(openedAt = 7_500).at(60_000).sentAt)
        assertTrue(Link(openedAt = 9_999).waits)
        assertFalse(Link(openedAt = 10_000).waits)
        assertEquals("late bluetooth: the first message does not wait: the cable went in 10.0 s ago", lines.last())
    }

    @Test
    fun `it does not wait when the outputs are up`() {
        val link = Link(outputsUp = true)
        assertFalse(link.waits)
        link.outputsUp(5_000).at(60_000)

        assertEquals("the caller sends the message, not the rules", emptyList<Long>(), link.sentAt)
        assertEquals(listOf("late bluetooth: the first message does not wait: both Bluetooth outputs are up"), lines)
    }

    @Test
    fun `it does not wait when Bluetooth is off`() {
        assertFalse(Link(bluetoothOn = false).waits)
        assertEquals(listOf("late bluetooth: the first message does not wait: Bluetooth is off"), lines)
    }

    @Test
    fun `it does not wait when the switch is off, and it still learns that the phone has the outputs`() {
        assertFalse(Link(switchOn = false).waits)
        assertEquals(listOf("late bluetooth: the first message does not wait: the switch is off"), lines)
        memory.hadOutputs = false
        val link = Link(switchOn = false)
        link.outputsUp(5_000)
        assertEquals(emptyList<Long>(), link.sentAt)

        assertTrue(Link().waits)
    }

    @Test
    fun `it does not wait until a link had the outputs`() {
        memory.hadOutputs = false
        assertFalse(Link().ends(60_000).waits)
        assertEquals(listOf("late bluetooth: the first message does not wait: no earlier link had both Bluetooth outputs"), lines)
        Link().outputsUp(8_000)
        assertTrue(Link().waits)

        memory.hadOutputs = false
        Link(outputsUp = true)
        assertTrue(Link().waits)
    }

    @Test
    fun `after three waits in a row without Bluetooth it stops, until a later link has the outputs`() {
        repeat(3) { missedLink() }
        assertFalse(Link().waits)
        assertEquals("late bluetooth: the first message does not wait: the last 3 waits ended with no Bluetooth", lines.last())
        assertFalse("a link with no outputs changes nothing", Link().waits)

        Link().outputsUp(12_000)
        assertTrue(Link().waits)
    }

    @Test
    fun `a wait that found Bluetooth starts the count again`() {
        repeat(2) { missedLink() }
        Link().outputsUp(5_000)
        repeat(2) { missedLink() }
        assertTrue(Link().waits)
    }

    @Test
    fun `outputs that were up at the start of a link start the count again`() {
        repeat(3) { missedLink() }
        Link(outputsUp = true)
        assertTrue(Link().waits)
    }

    @Test
    fun `outputs that come after a missed wait of the same link do not undo the miss`() {
        repeat(3) { Link().outputsUp(12_000) }
        assertEquals(3, memory.missedWaits)
    }

    @Test
    fun `a link that ends during the wait sends nothing and is no missed wait`() {
        val link = Link().ends(4_200, byWatchdog = true)
        link.outputsUp(5_000).at(60_000)

        assertEquals(emptyList<Long>(), link.sentAt)
        assertEquals(0, memory.missedWaits)
        assertFalse(memory.refused)
        assertEquals("late bluetooth: the first message waited 4.0 s: the link ended before it", lines.last())
    }

    @Test
    fun `a car that stops the link after a wait ends the waits for good`() {
        Link().outputsUp(6_000).ends(18_000, byWatchdog = true)
        assertTrue(memory.refused)
        assertEquals("late bluetooth: the car stopped the link after the wait, so no later link waits", lines.last())

        Link(outputsUp = true)
        assertFalse(Link().waits)
        assertEquals("late bluetooth: the first message does not wait: the car stopped an earlier link after a wait", lines.last())
    }

    @Test
    fun `a wait to the limit that the car does not take counts too`() {
        Link().at(10_000).ends(40_000, byWatchdog = true)
        assertTrue(memory.refused)
    }

    @Test
    fun `other ends of the link say nothing about the wait`() {
        Link().outputsUp(6_000).ends(18_000, byWatchdog = false)
        assertFalse("an unplug", memory.refused)
        Link().outputsUp(6_000).ends(18_000, byWatchdog = true, picture = true)
        assertFalse("the car showed the picture", memory.refused)
        Link(outputsUp = true).ends(18_000, byWatchdog = true)
        assertFalse("a link with no wait", memory.refused)
        Link().outputsUp(6_000).ends(3_600_000, byWatchdog = true)
        assertFalse("the car turned off after an hour with its page closed", memory.refused)
    }

    @Test
    fun `every line starts with the same words`() {
        Link().outputsUp(6_000).ends(18_000, byWatchdog = true)
        Link()

        assertTrue(lines.toString(), lines.size == 4 && lines.all { it.startsWith("late bluetooth: ") })
    }

    private companion object {
        const val PLUG_IN = 5_000_000L
    }
}
