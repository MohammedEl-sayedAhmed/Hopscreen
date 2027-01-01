package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.view.View
import androidx.compose.ui.graphics.toArgb
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.carui.BarLook
import io.github.mohammedelsayedahmed.hopscreen.carui.CarColors
import io.github.mohammedelsayedahmed.hopscreen.carui.CarUnits
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeDoor
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeLayout
import io.github.mohammedelsayedahmed.hopscreen.carui.Place
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import io.github.mohammedelsayedahmed.hopscreen.video.LivingCarScreen

// Home on a car screen: open it, close it, tap its cards, and see if it shows.

internal val CarRig.units get() = CarUnits(car.width, car.height)

/** Where the cards of Home stand now. */
internal val CarRig.home get() = HomeLayout(units, rtl = window!!.layer.layoutDirection == View.LAYOUT_DIRECTION_RTL)

/** Taps a point in units, as docs/car-screen.md counts them. */
internal fun CarRig.tapUnits(x: Float, y: Float) = tap((x * units.scale).toInt(), (y * units.scale).toInt())
internal fun CarRig.tapMiddle(place: Place) = tapUnits(place.x + place.width / 2, place.y + place.height / 2)

/** The colour at a point in units. */
internal fun CarRig.colourAt(x: Float, y: Float) = car.colour((x * units.scale).toInt(), (y * units.scale).toInt())

/** Which page the app thinks is in front. */
internal val CarRig.door: HomeDoor
    get() = LivingCarScreen::class.java.getDeclaredField("door").apply { isAccessible = true }.get(display.living) as HomeDoor
internal val CarRig.inFront: BarLook get() = door.bar

/** True when Home drew once and is ready for the driver. */
internal val CarRig.homeDrew
    get() = LivingCarScreen::class.java.getDeclaredField("drawnHome").apply { isAccessible = true }.get(display.living) != null

/** True when the car's picture has the clock card and the ground of Home, in the colours of [night]. */
internal fun CarRig.homeShows(night: Boolean? = NightMode.night.value): Boolean {
    // The app makes its window a moment after the first page was asked for.
    if (window == null) return false
    val colours = CarColors.of(night)
    val clock = home.clock
    val rtl = window!!.layer.layoutDirection == View.LAYOUT_DIRECTION_RTL
    // The corner above the clock has no text, and the strip below the card has the ground. The other side of the card
    // can have the box of the phone's widget (#262).
    val inCard = colourAt(if (rtl) clock.right - 60 else clock.x + 60, clock.y + 30)
    val between = colourAt(clock.x + clock.width / 2, clock.bottom + 10)
    return near(inCard, colours.card.toArgb()) && near(between, colours.ground.toArgb())
}

/** Opens Home over Android Auto, as the exit icon does. */
internal fun CarRig.openHome() {
    checkNotNull(waitUntil { display.mode == CarDisplay.Mode.AA && display.living!!.hasHome }) { "Android Auto does not run" }
    check(display.openHome()) { "Home did not open" }
    checkNotNull(waitUntil { homeShows() }) { "Home does not show" }
}

internal fun CarRig.tapAllApps() = tapMiddle(home.allApps)
