package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery.AaResolution
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaSize
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultResolutionTest {
    @Test
    fun `auto uses 1080p on a car screen wider than 1280 px`() {
        assertEquals(AaResolution.R1920X1080, AaServiceDiscovery.defaultResolution(false, AaSize.AUTO, carLongSide = 1760))
    }

    @Test
    fun `auto keeps 720p on a 1280 px car screen`() {
        assertEquals(AaResolution.R1280X720, AaServiceDiscovery.defaultResolution(false, AaSize.AUTO, carLongSide = 1280))
    }

    @Test
    fun `auto keeps 720p when no car is known yet`() {
        assertEquals(AaResolution.R1280X720, AaServiceDiscovery.defaultResolution(false, AaSize.AUTO, carLongSide = 0))
    }

    @Test
    fun `a chosen size wins over the car screen`() {
        assertEquals(AaResolution.R1280X720, AaServiceDiscovery.defaultResolution(false, AaSize.P720, carLongSide = 1920))
        assertEquals(AaResolution.R1920X1080, AaServiceDiscovery.defaultResolution(false, AaSize.P1080, carLongSide = 800))
    }

    @Test
    fun `portrait cars get the portrait sizes`() {
        assertEquals(AaResolution.R1080X1920, AaServiceDiscovery.defaultResolution(true, AaSize.AUTO, carLongSide = 1920))
        assertEquals(AaResolution.R720X1280, AaServiceDiscovery.defaultResolution(true, AaSize.AUTO, carLongSide = 1024))
    }
}
