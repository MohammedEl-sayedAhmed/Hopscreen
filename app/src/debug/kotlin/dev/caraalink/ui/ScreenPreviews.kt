package dev.caraalink.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.caraalink.connection.CarIdentity
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.ui.theme.HopscreenTheme
import dev.caraalink.wireless.NearbyDevice

// Debug builds only. Each preview shows one state of a screen, so the look can be checked
// on a phone or an emulator with no car: open it through the tooling's PreviewActivity.

private const val CAR = "Kia Sportage"

@Composable
private fun Home(server: Boolean, snapshot: ConnectionSnapshot, search: String? = CAR) =
    HopscreenTheme { HomeContent(server, snapshot, search, {}, {}) }

@Preview @Composable fun HomeNeedsTap() = Home(false, ConnectionSnapshot())
@Preview @Composable fun HomeReady() = Home(true, ConnectionSnapshot(), search = null)
@Preview @Composable fun HomeSearching() = Home(true, ConnectionSnapshot(wireless = WirelessPhase.SEARCHING))
@Preview @Composable fun HomeConnecting() = Home(true, ConnectionSnapshot(wireless = WirelessPhase.CONNECTING))
@Preview @Composable fun HomeWireless() =
    Home(true, ConnectionSnapshot(phase = ConnectionPhase.STREAMING, link = CarLink.WIRELESS, carName = CAR))
@Preview @Composable fun HomeCable() =
    Home(true, ConnectionSnapshot(phase = ConnectionPhase.STREAMING, link = CarLink.CABLE, carName = CAR))
// The car named itself and the driver has not answered yet; then the same car after "Yes".
private val EMGRAND = CarIdentity("003/2CC/107", "Geely Emgrand", fromUser = false, confirmed = false)
@Preview @Composable fun HomeCarStarting() = Home(
    true,
    ConnectionSnapshot(phase = ConnectionPhase.ATTACHED, link = CarLink.CABLE, carName = "Geely Emgrand", carIdentity = EMGRAND),
)
@Preview @Composable fun HomeCarConfirmed() = Home(
    true,
    ConnectionSnapshot(phase = ConnectionPhase.STREAMING, link = CarLink.CABLE, carName = "Geely Emgrand", carIdentity = EMGRAND.copy(confirmed = true)),
)
@Preview @Composable fun HomeNotFound() = Home(
    true,
    ConnectionSnapshot(wireless = WirelessPhase.NOT_FOUND, suggestion = NearbyDevice(CAR, "02:00:00:00:00:01", isCar = true)),
)
@Preview @Composable fun HomeWifiOff() = Home(true, ConnectionSnapshot(wireless = WirelessPhase.WIFI_OFF))

@Composable
private fun Setup(page: Int) = HopscreenTheme { SetupContent(page, {}, {}, {}, {}) }

@Preview @Composable fun SetupPermissions() = Setup(1)
@Preview @Composable fun SetupDevMode() = Setup(2)
@Preview @Composable fun SetupServer() = Setup(3)
@Preview @Composable fun SetupCar() = Setup(4)
