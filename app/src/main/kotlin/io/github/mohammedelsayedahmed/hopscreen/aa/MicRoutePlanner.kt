package io.github.mohammedelsayedahmed.hopscreen.aa

import android.media.AudioDeviceInfo
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PhoneAudioTracker
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaAudioRoute

/**
 * Chooses how [AaMicCapture] routes the mic for one session. It reads the route setting, the API level
 * and the types of the phone's input devices, and makes no Android call, so unit tests cover it.
 */
internal object MicRoutePlanner {

    /** API 31 (Android 12) adds `AudioManager.clearCommunicationDevice` and `getCommunicationDevice`. */
    const val COMMUNICATION_DEVICE_API = 31

    /**
     * [preferredInput] is the index, in the input device list, of the mic to give to
     * `AudioRecord.setPreferredDevice`, or null to keep Android's choice. [clearCommunicationDevice] tells
     * the capture to cancel this app's own communication device request at start and at stop.
     */
    data class Plan(val preferredInput: Int?, val clearCommunicationDevice: Boolean)

    fun plan(route: AaAudioRoute, sdkInt: Int, inputTypes: List<Int>): Plan {
        // "Phone's own Bluetooth" (the default) and "Bluetooth if connected" keep Android's choice: the
        // mic of the communication device, such as a car kit, when one is active, else the phone's mic.
        if (route != AaAudioRoute.DEVICE_ONLY) return Plan(preferredInput = null, clearCommunicationDevice = false)
        // "Phone speaker and mic": always the phone's own mic. A phone can list more than one built-in
        // mic (bottom, back); the first one is the main mic.
        val builtIn = inputTypes.indexOf(AudioDeviceInfo.TYPE_BUILTIN_MIC).takeIf { it >= 0 }
        return Plan(preferredInput = builtIn, clearCommunicationDevice = sdkInt >= COMMUNICATION_DEVICE_API)
    }

    /** A short name of an input device type for the log. */
    fun inputName(type: Int?): String = when (type) {
        null -> "none"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "built-in mic"
        else -> PhoneAudioTracker.outputName(type)
    }
}
