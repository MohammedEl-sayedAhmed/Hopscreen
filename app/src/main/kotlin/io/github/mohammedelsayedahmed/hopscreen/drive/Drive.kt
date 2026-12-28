package io.github.mohammedelsayedahmed.hopscreen.drive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.link.PhoneLocation

/** The speed and the trip of this app (#261): one [DriveReading] for all car links, so that a trip lives through a short break. */
internal object Drive {
    @Volatile private var reading: DriveReading? = null

    fun of(context: Context): DriveReading =
        reading ?: synchronized(this) { reading ?: phoneReading(context.applicationContext).also { reading = it } }

    /** For the check program and a preview: values that are made up. Null goes back to the phone's own GPS. */
    fun use(madeUp: DriveReading?) {
        reading = madeUp
    }

    private fun phoneReading(app: Context) = DriveReading(PhoneGps(app, PhoneLocation.shared(app)), SystemClock::elapsedRealtime, MainTimer())
}

/** The phone's GPS through the app's one location request. The network's rough places have no speed and stay out. */
internal class PhoneGps(private val context: Context, private val phone: PhoneLocation) : DriveReading.Gps {
    private var client: PhoneLocation.Client? = null

    /** The precise permission: Android takes the speed out of a rough location. */
    override fun allowed() =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun start(onValue: (GpsValue) -> Unit): Boolean {
        if (!allowed()) return false
        val new = PhoneLocation.Client(everyProvider = false) { location -> gpsValue(location)?.let(onValue) }
        if (!phone.add(new)) return false
        client = new
        return true
    }

    override fun stop() {
        client?.let(phone::remove)
        client = null
    }

    companion object {
        /**
         * [location] as the speed and the trip read it, or null when it is not from the GPS. The time is the one
         * since the phone started, never the clock time of the value: a driver or the network can set the clock.
         */
        fun gpsValue(location: Location): GpsValue? {
            if (location.provider != LocationManager.GPS_PROVIDER) return null
            return GpsValue(
                atMs = location.elapsedRealtimeNanos / 1_000_000L,
                latitude = location.latitude,
                longitude = location.longitude,
                speed = if (location.hasSpeed()) location.speed else null,
                accuracy = if (location.hasAccuracy()) location.accuracy else null,
                speedAccuracy = if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond else null,
            )
        }
    }
}

private class MainTimer : DriveReading.Timer {
    private val handler = Handler(Looper.getMainLooper())

    override fun after(ms: Long, run: () -> Unit) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(run, ms)
    }

    override fun cancel() = handler.removeCallbacksAndMessages(null)
}
