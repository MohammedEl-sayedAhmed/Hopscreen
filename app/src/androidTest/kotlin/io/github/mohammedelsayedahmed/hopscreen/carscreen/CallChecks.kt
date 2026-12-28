package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.carscreen.MadeUpCall.State
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import io.github.mohammedelsayedahmed.hopscreen.carui.CallButton
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import java.util.Locale
import kotlin.math.pow

/** A running call (#257): the strip over Android Auto, the card on Home, their buttons, and that the caller stays private. */
internal val callChecks = Section("call") {
    stripOverTheMap()
    buttonsOfACall()
    pressesForAnotherCall()
    onePictureEachSecond()
    withTheOtherBar()
    withTheSwitchOff()
    callerStaysPrivate()
}

private val MAMA_RUNS = MadeUpCall(State.ACTIVE, MadeUpCall.MAMA, seconds = 134)
private val MAMA_ENDED = MadeUpCall(State.ENDED, MadeUpCall.MAMA)

private fun hex(colour: Int) = "#%06X".format(colour and 0xFFFFFF)

private fun luminance(colour: Int): Double {
    fun linear(part: Int) = (part / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * linear(Color.red(colour)) + 0.7152 * linear(Color.green(colour)) + 0.0722 * linear(Color.blue(colour))
}

private fun contrast(a: Int, b: Int): Double {
    val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
    return (light + 0.05) / (dark + 0.05)
}

/** The lightest pixel in a rectangle: the middle of a white letter. */
private fun Bitmap.lightest(left: Int, top: Int, right: Int, bottom: Int): Int =
    (left until right).flatMap { x -> (top until bottom).map { y -> getPixel(x, y) } }.maxBy(::luminance)

private fun Bench.contrastOf(name: String, text: Int, ground: Int) {
    val ratio = contrast(text, ground)
    check("$name has 4.5 to 1", ratio >= 4.5, "%.2f, text %s on %s".format(Locale.US, ratio, hex(text), hex(ground)))
}

private fun Bench.stripOverTheMap() {
    val s = CallScreen(this, 1760, 720)
    val car = s.rig.car
    s.screen.startVideo()
    check("without a call, no strip shows", !s.stripShows())
    fun glass() = car.colour(s.glassX, s.middleY)
    val map = glass()
    s.session.calls(MAMA_RUNS)
    val drawn = waitUntil(8000) { glass() != map }
    // Hang up takes no press in its first second, so that the driver sees the strip before. The machine is slow, so the
    // limit is wide.
    check("a running call brings the strip over Android Auto", s.stripShows() && drawn != null && drawn < 3000, "drawn after $drawn ms")

    // The video below the strip changes from black to white, and the glass follows.
    s.screen.ground = Color.BLACK
    s.screen.paint()
    val dark = waitUntil(8000) { Color.red(glass()) in 4..24 }
    val overBlack = glass()
    s.screen.ground = Color.WHITE
    s.screen.paint()
    val light = waitUntil(8000) { Color.red(glass()) in 88..108 }
    check(
        "the video goes on below the strip, and the glass is see-through", dark != null && light != null,
        "the glass is ${hex(overBlack)} over black and ${hex(glass())} over white",
    )
    SystemClock.sleep(700)
    val white = car.bitmap()
    pictures.save("call-strip-over-white", white)
    fun lightest(left: Float, top: Float, right: Float, bottom: Float) = white.lightest(s.px(left), s.px(top), s.px(right), s.px(bottom))
    val place = s.place
    contrastOf("white on the glass over a pure white picture", lightest(place.x + 40, place.y + 24, place.x + 150, place.y + 80), white.getPixel(s.glassX, s.middleY))
    contrastOf(
        "white on Hang up", lightest(place.right - 180, place.y + 30, place.right - 40, place.y + 74),
        white.getPixel(s.px(place.right - 258), s.middleY),
    )
    s.screen.ground = null
    s.screen.paint()

    val left = s.px(place.x)
    val right = s.px(place.right)
    val top = s.px(place.y)
    val bottom = s.px(place.bottom)
    s.rig.touches.clear()
    val onStrip = listOf(
        s.glassX to s.middleY, left + 2 to top + 2, right - 3 to bottom - 3, left + 60 to s.middleY, right - 330 to s.middleY,
    )
    onStrip.forEach { (x, y) -> s.rig.tap(x, y) }
    check(
        "a touch on the strip never reaches Android Auto, also between the texts and in its corners",
        s.rig.touches.isEmpty() && s.keys.isEmpty(), "${s.rig.touches} keys=${s.keys}",
    )
    val beside = listOf(left - 8 to s.middleY, s.glassX to bottom + 8, s.glassX to top - 8)
    beside.forEach { (x, y) -> s.rig.tap(x, y) }
    check("a touch beside the strip reaches Android Auto", s.rig.touches.count { it.startsWith("0/") } == beside.size, s.rig.touches)

    s.session.calls(MAMA_ENDED)
    val gone = waitUntil(5000) { !s.stripShows() }
    check("the strip is gone within one second after the call ends", gone != null && gone < 1000, "$gone ms")
    stripComesAndGoes(s)

    s.session.calls(MAMA_RUNS)
    waitUntil(5000) { s.stripShows() }
    s.session.calls(MAMA_RUNS, MadeUpCall(State.RINGING, MadeUpCall.LONG, MadeUpCall.OTHER_NUMBER))
    check("the strip hides while another call rings", waitUntil(5000) { !s.stripShows() } != null)
    s.session.calls(MAMA_RUNS)
    check("and it comes back when that call no longer rings", waitUntil(5000) { s.stripShows() } != null)
    s.end()
}

private fun Bench.stripComesAndGoes(s: CallScreen) {
    val surfaces = s.screen.surfaces
    val windows = s.rig.windows()
    var came = 0
    repeat(50) {
        s.session.calls(MAMA_RUNS)
        if (waitUntil(5000) { s.stripShows() } != null) came++
        s.session.calls(MAMA_ENDED)
        waitUntil(5000) { !s.stripShows() }
    }
    check(
        "the video keeps its surface when the strip comes and goes 50 times",
        came == 50 && s.screen.surfaces == surfaces && s.screen.lostSurfaces == 0 && s.rig.windows() == windows,
        "came $came times, surfaces ${s.screen.surfaces} (lost ${s.screen.lostSurfaces}), windows ${s.rig.windows()}",
    )
}

private fun Bench.buttonsOfACall() {
    val s = CallScreen(this, 1760, 720)
    s.screen.startVideo()
    s.session.calls(MAMA_RUNS)
    waitUntil(5000) { s.stripShows() }
    SystemClock.sleep(1300)
    s.rig.touches.clear()
    s.tapHangUpOnStrip()
    s.tapHangUpOnStrip()
    SystemClock.sleep(400)
    check("Hang up on the strip sends key 6, and a double tap sends it once", s.keys == listOf(6), s.keys)

    s.screen.tap(BarButton.PHONE)
    check(
        "on the Phone page of our bar the strip hides, and the Phone button gets the call time",
        waitUntil(5000) { !s.stripShows() && s.rig.inFront.timedCall != null } != null,
    )
    s.screen.openHome()
    check("on Home the strip is gone, and the card has the call", !s.stripShows() && s.cardHasCall())
    SystemClock.sleep(1100)
    s.keys.clear()
    s.rig.tapOnCard(CallButton.HANG_UP)
    SystemClock.sleep(400)
    check("Hang up on the card sends key 6", s.keys == listOf(6), s.keys)

    // The other side ends the call, and a second call takes its place under the finger.
    SystemClock.sleep(1100)
    s.keys.clear()
    s.session.calls(MadeUpCall(State.ACTIVE, MadeUpCall.LONG, MadeUpCall.OTHER_NUMBER, seconds = 20))
    val came = waitUntil(5000) { s.caller() == MadeUpCall.LONG }
    s.rig.tapOnCard(CallButton.HANG_UP)
    SystemClock.sleep(300)
    val early = s.keys.toList()
    SystemClock.sleep(1000)
    s.rig.tapOnCard(CallButton.HANG_UP)
    SystemClock.sleep(400)
    check(
        "Hang up takes no press in the first second after another call came under it, and one after it",
        came != null && early.isEmpty() && s.keys == listOf(6), "in the first second $early, then ${s.keys}",
    )

    s.session.calls(MadeUpCall(State.RINGING, MadeUpCall.MAMA))
    SystemClock.sleep(1500)
    s.keys.clear()
    s.rig.tapOnCard(CallButton.ANSWER)
    SystemClock.sleep(1100)
    s.rig.tapOnCard(CallButton.DECLINE)
    SystemClock.sleep(400)
    check("Answer sends key 5 and Decline sends key 6", s.keys == listOf(5, 6), s.keys)
    check("no tap on a call button reaches Android Auto", s.rig.touches.isEmpty(), s.rig.touches)
    check("a call never changes the page in front", s.rig.inFront.onHome)

    val before = s.rig.car.pictures
    s.session.calls(MAMA_ENDED)
    val gone = waitUntil(5000) { !s.cardHasCall() && s.rig.car.pictures > before }
    // Wide, because the machine is slow. On a laptop, it is 55 ms.
    check("the card is gone soon after the call ends", gone != null && gone < 1000, "$gone ms")
    s.end()
}

/** Presses that were meant for something else. Each one could end the wrong call. */
private fun Bench.pressesForAnotherCall() {
    val s = CallScreen(this, 1760, 720)
    s.screen.startVideo()
    val second = MadeUpCall(State.ACTIVE, MadeUpCall.LONG, MadeUpCall.OTHER_NUMBER, seconds = 20)

    /** The last tap shows that the finger was on the button. */
    fun fingerStaysDown(where: String, x: Int, y: Int) {
        SystemClock.sleep(1300)
        s.keys.clear()
        s.rig.send(MotionEvent.ACTION_DOWN, finger(0, x, y))
        s.session.calls(second)
        val came = waitUntil(5000) { s.caller() == MadeUpCall.LONG }
        SystemClock.sleep(1500)
        s.rig.send(MotionEvent.ACTION_UP, finger(0, x, y))
        SystemClock.sleep(400)
        val lifted = s.keys.toList()
        s.rig.tap(x, y)
        SystemClock.sleep(400)
        check(
            "a finger that is down on Hang up of $where while another call comes under it sends nothing when it lifts",
            came != null && lifted.isEmpty() && s.keys == listOf(6), "after the lift $lifted, after a new tap ${s.keys}",
        )
    }

    /** Taps at once and again after the lock. */
    fun tapsAtOnce(name: String, came: Long?, tap: () -> Unit) {
        tap()
        SystemClock.sleep(300)
        val early = s.keys.toList()
        SystemClock.sleep(1000)
        tap()
        SystemClock.sleep(400)
        check(name, came != null && early.isEmpty() && s.keys == listOf(6), "after $came ms: in the first second $early, then ${s.keys}")
    }

    s.session.calls(MAMA_RUNS)
    waitUntil(5000) { s.stripShows() }
    s.hangUpOnStrip.let { (x, y) -> fingerStaysDown("the strip", x, y) }

    val hidden = MadeUpCall(State.ACTIVE, null, number = null, seconds = 20)
    s.session.calls(hidden, hidden)
    waitUntil(5000) { s.count() == 2 }
    SystemClock.sleep(1300)
    s.keys.clear()
    s.session.calls(hidden)
    val one = waitUntil(5000) { s.count() == 1 }
    tapsAtOnce("when one of two hidden callers ends the call, Hang up takes no press in the first second", one, s::tapHangUpOnStrip)

    SystemClock.sleep(1100)
    s.keys.clear()
    check(s.rig.display.openHome()) { "Home did not open" }
    val home = waitUntil(5000) { s.rig.homeShows() }
    tapsAtOnce("when the exit icon opens Home, Hang up takes no press in the first second", home) { s.rig.tapOnCard(CallButton.HANG_UP) }

    s.session.calls(MAMA_RUNS)
    waitUntil(5000) { s.caller() == MadeUpCall.MAMA }
    s.rig.onCard(CallButton.HANG_UP).let { (x, y) -> fingerStaysDown("the card", x, y) }
    s.end()
}

/** A page with a call time gives one picture each second, and a page without one gives none. The video stands still here. */
private fun Bench.onePictureEachSecond() {
    val s = CallScreen(this, 1760, 720)
    s.screen.startVideo()
    // The next minute gives a picture too. All of this fits into the one that starts here.
    phone.setClock()
    fun picturesIn(ms: Long): Int {
        SystemClock.sleep(1500)
        val before = s.rig.car.pictures
        SystemClock.sleep(ms)
        return s.rig.car.pictures - before
    }
    val none = picturesIn(4000)
    s.session.calls(MadeUpCall(State.RINGING, MadeUpCall.MAMA))
    val rings = picturesIn(4000)
    s.session.calls(MAMA_RUNS)
    val strip = picturesIn(5000)
    s.screen.tap(BarButton.PHONE)
    val button = picturesIn(5000)
    s.screen.tap(BarButton.HOME)
    val card = picturesIn(5000)
    s.screen.tap(BarButton.MAPS)
    s.session.calls(MAMA_ENDED)
    val after = picturesIn(4000)
    check("without a running call, no new picture comes", none == 0 && rings == 0 && after == 0, "no call $none, ringing $rings, after the call $after in 4 s")
    check(
        "a running call gives one picture each second", listOf(strip, button, card).all { it in 3..8 },
        "in 5 s: strip $strip, time on the Phone button $button, card on Home $card",
    )
    s.end()
}

private fun Bench.withTheOtherBar() {
    setting(AppSettings.KEY_AA_OWN_BAR, true)
    val s = CallScreen(this, 1760, 720)
    s.screen.startVideo()
    s.session.calls(MAMA_RUNS)
    check(
        "with Android Auto's own bar, the strip still shows and our bar stays away",
        waitUntil(5000) { s.stripShows() } != null && s.screen.bar?.visibility == View.GONE,
    )
    SystemClock.sleep(1200)
    pictures.save("call-own-bar-strip", s.rig.car.bitmap())
    s.end()
    setting(AppSettings.KEY_AA_OWN_BAR, null)
}

private fun Bench.withTheSwitchOff() {
    val rig = rig(on = false)
    val session = AaCarData.shared.start()
    rig.startVideo()
    session.calls(MAMA_RUNS)
    SystemClock.sleep(1500)
    check("with the switch \"New car screen\" off, nobody reads the calls", AaCarData.shared.calls.value.isEmpty() && rig.display.living == null)
    session.end()
    rig.end()
}

/**
 * Calls come through a whole session, with the app's most detailed log turned on, and the driver answers and hangs up.
 * The keys must reach the phone's side. After that, neither the system log nor a file of the app has the caller.
 */
private fun Bench.callerStaysPrivate() {
    setting("debug_verbose_logging", true)
    val rig = rig(true)
    rig.startVideo()
    val auto = FakePhone(this)
    auto.connect(rig)
    rig.openHome()
    val callers = listOf(MadeUpCall.LONG to MadeUpCall.NUMBER, MadeUpCall.LONG_ARABIC to MadeUpCall.OTHER_NUMBER)
    fun send(call: MadeUpCall) {
        auto.sendCalls(call)
        val shown = waitUntil(8000) { AaCarData.shared.calls.value.any { it.name == call.name && it.number == call.number } }
        check("a call comes through the session to the card", shown != null, call)
        // The buttons take no press in the first second.
        SystemClock.sleep(1500)
    }
    fun keysOf(button: CallButton): List<String> {
        val before = auto.keys().size
        rig.tapOnCard(button)
        waitUntil(5000) { auto.keys().size >= before + 2 }
        return auto.keys().drop(before)
    }
    val sent = mutableListOf<String>()
    for ((name, number) in callers) {
        send(MadeUpCall(State.RINGING, name, number))
        sent += keysOf(CallButton.ANSWER)
        send(MadeUpCall(State.ACTIVE, name, number, seconds = 2))
        sent += keysOf(CallButton.HANG_UP)
        auto.sendCalls(MadeUpCall(State.ENDED, name, number))
        waitUntil(5000) { AaCarData.shared.calls.value.isEmpty() }
    }
    val once = listOf("5 down", "5 up", "6 down", "6 up")
    check("Answer and Hang up go through the session to Android Auto", sent == once + once, sent)
    auto.end()
    rig.end()

    // The start of a name is enough. The lines of the app can be cut.
    val asSent = callers.map { (name, number) -> listOf(Secret("the name", name.take(12)), Secret("the number", number.drop(4))) }
    for ((caller, parts) in callers zip asSent) {
        searchKnows("a caller", parts, MadeUpCall.status(MadeUpCall(State.RINGING, caller.first, caller.second)))
    }
    val secrets = asSent.flatten() + callers.map { (_, number) -> Secret("the number without spaces", number.drop(4).replace(" ", "")) }
    // The state of a call is not private: the app writes it into its own log.
    staysPrivate("the caller", secrets, written = "call status: INCOMING")
}
