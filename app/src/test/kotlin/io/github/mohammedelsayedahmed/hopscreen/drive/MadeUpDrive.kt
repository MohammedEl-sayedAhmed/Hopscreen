package io.github.mohammedelsayedahmed.hopscreen.drive

/**
 * A made-up drive for the tests: one GPS value each second, north along a line in the desert. No street is there.
 * [values] holds what the phone would give, and [metres] is the true way.
 */
internal class MadeUpDrive(startMs: Long = 60_000L) {
    val values = mutableListOf<GpsValue>()
    var atMs = startMs
        private set
    var metres = 0.0
        private set

    /** Drives [seconds] at [kmh], with a GPS value each second. */
    fun drive(seconds: Int, kmh: Double, accuracy: Float = 5f) = repeat(seconds) {
        step(kmh)
        values += value(kmh, accuracy)
    }

    /** Stands for [seconds]. The GPS still gives small speeds, as a real one does: [noiseKmh] in turn. */
    fun stand(seconds: Int, noiseKmh: List<Double> = listOf(0.4, 1.1, 0.0, 2.6, 0.7)) = repeat(seconds) { i ->
        atMs += 1000
        values += value(noiseKmh[i % noiseKmh.size], 5f)
    }

    /** Drives [seconds] at [kmh] with no GPS value, as in a tunnel. */
    fun tunnel(seconds: Int, kmh: Double) = repeat(seconds) { step(kmh) }

    /** Time goes on, and nothing else happens. */
    fun wait(seconds: Int) {
        atMs += seconds * 1000L
    }

    /** One value that the phone made up: [offMetres] away from the true place. */
    fun jump(offMetres: Double, kmh: Double, accuracy: Float, afterSeconds: Int = 1) {
        atMs += afterSeconds * 1000L
        values += GpsValue(atMs, latitude(metres + offMetres), LONGITUDE, (kmh / 3.6).toFloat(), accuracy)
    }

    private fun step(kmh: Double) {
        atMs += 1000
        metres += kmh / 3.6
    }

    private fun value(kmh: Double, accuracy: Float) = GpsValue(atMs, latitude(metres), LONGITUDE, (kmh / 3.6).toFloat(), accuracy)

    companion object {
        const val LATITUDE = 24.0
        const val LONGITUDE = 25.0

        /** Metres for one degree of latitude on the sphere that [Trip] uses. */
        private const val METRES_PER_DEGREE = 6_371_000.0 * Math.PI / 180

        fun latitude(metresNorth: Double) = LATITUDE + metresNorth / METRES_PER_DEGREE
    }
}
