package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class SystemEventsLogTest {

    @Test
    fun `usb state lists the true flags and the active functions`() {
        val extras = mapOf("connected" to true, "configured" to true, "host_connected" to false, "accessory" to true, "adb" to true, "mtp" to false)
        assertEquals("connected configured functions=accessory,adb", SystemEventsLog.usbState(extras))
    }

    @Test
    fun `no cable reads as disconnected`() {
        assertEquals("disconnected", SystemEventsLog.usbState(mapOf("connected" to false, "configured" to false)))
    }
}
