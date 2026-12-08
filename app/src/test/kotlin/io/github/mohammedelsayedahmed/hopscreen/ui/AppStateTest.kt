package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStateTest {

    @Test
    fun homeStates() {
        assertEquals(HomeState.NEEDS_TAP, homeState(serverRunning = false, carConnected = false))
        assertEquals(HomeState.NEEDS_TAP, homeState(serverRunning = false, carConnected = true))
        assertEquals(HomeState.READY, homeState(serverRunning = true, carConnected = false))
        assertEquals(HomeState.CONNECTED, homeState(serverRunning = true, carConnected = true))
    }

    @Test
    fun carScreenFollowsTheLink() {
        // The search shows only while the phone searches. A linked car's picture comes from linkedHome.
        assertEquals(CarView.SEARCHING, carView(HomeState.SEARCHING))
        assertEquals(CarView.SEARCHING, carView(HomeState.CONNECTING))
        for (state in listOf(HomeState.READY, HomeState.NEEDS_TAP, HomeState.NOT_FOUND, HomeState.WIFI_OFF)) {
            assertEquals(state.name, CarView.OFF, carView(state))
        }
    }

    @Test
    fun setupSteps() {
        assertEquals(1, SetupProgress(false, false, false, false).currentStep())
        assertEquals(2, SetupProgress(true, false, false, false).currentStep())
        assertEquals(3, SetupProgress(true, true, false, false).currentStep())
        assertEquals(4, SetupProgress(true, false, true, false).currentStep())
        assertEquals(5, SetupProgress(true, false, true, true).currentStep())
    }

    @Test
    fun wirelessHomeStates() {
        assertEquals(HomeState.NEEDS_TAP, homeState(false, false, WirelessPhase.SEARCHING))
        assertEquals(HomeState.SEARCHING, homeState(true, false, WirelessPhase.SEARCHING))
        assertEquals(HomeState.SEARCHING, homeState(true, false, WirelessPhase.RECONNECTING))
        assertEquals(HomeState.CONNECTING, homeState(true, false, WirelessPhase.CONNECTING))
        assertEquals(HomeState.NOT_FOUND, homeState(true, false, WirelessPhase.NOT_FOUND))
        assertEquals(HomeState.NOT_FOUND, homeState(true, false, WirelessPhase.FAILED))
        assertEquals(HomeState.WIFI_OFF, homeState(true, false, WirelessPhase.WIFI_OFF))
        assertEquals(HomeState.CONNECTED, homeState(true, true, WirelessPhase.IDLE))
    }

    @Test
    fun autoConnectOnlyWhenIdle() {
        val idle = ConnectionSnapshot()
        assertTrue(shouldAutoConnect(idle, hasRememberedCar = true))
        assertTrue(shouldAutoConnect(idle.copy(wireless = WirelessPhase.NOT_FOUND), true))
        assertFalse(shouldAutoConnect(idle, hasRememberedCar = false))
        assertFalse(shouldAutoConnect(idle.copy(link = CarLink.CABLE), true))
        assertFalse(shouldAutoConnect(idle.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING), true))
        assertFalse(shouldAutoConnect(idle.copy(wireless = WirelessPhase.CONNECTING), true))
    }

    @Test
    fun onlyARepeatedPlugInEventLeavesTheRunningCableSessionAlone() {
        val cable = ConnectionSnapshot(link = CarLink.CABLE)
        assertTrue(isRepeatedAttach(redelivered = true, cable))
        assertFalse(isRepeatedAttach(redelivered = false, cable))
        assertFalse(isRepeatedAttach(redelivered = true, ConnectionSnapshot()))
    }

    @Test
    fun autoConnectNeverBesideACableSession() {
        val cableAfterRetry = ConnectionSnapshot(phase = io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase.STREAMING)
        assertFalse(shouldAutoConnect(cableAfterRetry, hasRememberedCar = true))
    }

    @Test
    fun retriesTheCarTheServiceWasLookingFor() {
        val picked = io.github.mohammedelsayedahmed.hopscreen.wireless.RememberedCar("Car B", "02:bb:bb:bb:bb:bb")
        val remembered = io.github.mohammedelsayedahmed.hopscreen.wireless.RememberedCar("Car A", "02:aa:aa:aa:aa:aa")
        assertEquals(picked, carToRetry(ConnectionSnapshot(target = picked), remembered))
        assertEquals(remembered, carToRetry(ConnectionSnapshot(), remembered))
    }

    // --- #40: what Home says for a linked car ---

    private val connectedPhases = listOf(ConnectionPhase.ATTACHED, ConnectionPhase.STREAMING, ConnectionPhase.RECONNECTING)

    @Test
    fun `a linked car that has not shown the picture says to open its phone-link app`() {
        for (phase in connectedPhases) {
            val qd = linkedHome(phase, CarKind.QDLINK, carShowsPicture = false)!!
            assertEquals(phase.name, LinkedTitle.CONNECTED_TO, qd.title)
            assertEquals(phase.name, R.string.home_linked_body_qd, qd.body)
            assertNull(phase.name, qd.hint)
            assertEquals(phase.name, CarView.WAITING, qd.picture)
            assertEquals(phase.name, R.string.ring_waiting, qd.pictureLabel)
            assertEquals(phase.name, R.string.home_car_caption_waiting, qd.caption)

            val other = linkedHome(phase, CarKind.OTHER, carShowsPicture = false)!!
            assertEquals(phase.name, LinkedTitle.CONNECTED_TO, other.title)
            assertEquals(phase.name, R.string.home_linked_body, other.body)
            assertNull(phase.name, other.hint)
            assertEquals(phase.name, CarView.WAITING, other.picture)
            assertEquals(phase.name, R.string.ring_waiting, other.pictureLabel)
            assertEquals(phase.name, R.string.home_car_caption_waiting, other.caption)
        }
    }

    @Test
    fun `a car that showed the picture gets the claim, and a hint for the car's home page`() {
        for (phase in connectedPhases) {
            val qd = linkedHome(phase, CarKind.QDLINK, carShowsPicture = true)!!
            assertEquals(phase.name, LinkedTitle.NAME, qd.title)
            assertEquals(phase.name, R.string.home_connected_body, qd.body)
            assertEquals(phase.name, R.string.home_shown_hint_qd, qd.hint)
            assertEquals(phase.name, CarView.LINKED, qd.picture)
            assertNull(phase.name, qd.pictureLabel)
            assertEquals(phase.name, R.string.home_car_caption, qd.caption)

            val other = linkedHome(phase, CarKind.OTHER, carShowsPicture = true)!!
            assertEquals(phase.name, LinkedTitle.NAME, other.title)
            assertEquals(phase.name, R.string.home_connected_body, other.body)
            assertEquals(phase.name, R.string.home_shown_hint, other.hint)
            assertEquals(phase.name, CarView.LINKED, other.picture)
            assertEquals(phase.name, R.string.home_car_caption, other.caption)
        }
    }

    @Test
    fun `no car is linked in the other phases, whatever the kind and the flag`() {
        for (phase in ConnectionPhase.values().filter { it !in connectedPhases }) {
            for (kind in CarKind.values()) {
                for (shown in listOf(false, true)) {
                    assertNull("$phase $kind $shown", linkedHome(phase, kind, shown))
                }
            }
        }
    }

    @Test
    fun `no text before the first proof claims Android Auto is on the car screen`() {
        // The claim is R.string.home_connected_body; it must wait for the flag in every phase and kind.
        for (phase in connectedPhases) for (kind in CarKind.values()) {
            assertNotEquals("$phase $kind", R.string.home_connected_body, linkedHome(phase, kind, carShowsPicture = false)!!.body)
            assertNotEquals("$phase $kind", CarView.LINKED, linkedHome(phase, kind, carShowsPicture = false)!!.picture)
        }
    }

    @Test
    fun `only a cable to a QDriveLink unit names QDLink`() {
        val neusoft = ConnectionSnapshot(link = CarLink.CABLE, accessoryManufacturer = "Neusoft")
        assertEquals(CarKind.QDLINK, carKind(neusoft))
        assertEquals(CarKind.OTHER, carKind(neusoft.copy(accessoryManufacturer = "Carbit")))
        assertEquals(CarKind.OTHER, carKind(neusoft.copy(accessoryManufacturer = null)))
        // A wireless session keeps the maker of an earlier cable session in the snapshot.
        assertEquals(CarKind.OTHER, carKind(neusoft.copy(link = CarLink.WIRELESS)))
        assertEquals(CarKind.OTHER, carKind(neusoft.copy(link = CarLink.NONE)))
    }
}
