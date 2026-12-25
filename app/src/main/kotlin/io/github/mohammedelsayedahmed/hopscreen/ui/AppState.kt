package io.github.mohammedelsayedahmed.hopscreen.ui

import androidx.annotation.StringRes
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.Screen
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import io.github.mohammedelsayedahmed.hopscreen.link.QdTransport
import io.github.mohammedelsayedahmed.hopscreen.wireless.RememberedCar
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase

enum class HomeState { READY, NEEDS_TAP, CONNECTED, SEARCHING, CONNECTING, NOT_FOUND, WIFI_OFF }

/** The server comes first: without it nothing works, car or not. */
fun homeState(serverRunning: Boolean, carConnected: Boolean, wireless: WirelessPhase = WirelessPhase.IDLE): HomeState = when {
    !serverRunning -> HomeState.NEEDS_TAP
    carConnected -> HomeState.CONNECTED
    wireless == WirelessPhase.SEARCHING || wireless == WirelessPhase.RECONNECTING -> HomeState.SEARCHING
    wireless == WirelessPhase.CONNECTING -> HomeState.CONNECTING
    wireless == WirelessPhase.NOT_FOUND || wireless == WirelessPhase.FAILED -> HomeState.NOT_FOUND
    wireless == WirelessPhase.WIFI_OFF -> HomeState.WIFI_OFF
    else -> HomeState.READY
}

/** The car the last search was for, so Try again doesn't silently switch to the remembered one. */
fun carToRetry(snapshot: ConnectionSnapshot, remembered: RememberedCar?): RememberedCar? = snapshot.target ?: remembered

/** Opening the app connects to the remembered car, unless a cable or wireless attempt is already running. */
fun shouldAutoConnect(snapshot: ConnectionSnapshot, hasRememberedCar: Boolean): Boolean =
    hasRememberedCar && snapshot.link == CarLink.NONE && !snapshot.phase.isCarConnected() && snapshot.wireless in setOf(
        WirelessPhase.IDLE, WirelessPhase.NOT_FOUND, WirelessPhase.FAILED, WirelessPhase.WIFI_OFF,
    )

/** A recreated activity gets its old plug-in event again; a running cable session must not restart for it. */
fun isRepeatedAttach(redelivered: Boolean, snapshot: ConnectionSnapshot): Boolean =
    redelivered && snapshot.link == CarLink.CABLE

fun ConnectionPhase.isCarConnected(): Boolean =
    this == ConnectionPhase.ATTACHED || this == ConnectionPhase.STREAMING || this == ConnectionPhase.RECONNECTING

/** Which phone-link app the driver opens: QDLink on a cable to a QDriveLink head unit, else the car's own. */
enum class CarKind { QDLINK, OTHER }

fun carKind(snapshot: ConnectionSnapshot): CarKind =
    if (snapshot.link == CarLink.CABLE && snapshot.accessoryManufacturer == QdTransport.MANUFACTURER) CarKind.QDLINK else CarKind.OTHER

/** How the Home card names the car: with "Connected to", or by its name alone. */
enum class LinkedTitle { CONNECTED_TO, NAME }

/** What the Home card and the car picture say while the car is linked. */
data class LinkedHome(
    val title: LinkedTitle,
    @StringRes val body: Int,
    /** A quiet line under the body; null when the body already says it. */
    @StringRes val hint: Int?,
    val picture: CarView,
    /** The picture's label (null when it is Android Auto) and its caption. */
    @StringRes val pictureLabel: Int?,
    @StringRes val caption: Int,
)

/**
 * What Home says for [phase], [kind] and [carShowsPicture]; null when the car is not linked. A linked cable alone
 * does not mean the car shows the picture: a QDLink car sits on its own home page until the driver opens QDLink.
 * So the claim waits for [carShowsPicture], and before it the card says what to do (#40).
 */
fun linkedHome(phase: ConnectionPhase, kind: CarKind, carShowsPicture: Boolean): LinkedHome? {
    if (!phase.isCarConnected()) return null
    val qd = kind == CarKind.QDLINK
    return if (carShowsPicture) {
        LinkedHome(
            LinkedTitle.NAME, R.string.home_connected_body, if (qd) R.string.home_shown_hint_qd else R.string.home_shown_hint,
            CarView.LINKED, null, R.string.home_car_caption,
        )
    } else {
        LinkedHome(
            LinkedTitle.CONNECTED_TO, if (qd) R.string.home_linked_body_qd else R.string.home_linked_body, null,
            CarView.WAITING, R.string.ring_waiting, R.string.home_car_caption_waiting,
        )
    }
}

data class SetupProgress(
    val permissionsGranted: Boolean,
    val devModeConfirmed: Boolean,
    val serverRunning: Boolean,
    val carConnectedOnce: Boolean,
)

/** First unfinished step, 1..4, or 5 when all are done. A running server proves developer mode is on. */
fun SetupProgress.currentStep(): Int = when {
    !permissionsGranted -> 1
    !(devModeConfirmed || serverRunning) -> 2
    !serverRunning -> 3
    !carConnectedOnce -> 4
    else -> 5
}

/** Where Back goes from [screen]. The Advanced sub-screens go to Advanced, and Advanced to Settings. */
fun backTarget(screen: Screen, fromSettings: Boolean, nearbyFrom: Screen): Screen = when (screen) {
    Screen.NEARBY -> nearbyFrom
    Screen.CAR_PICTURE, Screen.SOUND_MIC, Screen.UPDATES, Screen.DEVELOPER -> Screen.ADVANCED
    Screen.CAR_TEST -> Screen.DEVELOPER
    Screen.ADVANCED -> Screen.SETTINGS
    Screen.HELP, Screen.ABOUT -> if (fromSettings) Screen.SETTINGS else Screen.HOME
    else -> Screen.HOME
}
