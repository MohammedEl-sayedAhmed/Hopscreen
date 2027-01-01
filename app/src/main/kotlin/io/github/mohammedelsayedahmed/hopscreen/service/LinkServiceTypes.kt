package io.github.mohammedelsayedahmed.hopscreen.service

import android.annotation.SuppressLint
import android.content.pm.ServiceInfo

/**
 * The foreground types that the link service asks Android for at its start, and in which order (#267, AgDR-0035).
 *
 * A service reads the microphone and the location behind the lock screen only with their types. Android refuses
 * these two to a start from the background, and then the service still must start for the car link. So the start
 * asks for all that it needs first and falls back, one call after the other.
 *
 * Only a driver who uses "Send location to the car" or "New car screen" gets the location type: the new screen
 * shows the speed from the GPS (#261, AgDR-0033). For every other driver, [plan] gives the same calls as before #267.
 */
internal object LinkServiceTypes {

    /** What the service knows when it starts. */
    data class Ask(
        val sdkInt: Int,
        val micGranted: Boolean,
        /** A wireless start up to Android 12: Wi-Fi Direct scans count as location access there. */
        val wifiDirectLocation: Boolean,
        /** The app reads the phone's location in the drive ([wantsLocation]). */
        val readsLocation: Boolean,
    )

    /** The calls to make, in order. [added] is the location type when only [Ask.readsLocation] brings it into a call, else 0. */
    data class Plan(val steps: List<Int>, val added: Int)

    /** The types that Android took. [refused] is true when an earlier call was refused. */
    data class Taken(val types: Int, val refused: Boolean)

    /**
     * True when the service needs the location type: one of the two settings is on, and the app may read the
     * location. The reply to the car works with a rough location too. The speed on the new car screen needs the
     * precise one: Android takes the speed out of a rough location.
     */
    fun wantsLocation(precise: Boolean, rough: Boolean, sendToCar: Boolean, newCarScreen: Boolean): Boolean =
        (sendToCar && (precise || rough)) || (newCarScreen && precise)

    // The microphone constant is a plain int; sdkInt is checked before a call uses it.
    @SuppressLint("InlinedApi")
    fun plan(ask: Ask): Plan {
        val base = CAR or (if (ask.wifiDirectLocation) LOCATION else 0)
        // The microphone type only exists from Android 11; on 10 it is an undeclared type and throws.
        val mic = ask.micGranted && ask.sdkInt >= MIC_TYPE_SDK
        val added = if (ask.readsLocation && base and LOCATION == 0) LOCATION else 0
        val steps = buildList {
            if (added != 0) add(base or (if (mic) MIC else 0) or added)
            if (mic) add(base or MIC)
            add(base)
        }
        return Plan(steps, added)
    }

    /**
     * Makes the calls of [plan] until Android takes one. A SecurityException is Android's refusal of a type, and
     * the next call follows. The call with the added location type goes on after any error, so that this new
     * type can never end a start that worked before. The last call has no net: its error reaches the caller.
     */
    fun start(plan: Plan, onRefused: (types: Int, error: RuntimeException) -> Unit = { _, _ -> }, call: (Int) -> Unit): Taken {
        var refused = false
        for (types in plan.steps.dropLast(1)) {
            try {
                call(types)
                return Taken(types, refused)
            } catch (e: SecurityException) {
                onRefused(types, e)
            } catch (e: RuntimeException) {
                if (types and plan.added == 0) throw e
                onRefused(types, e)
            }
            refused = true
        }
        val last = plan.steps.last()
        call(last)
        return Taken(last, refused)
    }

    /** The types beside the car link, for a log line. */
    @SuppressLint("InlinedApi")
    fun names(types: Int): String = listOfNotNull(
        "microphone".takeIf { types and MIC != 0 },
        "location".takeIf { types and LOCATION != 0 },
    ).joinToString(" and ").ifEmpty { "no extra" }

    private const val CAR = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    private const val LOCATION = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION

    @SuppressLint("InlinedApi")
    private const val MIC = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

    /** The first Android version with the microphone foreground service type (Android 11). */
    private const val MIC_TYPE_SDK = 30
}
