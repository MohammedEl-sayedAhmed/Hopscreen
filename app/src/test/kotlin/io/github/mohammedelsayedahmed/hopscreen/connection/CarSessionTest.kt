package io.github.mohammedelsayedahmed.hopscreen.connection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarSessionTest {

    private fun snapshot(link: CarLink = CarLink.NONE, phase: ConnectionPhase = ConnectionPhase.DISCONNECTED, wireless: WirelessPhase = WirelessPhase.IDLE) =
        ConnectionSnapshot(link = link, phase = phase, wireless = wireless)

    @Test
    fun `no car session when nothing is connected`() {
        assertFalse(isCarSessionActive(snapshot()))
        assertFalse(isCarSessionActive(snapshot(wireless = WirelessPhase.NOT_FOUND)))
        assertFalse(isCarSessionActive(snapshot(phase = ConnectionPhase.ERROR)))
    }

    @Test
    fun `a cable session counts from the start`() {
        assertTrue(isCarSessionActive(snapshot(link = CarLink.CABLE)))
        assertTrue(isCarSessionActive(snapshot(link = CarLink.CABLE, phase = ConnectionPhase.STREAMING)))
    }

    @Test
    fun `a wireless session counts while it searches, connects and streams`() {
        assertTrue(isCarSessionActive(snapshot(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING)))
        assertTrue(isCarSessionActive(snapshot(link = CarLink.WIRELESS, wireless = WirelessPhase.CONNECTING)))
        assertTrue(isCarSessionActive(snapshot(link = CarLink.WIRELESS, phase = ConnectionPhase.STREAMING)))
    }

    @Test
    fun `a connected phase counts even if the link is not set`() {
        assertTrue(isCarSessionActive(snapshot(phase = ConnectionPhase.ATTACHED)))
        assertTrue(isCarSessionActive(snapshot(phase = ConnectionPhase.RECONNECTING)))
    }
}
