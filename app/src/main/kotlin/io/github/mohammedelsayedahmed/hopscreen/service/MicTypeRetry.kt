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
    )

    private var armed = false

    /** The start fell back to the connected-device type because Android refused the microphone type. */
    fun refusedAtStart() {
        armed = true
    }

    /** A later start got the microphone type, so nothing is missing any more. */
    fun startedWithMic() {
        armed = false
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
        // The microphone constant is a plain int; it is only compared, and sdkInt is checked first.
        @SuppressLint("InlinedApi")
        internal fun canAsk(state: State): Boolean =
            state.sdkInt >= MIC_TYPE_SDK &&
                state.micGranted &&
                (state.currentTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) != 0 &&
                (state.currentTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) == 0 &&
                state.activityInFront &&
                (!state.keyguardLocked || state.appOnTop)
    }
}
