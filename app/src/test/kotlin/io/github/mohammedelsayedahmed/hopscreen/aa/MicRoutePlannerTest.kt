package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaAudioRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixtures are lists of input device types in the shape that `AudioManager.getDevices(GET_DEVICES_INPUTS)`
 * gives on a phone. The values are the `AudioDeviceInfo.TYPE_*` numbers.
 */
class MicRoutePlannerTest {

    private companion object {
        const val WIRED_HEADSET = 3 // TYPE_WIRED_HEADSET
        const val BLUETOOTH_SCO = 7 // TYPE_BLUETOOTH_SCO
        const val USB_DEVICE = 11 // TYPE_USB_DEVICE
        const val BUILTIN_MIC = 15 // TYPE_BUILTIN_MIC
        const val FM_TUNER = 16 // TYPE_FM_TUNER
        const val TELEPHONY = 18 // TYPE_TELEPHONY
        const val REMOTE_SUBMIX = 25 // TYPE_REMOTE_SUBMIX
        const val BLE_HEADSET = 26 // TYPE_BLE_HEADSET

        /** A phone with no headset: bottom and back mics, plus the inputs that no app records from. */
        val PHONE_ALONE = listOf(BUILTIN_MIC, BUILTIN_MIC, FM_TUNER, TELEPHONY)

        /** The same phone while a car kit holds Bluetooth SCO. Android lists the SCO input first. */
        val PHONE_WITH_CAR_KIT = listOf(BLUETOOTH_SCO, BUILTIN_MIC, BUILTIN_MIC, FM_TUNER, TELEPHONY)

        /** A phone with a wired headset, a LE Audio headset and a USB device. */
        val PHONE_WITH_HEADSETS = listOf(WIRED_HEADSET, BLE_HEADSET, USB_DEVICE, BUILTIN_MIC, REMOTE_SUBMIX)

        val API_LEVELS = listOf(29, 30, 31, 33, 34, 36, 37)
    }

    @Test
    fun `the default route leaves the mic to Android at every API level`() {
        for (sdk in API_LEVELS) {
            val plan = MicRoutePlanner.plan(AaAudioRoute.PHONE_DIRECT, sdk, PHONE_WITH_CAR_KIT)
            assertNull("API $sdk", plan.preferredInput)
            assertFalse("API $sdk", plan.clearCommunicationDevice)
        }
    }

    @Test
    fun `Bluetooth if connected leaves the mic to Android at every API level`() {
        for (sdk in API_LEVELS) {
            val plan = MicRoutePlanner.plan(AaAudioRoute.BT_PREFERRED, sdk, PHONE_WITH_CAR_KIT)
            assertNull("API $sdk", plan.preferredInput)
            assertFalse("API $sdk", plan.clearCommunicationDevice)
        }
    }

    @Test
    fun `phone only picks the first built-in mic, not the car kit`() {
        for (sdk in API_LEVELS) {
            val plan = MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, sdk, PHONE_WITH_CAR_KIT)
            assertEquals("API $sdk", 1, plan.preferredInput)
        }
    }

    @Test
    fun `phone only picks the built-in mic over wired, LE Audio and USB inputs`() {
        assertEquals(3, MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 34, PHONE_WITH_HEADSETS).preferredInput)
    }

    @Test
    fun `phone only picks the built-in mic of a phone with no headset`() {
        assertEquals(0, MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 29, PHONE_ALONE).preferredInput)
    }

    @Test
    fun `phone only with no built-in mic in the list falls back to Android's choice`() {
        assertNull(MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 34, listOf(BLUETOOTH_SCO, TELEPHONY)).preferredInput)
        assertNull(MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 34, emptyList()).preferredInput)
    }

    @Test
    fun `phone only clears the app's communication device from API 31 only`() {
        assertFalse(MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 29, PHONE_WITH_CAR_KIT).clearCommunicationDevice)
        assertFalse(MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 30, PHONE_WITH_CAR_KIT).clearCommunicationDevice)
        for (sdk in listOf(31, 33, 34, 36, 37)) {
            assertTrue("API $sdk", MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, sdk, PHONE_WITH_CAR_KIT).clearCommunicationDevice)
        }
    }

    @Test
    fun `phone only clears the communication device even when no built-in mic is listed`() {
        val plan = MicRoutePlanner.plan(AaAudioRoute.DEVICE_ONLY, 31, emptyList())
        assertNull(plan.preferredInput)
        assertTrue(plan.clearCommunicationDevice)
    }

    @Test
    fun `input names in the log`() {
        assertEquals("built-in mic", MicRoutePlanner.inputName(BUILTIN_MIC))
        assertEquals("SCO", MicRoutePlanner.inputName(BLUETOOTH_SCO))
        assertEquals("BLE headset", MicRoutePlanner.inputName(BLE_HEADSET))
        assertEquals("wired headset", MicRoutePlanner.inputName(WIRED_HEADSET))
        assertEquals("none", MicRoutePlanner.inputName(null))
        assertEquals("type9999", MicRoutePlanner.inputName(9999))
    }
}
