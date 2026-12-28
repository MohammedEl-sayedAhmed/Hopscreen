package io.github.mohammedelsayedahmed.hopscreen.aa

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The one place that says if it is night, for Android Auto's night-mode sensor and for our own car pages: the driver's
 * choice (#263), or the sun's position at the phone's last known location.
 */
object NightMode {

    private val latest = MutableStateFlow<Boolean?>(null)

    /**
     * The newest answer of [current], whoever asked. Our own car pages follow it, so they change together with Android
     * Auto. When the location goes off, the last answer stays, as it does in Android Auto.
     */
    val night: StateFlow<Boolean?> = latest

    /** The sun's newest answer, and whether the driver's choice took its place since [forget]. */
    private var sun: Boolean? = null
    private var wasChosen = false

    /** For the start of a car link: an answer from an earlier drive could show a white page at night. */
    @Synchronized
    fun forget() {
        sun = null
        wasChosen = false
        latest.value = null
    }

    /**
     * Null when nobody chose and there's no location, so nothing is sent and AA keeps its own default. Several threads
     * ask. One at a time, so an answer from before a new choice never comes after it.
     */
    @Synchronized
    fun current(context: Context): Boolean? = answer(context)?.also { latest.value = it }

    private fun answer(context: Context): Boolean? {
        val choiceCounts = AppSettings.newCarScreen(context)
        val chosen = if (choiceCounts) AppSettings.carLook(context).night else null
        if (chosen != null) {
            wasChosen = true
            return chosen
        }
        val now = lastLocation(context)?.let { isNight(it.latitude, it.longitude, System.currentTimeMillis()) }
        if (now != null) sun = now
        // Back to the sun without a location: Android Auto still has the choice, so it needs an answer. Night, as our pages.
        // With the switch off, an old choice counts for nothing, so Android Auto keeps its own look.
        return now ?: if (choiceCounts && wasChosen) sun ?: true else null
    }

    /** The driver chose a look, in the car or on the phone. Our pages and a running session follow [night] at once. */
    fun choose(context: Context, look: CarLook) {
        AppSettings.putString(context, AppSettings.KEY_CAR_LOOK, look.stored)
        current(context)
    }

    /** The newest place that the phone already knows. It asks for no new one. The prayer times use it too. */
    internal fun lastLocation(context: Context): Location? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val lm = context.getSystemService(LocationManager::class.java)
        return try {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (e: SecurityException) {
            null
        }
    }

    /** Sun below the standard sunset altitude (-0.833°). Low-precision Astronomical Almanac formula. */
    fun isNight(latitude: Double, longitude: Double, epochMillis: Long): Boolean {
        val n = epochMillis / 86_400_000.0 + 2440587.5 - 2451545.0
        val meanLongitude = 280.460 + 0.9856474 * n
        val anomaly = Math.toRadians(357.528 + 0.9856003 * n)
        val eclipticLongitude = Math.toRadians(meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val obliquity = Math.toRadians(23.439 - 0.0000004 * n)
        val declination = asin(sin(obliquity) * sin(eclipticLongitude))
        val rightAscension = Math.toDegrees(atan2(cos(obliquity) * sin(eclipticLongitude), cos(eclipticLongitude)))
        val siderealDegrees = (18.697374558 + 24.06570982441908 * n) * 15
        val hourAngle = Math.toRadians(siderealDegrees + longitude - rightAscension)
        val lat = Math.toRadians(latitude)
        val altitude = Math.toDegrees(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
        return altitude < -0.833
    }
}

/**
 * The night messages of one session: the first answer of [ask], and then each new one. Two threads bring them: the
 * session itself, and the driver's choice (#263). [ask] runs inside the lock, so the last message is the newest answer.
 */
internal class NightMessages(private val ask: () -> Boolean?, private val send: (Boolean) -> Unit) {
    private var sent: Boolean? = null

    @Synchronized
    fun update() {
        val night = ask() ?: return
        if (night == sent) return
        sent = night
        send(night)
    }
}
