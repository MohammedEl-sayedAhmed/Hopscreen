package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.carscreen.MadeUpCall.State
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import kotlin.math.abs
import kotlin.math.roundToInt

/** The card, the strip and the Phone button in each look, for a person to look at (#257). */
internal val callPictures = Section("callpictures") {
    inEachLook { callOnEachPage(it) }
}

/** Callers that are hard to fit, for the card and the strip. */
private fun hardCallers(look: Look): Map<String, MadeUpCall> = buildMap {
    if (look.night) return@buildMap
    if (look.arabic) {
        put("long", MadeUpCall(State.ACTIVE, MadeUpCall.LONG_ARABIC, seconds = 131))
    } else {
        put("long", MadeUpCall(State.ACTIVE, MadeUpCall.LONG, seconds = 131))
        put("number", MadeUpCall(State.ACTIVE, null, seconds = 131))
    }
    put("number-one-hour", MadeUpCall(State.ACTIVE, null, seconds = 3731))
    put("hidden", MadeUpCall(State.ACTIVE, null, number = null, seconds = 131))
}

private fun Bench.callOnEachPage(look: Look) {
    val s = CallScreen(this, look.width, look.height)
    nightLook(look.night)
    phone.setClock()
    s.screen.startVideo()
    // The call time moves, so the picture never stands still.
    fun shoot(page: String) {
        SystemClock.sleep(1000)
        pictures.save("call-${look.name}-$page", s.rig.car.bitmap())
    }
    val caller = if (look.arabic) MadeUpCall.MAMA_ARABIC else MadeUpCall.MAMA
    s.screen.tap(BarButton.MAPS)
    s.session.calls(MadeUpCall(State.RINGING, caller))
    shoot("maps-rings")
    check("$look: no strip while the phone rings", !s.stripShows())
    s.screen.openHome()
    shoot("home-rings")
    s.session.calls(MadeUpCall(State.ACTIVE, caller, seconds = 131))
    shoot("home-runs")
    s.screen.tap(BarButton.MAPS)
    waitUntil(5000) { s.stripShows() }
    shoot("strip")
    val strip = checkNotNull(s.strip) { "no strip" }
    val at = IntArray(2).also(strip::getLocationInWindow)
    val stands = listOf(at[0], at[1], at[0] + strip.width, at[1] + strip.height)
    val wanted = listOf(s.place.x, s.place.y, s.place.right, s.place.bottom).map { (it * s.rig.units.scale).roundToInt() }
    // One pixel is only rounding.
    check("$look: the strip stands at its place", s.stripShows() && stands.zip(wanted).all { (a, b) -> abs(a - b) <= 1 }, "$stands, wanted $wanted")
    s.screen.tap(BarButton.PHONE)
    shoot("phone-runs")

    for ((name, call) in hardCallers(look)) {
        s.session.calls(MadeUpCall(State.ENDED, null))
        s.screen.openHome()
        s.session.calls(call)
        val onCard = waitUntil(5000) { s.cardHasCall() }
        shoot("$name-home")
        s.screen.tap(BarButton.MAPS)
        val onStrip = waitUntil(5000) { s.stripShows() }
        shoot("$name-strip")
        check("$look: the caller \"$name\" shows on the card and on the strip", onCard != null && onStrip != null)
    }
    s.end()
}
