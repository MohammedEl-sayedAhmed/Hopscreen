package io.github.mohammedelsayedahmed.hopscreen.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripTest {

    private val speed = SpeedReading()
    private val trip = Trip()

    /** Gives the trip the values of [drive] that the speed counts, as the reading does. */
    private fun feed(drive: MadeUpDrive, from: Int = 0) {
        for (value in drive.values.drop(from)) if (speed.take(value)) trip.take(value, speed.metresPerSecond)
    }

    private fun minutes(n: Int) = n * 60

    @Test
    fun `no link, no trip`() {
        assertNull(trip.startedAtMs)
        assertEquals(0.0, trip.metres, 0.0)
        assertEquals(0L, trip.timeMs(5_000))
    }

    @Test
    fun `the distance is the speed times the time`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(minutes(10), 72.0)
        feed(drive)
        // The first value has no value before it, so its second is not counted.
        assertEquals(12_000.0 - 20.0, trip.metres, 1.0)
        assertEquals(600_000L, trip.timeMs(drive.atMs))
    }

    @Test
    fun `a town drive with stops counts only the way that the car drove`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.stand(20)
        repeat(6) {
            drive.drive(40, 45.0)
            drive.stand(35)
        }
        drive.drive(60, 30.0)
        feed(drive)
        // A stop of 35 s with the small speeds of a GPS adds nothing. The second before and after a stop counts half.
        assertEquals(drive.metres, trip.metres, drive.metres * 0.03)
        assertEquals(drive.atMs - 60_000L, trip.timeMs(drive.atMs))
    }

    @Test
    fun `a tunnel adds the straight line between its two ends`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(30, 60.0)
        drive.tunnel(90, 60.0)
        drive.drive(30, 60.0)
        feed(drive)
        // 1500 m without a value. The line is shorter by twice what the two places can be wrong.
        assertEquals(drive.metres, trip.metres, 50.0)
    }

    @Test
    fun `a tunnel of more than two minutes adds nothing`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(30, 60.0)
        val before = drive.metres
        drive.tunnel(150, 60.0)
        drive.drive(30, 60.0)
        feed(drive)
        assertEquals(before + 30 * 60.0 / 3.6, trip.metres, 40.0)
    }

    @Test
    fun `a first place after a tunnel that no car could reach adds nothing`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(30, 60.0)
        val before = trip.also { feed(drive) }.metres
        // 10 s later and 5 km away: 1800 km/h.
        drive.jump(offMetres = 5_000.0, kmh = 60.0, accuracy = 5f, afterSeconds = 10)
        feed(drive, from = 30)
        assertEquals(before, trip.metres, 0.001)
    }

    @Test
    fun `a place that jumps while the values come each second adds nothing`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(30, 60.0)
        // The place is 400 m off for one value, and right again at the next: the speed did not change.
        drive.jump(offMetres = 400.0, kmh = 60.0, accuracy = 5f)
        drive.drive(30, 60.0)
        feed(drive)
        assertEquals(61 * 60.0 / 3.6, trip.metres, 20.0)
    }

    @Test
    fun `a garage with jumping places adds no way`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(60, 20.0)
        feed(drive)
        val before = trip.metres
        val from = drive.values.size
        // In the garage the car stands. The phone gives rough places that jump, some with a speed.
        val jumps = listOf(120.0 to 90f, -80.0 to 150f, 60.0 to 45f, -45.0 to 40f, 30.0 to 35f, 70.0 to 48f, -20.0 to 30f)
        for ((i, jump) in jumps.withIndex()) {
            drive.jump(offMetres = jump.first, kmh = if (i % 2 == 0) 9.0 else 1.5, accuracy = jump.second, afterSeconds = 4 + 3 * i)
        }
        // Values each second again, still without a move.
        drive.stand(20)
        feed(drive, from)
        assertEquals(before, trip.metres, 15.0)
    }

    @Test
    fun `a break of five minutes goes on with the trip`() {
        val drive = MadeUpDrive()
        val start = drive.atMs
        trip.linkStarted(start)
        drive.drive(minutes(5), 60.0)
        feed(drive)
        val before = trip.metres
        trip.linkEnded(drive.atMs)
        drive.wait(minutes(5))
        trip.linkStarted(drive.atMs)
        val from = drive.values.size
        drive.drive(minutes(5), 60.0)
        feed(drive, from)
        assertEquals(start, trip.startedAtMs)
        // The first value after the break has no value before it that counts: a break is longer than a tunnel.
        assertEquals(before * 2, trip.metres, 40.0)
        assertEquals(15 * 60_000L, trip.timeMs(drive.atMs))
    }

    @Test
    fun `a break of fifteen minutes starts a new trip`() {
        val drive = MadeUpDrive()
        trip.linkStarted(drive.atMs)
        drive.drive(minutes(5), 60.0)
        feed(drive)
        trip.linkEnded(drive.atMs)
        drive.wait(minutes(15))
        val second = drive.atMs
        trip.linkStarted(second)
        assertEquals(second, trip.startedAtMs)
        assertEquals(0.0, trip.metres, 0.0)
        val from = drive.values.size
        drive.drive(minutes(1), 60.0)
        feed(drive, from)
        assertEquals(1000.0, trip.metres, 20.0)
        assertEquals(60_000L, trip.timeMs(drive.atMs))
    }

    @Test
    fun `a break of just under ten minutes goes on, and one of ten starts a new trip`() {
        trip.linkStarted(1_000)
        trip.linkEnded(2_000)
        trip.linkStarted(2_000 + 10 * 60_000L - 1)
        assertEquals(1_000L, trip.startedAtMs)
        trip.linkEnded(700_000)
        trip.linkStarted(700_000 + 10 * 60_000L)
        assertEquals(700_000 + 10 * 60_000L, trip.startedAtMs)
    }

    @Test
    fun `a value that comes while no link runs adds nothing`() {
        val drive = MadeUpDrive()
        drive.drive(30, 60.0)
        feed(drive)
        assertEquals(0.0, trip.metres, 0.0)
        trip.linkStarted(drive.atMs)
        trip.linkEnded(drive.atMs)
        val from = drive.values.size
        drive.drive(30, 60.0)
        feed(drive, from)
        assertEquals(0.0, trip.metres, 0.0)
    }

    @Test
    fun `a second start of a running link changes nothing`() {
        val drive = MadeUpDrive()
        val start = drive.atMs
        trip.linkStarted(start)
        drive.drive(60, 60.0)
        feed(drive)
        trip.linkStarted(drive.atMs)
        assertEquals(start, trip.startedAtMs)
        assertEquals(59 * 60.0 / 3.6, trip.metres, 1.0)
    }
}
