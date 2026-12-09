package io.github.mohammedelsayedahmed.hopscreen.wireless

import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.mock

class ConnectConfigTest {
    /** A config as `WifiP2pConfig()` leaves it on the phone: intent AUTO (-1), push-button WPS. */
    private fun newPlatformConfig(): WifiP2pConfig = mock(WifiP2pConfig::class.java).apply {
        groupOwnerIntent = WifiP2pConfig.GROUP_OWNER_INTENT_AUTO
        wps = mock(WpsInfo::class.java).apply { setup = WpsInfo.PBC }
    }

    @Test
    fun androidStillChoosesTheGroupOwner() {
        val config = connectConfig(newPlatformConfig(), "02:08:22:db:98:fb", pushButton = true)
        assertEquals(-1, config.groupOwnerIntent)
        assertEquals(WifiP2pConfig.GROUP_OWNER_INTENT_AUTO, config.groupOwnerIntent)
    }

    @Test
    fun setsTheCarAddressAndPushButton() {
        val start = newPlatformConfig().apply { wps.setup = WpsInfo.INVALID }
        val config = connectConfig(start, "02:08:22:db:98:fb", pushButton = true)
        assertSame(start, config)
        assertEquals("02:08:22:db:98:fb", config.deviceAddress)
        assertEquals(WpsInfo.PBC, config.wps.setup)
    }

    @Test
    fun leavesTheWpsMethodWhenTheCarHasNoPushButton() {
        val start = newPlatformConfig().apply { wps.setup = WpsInfo.INVALID }
        val config = connectConfig(start, "02:08:22:db:98:fb", pushButton = false)
        assertEquals(WpsInfo.INVALID, config.wps.setup)
        assertEquals(WifiP2pConfig.GROUP_OWNER_INTENT_AUTO, config.groupOwnerIntent)
    }
}
