package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.ARABIC_NAME
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.NAME
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.NAME_2
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.NUMBER
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.NUMBER_2
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.call
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.phoneStatus
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #242: the call messages of Android Auto as one value for the car screen. The clock is a plain number. */
class AaCallReaderTest {
    private val reader = CallReader()
    private var now = 1_000_000L

    private fun read(vararg calls: ByteArray) = reader.read(RawMessage(phoneStatus(*calls), now))

    @Test
    fun `a call rings, runs and ends`() {
        assertEquals(emptyList<CarCall>(), read())
        assertEquals(listOf(CarCall(CarCall.State.RINGING, NAME, NUMBER, startedAtMs = null)), read(call(4)))
        now += 5_000
        val running = listOf(CarCall(CarCall.State.ACTIVE, NAME, NUMBER, startedAtMs = now))
        assertEquals(running, read(call(1)))
        now += 1_000
        assertEquals("the picture comes later and changes nothing", running, read(call(1, picture = ByteArray(132_000))))
        now += 60_000
        assertEquals("INACTIVE is the end of the call", emptyList<CarCall>(), read(call(3)))
        assertEquals(emptyList<CarCall>(), read())
    }

    @Test
    fun `a call that began before the plug-in shows the right time`() {
        assertEquals(now - 754_000, read(call(1, seconds = 754)).single().startedAtMs)
    }

    @Test
    fun `the start time does not move with each message`() {
        val start = read(call(1)).single().startedAtMs
        now += 60_400
        assertEquals("a rounded length", start, read(call(1, seconds = 60)).single().startedAtMs)
        now += 10_000
        assertEquals("no length", start, read(call(2, seconds = 0)).single().startedAtMs)
        now += 10_000
        assertEquals("the phone knows better", now - 300_000, read(call(1, seconds = 300)).single().startedAtMs)
    }

    @Test
    fun `a second call is not lost, and each call keeps its own start`() {
        val first = read(call(1)).single().startedAtMs
        now += 30_000
        assertEquals(
            listOf(
                CarCall(CarCall.State.ACTIVE, NAME, NUMBER, first),
                CarCall(CarCall.State.RINGING, NAME_2, NUMBER_2, null),
            ),
            read(call(1), call(4, number = NUMBER_2, name = NAME_2)),
        )
        now += 4_000
        // The phone may list them in another order.
        assertEquals(
            listOf(
                CarCall(CarCall.State.ACTIVE, NAME_2, NUMBER_2, now),
                CarCall(CarCall.State.ON_HOLD, NAME, NUMBER, first),
            ),
            read(call(1, number = NUMBER_2, name = NAME_2), call(2)),
        )
        now += 4_000
        assertEquals("the second call ends", listOf(CarCall(CarCall.State.ACTIVE, NAME, NUMBER, first)), read(call(1)))
    }

    @Test
    fun `two hidden callers are two calls`() {
        val first = read(call(1, number = null, name = null)).single().startedAtMs
        now += 9_000
        val both = read(call(2, number = null, name = null), call(1, number = null, name = null))
        assertEquals(listOf(first, now), both.map { it.startedAtMs })
        assertNull(both[0].name)
        assertNull(both[0].number)
    }

    @Test
    fun `every state has a value, and an unknown one is not dropped`() {
        val states = listOf(1, 2, 4, 5, 6, 0, 99).map { read(call(it)).single().state }
        assertEquals(
            listOf(
                CarCall.State.ACTIVE, CarCall.State.ON_HOLD, CarCall.State.RINGING, CarCall.State.CONFERENCE, CarCall.State.MUTED,
                CarCall.State.UNKNOWN, CarCall.State.UNKNOWN,
            ),
            states,
        )
    }

    @Test
    fun `Arabic text stays as it is`() {
        assertEquals(ARABIC_NAME, read(call(4, name = ARABIC_NAME)).single().name)
    }

    @Test
    fun `a broken message keeps the last calls and never throws`() {
        val good = read(call(1))
        assertEquals(good, reader.read(RawMessage(phoneStatus(call(1)).copyOf(20), now)))
        assertEquals("a call without a state", good, read(AaProtobuf.Writer().string(3, NUMBER).build()))
        val random = Random(242)
        repeat(2_000) { reader.read(RawMessage(random.nextBytes(random.nextInt(0, 64)), now)) }
    }

    @Test
    fun `an endless list is cut and a senseless length is not used`() {
        assertEquals(CallReader.MAX_CALLS, read(*Array(500) { call(4) }).size)
        assertEquals(now, read(call(1, seconds = -1, number = NUMBER_2)).single().startedAtMs)
    }

    @Test
    fun `without a session there is no call`() {
        read(call(1))
        assertEquals(emptyList<CarCall>(), reader.read(null))
        now += 50_000
        assertEquals("a new session knows nothing of the last one", now, read(call(1)).single().startedAtMs)
    }
}
