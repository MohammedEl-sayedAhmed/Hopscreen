package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import androidx.compose.ui.text.TextLayoutResult
import io.github.mohammedelsayedahmed.hopscreen.carscreen.MadeUpCall.State
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import java.util.Locale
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
        put("number-as-name-one-hour", MadeUpCall(State.ACTIVE, MadeUpCall.NUMBER_17, seconds = 3731))
        put("number-15-digits-one-hour", MadeUpCall(State.ACTIVE, null, MadeUpCall.NUMBER_15_DIGITS, seconds = 3731))
    }
    put("number-one-hour", MadeUpCall(State.ACTIVE, null, seconds = 3731))
    put("number-17-one-hour", MadeUpCall(State.ACTIVE, null, MadeUpCall.NUMBER_17, seconds = 3731))
    put("hidden", MadeUpCall(State.ACTIVE, null, number = null, seconds = 131))
    put("hidden-one-hour", MadeUpCall(State.ACTIVE, null, number = null, seconds = 3731))
}

/**
 * All [wanted] texts of a call show to their end. Only a name may be cut: the sheet says so. The line has the height of
 * each text, which is about 1.2 times its size, and never the caller.
 */
private fun Bench.nothingIsCut(where: String, call: MadeUpCall, texts: List<TextLayoutResult>, wanted: Int, scale: Float) {
    val mayBeCut = call.name?.takeIf { name -> name.any(Char::isLetter) }
    val lines = texts.map { layout ->
        val text = layout.layoutInput.text.text
        val name = if (text == call.name || text == call.number) "the caller" else text
        val high = String.format(Locale.US, "%.1f", layout.multiParagraph.getLineHeight(0) / scale)
        "$name $high high${if (layout.isLineEllipsized(0)) ", cut" else ""}"
    }
    val cut = texts.any { it.isLineEllipsized(0) && it.layoutInput.text.text != mayBeCut }
    check("$where: no text is cut", texts.size == wanted && !cut, lines)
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
    val scale = s.rig.units.scale
    // On a narrow strip, Hang up is an icon.
    val onStrip = s.rig.units.pick(3, 2)
    val caller = if (look.arabic) MadeUpCall.MAMA_ARABIC else MadeUpCall.MAMA
    s.screen.tap(BarButton.MAPS)
    val rings = MadeUpCall(State.RINGING, caller)
    s.session.calls(rings)
    shoot("maps-rings")
    check("$look: no strip while the phone rings", !s.stripShows())
    s.screen.openHome()
    shoot("home-rings")
    nothingIsCut("$look, the card while the phone rings", rings, s.textsOnCard(), 4, scale)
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
        val cardCame = waitUntil(5000) { s.cardHasCall() }
        shoot("$name-home")
        nothingIsCut("$look, the card with the caller \"$name\"", call, s.textsOnCard(), 3, scale)
        s.screen.tap(BarButton.MAPS)
        val stripCame = waitUntil(5000) { s.stripShows() }
        shoot("$name-strip")
        nothingIsCut("$look, the strip with the caller \"$name\"", call, s.textsOnStrip(), onStrip, scale)
        check("$look: the caller \"$name\" shows on the card and on the strip", cardCame != null && stripCame != null)
    }
    s.end()
}
