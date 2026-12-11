package io.github.mohammedelsayedahmed.hopscreen.link

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

/** One reading of the phone's location, in the units the car's reply uses. */
data class LocationFix(
    val longitude: Double,
    val latitude: Double,
    val speed: Double,
    val altitude: Double,
    val bearing: Double,
    val time: Long,
)

/** Where [CarFeatures] gets the phone's location; a unit test gives it a fake one. */
interface LocationSource {
    /** The newest fix the phone already has, if it is at most two minutes old; else null. Starts nothing. */
    fun lastKnown(): LocationFix?

    /**
     * Starts location updates, one a second; false when they cannot start (no permission, or a provider
     * refused). After false, no updates run.
     */
    fun startUpdates(onFix: (LocationFix) -> Unit): Boolean

    fun stopUpdates()
}

/** The phone's own location providers. Needs the location permission; without it nothing starts. */
class AndroidLocationSource(
    private val context: Context,
    /** The time since the phone started, in nanoseconds; a unit test gives a fixed one. */
    private val nowNanos: () -> Long = SystemClock::elapsedRealtimeNanos,
) : LocationSource {

    private var listener: LocationListener? = null

    override fun lastKnown(): LocationFix? {
        if (!hasLocation()) return null
        val lm = context.getSystemService(LocationManager::class.java)
        return try {
            val now = nowNanos()
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }
                .filter { now - it.elapsedRealtimeNanos in 0..MAX_LAST_KNOWN_AGE_NANOS }
                .maxByOrNull { it.time }?.toFix()
        } catch (_: SecurityException) {
            null
        }
    }

    override fun startUpdates(onFix: (LocationFix) -> Unit): Boolean {
        if (!hasLocation()) return false
        val lm = context.getSystemService(LocationManager::class.java)
        val l = LocationListener { onFix(it.toFix()) }
        return try {
            lm.getProviders(true).forEach { lm.requestLocationUpdates(it, 1000L, 0f, l, Looper.getMainLooper()) }
            listener = l
            true
        } catch (_: Exception) {
            // A provider can refuse after others took the listener: remove it from all of them.
            runCatching { lm.removeUpdates(l) }
            false
        }
    }

    override fun stopUpdates() {
        val l = listener ?: return
        listener = null
        runCatching { context.getSystemService(LocationManager::class.java).removeUpdates(l) }
    }

    private fun Location.toFix() = LocationFix(longitude, latitude, speed.toDouble(), altitude, bearing.toDouble(), time)

    private fun hasLocation() =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** A last known fix older than two minutes can be from another place, so it is not sent (#114). */
        const val MAX_LAST_KNOWN_AGE_NANOS = 2 * 60 * 1_000_000_000L
    }
}

/**
 * Answers the head unit's own feature requests on the PXC main channel.
 * Reply formats CONFIRMED from CarbitLink's handlers (claude/roadmap.md):
 * - 0x10430 QUERY_GPS -> {"status", "longitude", "latitude", "speed",
 *   "altitude", "course", "time", address fields} (pp/m0.java)
 * - 0x10750 CHECK_APP_NETWORKING_CAPABILITY -> {"status": 0|1} (pp/i.java)
 *
 * The phone's location is read only for a car that asks for it, and only while "Send location to the
 * car" is on (#3, AgDR-0017): the updates start at the first QUERY_GPS of the session, not at its start.
 * With the setting off, or before the first fix, the reply is `{"status":false}`.
 * The first reply after a start is the phone's last known location (read at the start), or
 * `{"status":false}` when it has none or it is older than two minutes; the next request gets the first
 * fresh fix.
 * When the start fails, the replies are `{"status":false}`, and the next try comes only after the setting
 * goes off and on again, or in a new session; not at each request.
 */
class CarFeatures(
    private val source: LocationSource,
    /** True while the setting "Send location to the car" is on. Read at every request. */
    private val enabled: () -> Boolean,
    private val online: () -> Boolean,
) {
    constructor(context: Context) : this(
        AndroidLocationSource(context),
        { io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.sendLocationToCar(context) },
        { isOnline(context) },
    )

    @Volatile private var last: LocationFix? = null
    private var started = false
    /** The last start failed. Cleared when the setting goes off, so the next "on" tries once more. */
    private var startFailed = false
    private var ended = false

    /** Starts the updates at the car's first request, so the phone's location is not read for a car that never asks. */
    @Synchronized
    private fun startOnFirstRequest() {
        if (started || startFailed || ended) return
        last = source.lastKnown()
        started = source.startUpdates { fix -> onFix(fix) }
        if (!started) {
            // Nothing runs, so no reply carries a fix, not even the last known one.
            startFailed = true
            last = null
        }
    }

    /** The session ended: stops the updates and drops the fix. Nothing starts again. */
    @Synchronized
    fun stop() {
        ended = true
        stopUpdates()
    }

    /** The setting changed in the middle of a session: with it off, the updates stop at once. */
    @Synchronized
    fun settingChanged() {
        if (!enabled()) stopUpdates()
    }

    /** A fix from the phone. One that arrives after the updates stopped (it was queued before) is dropped. */
    @Synchronized
    private fun onFix(fix: LocationFix) {
        if (started) last = fix
    }

    private fun stopUpdates() {
        if (started) source.stopUpdates()
        started = false
        startFailed = false
        last = null
    }

    fun replyBody(cmd: Int): ByteArray? = when (cmd) {
        QUERY_GPS -> gps().toString().toByteArray(Charsets.UTF_8)
        CHECK_NETWORK -> JSONObject().put("status", if (online()) 1 else 0).toString().toByteArray(Charsets.UTF_8)
        else -> null
    }

    /**
     * The check of the setting, the start of the updates and the read of the fix are one step under the
     * lock. [settingChanged] and [stop] take the same lock, so a change cannot fall between the check and
     * the start, and no reply that reads the setting after it went off carries a location.
     */
    @Synchronized
    private fun gps(): JSONObject {
        if (!enabled()) return JSONObject().put("status", false)
        startOnFirstRequest()
        val loc = last ?: return JSONObject().put("status", false)
        return JSONObject()
            .put("status", true)
            .put("longitude", loc.longitude)
            .put("latitude", loc.latitude)
            .put("speed", loc.speed)
            .put("altitude", loc.altitude)
            .put("course", loc.bearing)
            .put("time", loc.time)
            .put("province", "").put("city", "").put("district", "")
            .put("road", "").put("number", "").put("poiname", "")
    }

    companion object {
        const val QUERY_GPS = 0x10430
        const val CHECK_NETWORK = 0x10750

        private fun isOnline(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }
}
