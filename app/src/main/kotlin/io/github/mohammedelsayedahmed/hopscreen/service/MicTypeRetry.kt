package io.github.mohammedelsayedahmed.hopscreen.service

import android.annotation.SuppressLint
import android.content.pm.ServiceInfo

/**
 * Decides when the link service asks again for the microphone type that Android refused at start.
 *
 * Android 14 and later refuse the microphone type to a service that starts while no app screen is
 * visible, for example when the cable goes in on a locked phone. The service then runs with the
 * connected-device type only. A later startForeground() call with the type added is allowed once an
 * app screen is in front. This class allows exactly one such call for each refused start, and only
 * when an app screen is really in front, so the call is not wasted behind the lock screen: the phone is
 * unlocked, or the screen shows over the lock screen.
 *
 * The location type (#267) goes the same way: the start asks for it together with the microphone, and this one call
 * adds what the start did not get. Only a driver whose service wants the location has [State.locationWanted].
 */
internal class MicTypeRetry {

    /** What the service sees at the moment it could ask again. */
    data class State(
        val sdkInt: Int,
        val micGranted: Boolean,
        /** The service's current foreground types, as from Service.getForegroundServiceType(). */
        val currentTypes: Int,
        /** True while an activity of this app is resumed. */
        val activityInFront: Boolean,
        val keyguardLocked: Boolean,
        /**
         * True when Android counts this app as the one on top. Behind the lock screen a resumed activity
         * is only "top sleeping"; an activity that shows over the lock screen is on top.
         */
        val appOnTop: Boolean,
        /** The service wants the location type ([LinkServiceTypes.wantsLocation]). */
        val locationWanted: Boolean = false,
    )

    private var armed = false

    /** Android refused a call of the start, so the service can miss the microphone type, the location type, or both. */
    fun refusedAtStart() {
        armed = true
    }

    /**
     * Android took [types], at a later start or for the voice button. The one call ends only when nothing is
     * missing any more: the microphone is there, and the location too when the service wants it.
     */
    fun took(types: Int, locationWanted: Boolean) {
        if (missing(types, micWanted = true, locationWanted) == 0) armed = false
    }

    /** The service is stopping. */
    fun clear() {
        armed = false
    }

    /** True at most once for each refused start: then the caller asks again, whatever the result. */
    fun take(state: State): Boolean {
        if (!armed || !canAsk(state)) return false
        armed = false
        return true
    }

    companion object {
        /** The first Android version with the microphone foreground service type (Android 11). */
        private const val MIC_TYPE_SDK = 30

        /** The service must still be in the foreground for the car link: a service that stopped is never put back. */
        internal fun canAsk(state: State): Boolean =
            state.sdkInt >= MIC_TYPE_SDK &&
                missing(state) != 0 &&
                (state.currentTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) != 0 &&
                state.activityInFront &&
                (!state.keyguardLocked || state.appOnTop)

        /** The types that the service may have and does not hold: the microphone, and the location. */
        internal fun missing(state: State): Int = missing(state.currentTypes, state.micGranted, state.locationWanted)

        // The microphone constant is a plain int; it is only compared, and sdkInt is checked first.
        @SuppressLint("InlinedApi")
        private fun missing(currentTypes: Int, micWanted: Boolean, locationWanted: Boolean): Int {
            val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE.takeIf { micWanted && currentTypes and it == 0 } ?: 0
            val location = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION.takeIf { locationWanted && currentTypes and it == 0 } ?: 0
            return mic or location
        }

        /**
         * The calls that add the missing types, as [LinkServiceTypes.start] makes them. Without the location type,
         * it is the one call of before. With it, a second call follows a refusal, without the location: it adds
         * the microphone alone, or it holds the types that the service has.
         */
        internal fun plan(state: State): LinkServiceTypes.Plan = plan(state.currentTypes, missing(state))

        /**
         * The calls for the car's voice button. They always ask for the microphone, also without its permission:
         * Android then refuses, and the button gets that answer. The last call never has a location that the
         * service does not hold, so a refused location leaves the microphone.
         */
        internal fun voicePlan(currentTypes: Int, locationWanted: Boolean): LinkServiceTypes.Plan =
            plan(currentTypes, missing(currentTypes, micWanted = true, locationWanted))

        private fun plan(currentTypes: Int, missing: Int): LinkServiceTypes.Plan {
            val location = missing and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            val steps = listOfNotNull(currentTypes or missing, (currentTypes or (missing xor location)).takeIf { location != 0 })
            return LinkServiceTypes.Plan(steps, added = location)
        }
    }
}
