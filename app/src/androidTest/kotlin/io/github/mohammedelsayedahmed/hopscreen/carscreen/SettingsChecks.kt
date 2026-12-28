package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import android.view.View
import androidx.compose.ui.graphics.toArgb
import io.github.mohammedelsayedahmed.hopscreen.aa.AaReconnectBus
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.carscreen.MadeUpCall.State
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import io.github.mohammedelsayedahmed.hopscreen.carui.CarColors
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeLayout
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarLook
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.UiSize
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import kotlin.concurrent.thread

/** Settings (#263): the way in and out over the running video, both choices, the look on both sides, and its pictures. */
internal val settingsChecks = Section("settings") {
    freshSettings()
    for ((width, height) in SCREENS) for (language in listOf(ENGLISH, ARABIC)) {
        phone.setLanguage(language)
        settingsPage(Look(width, height, language, night = false))
        // The other sizes have the same colours.
        if (width == 1760) settingsPage(Look(width, height, language, night = true))
    }
    phone.setLanguage(ENGLISH)
    opensAndCloses()
    choices()
    lookOnBothSides()
    callOnSettings()
    noCardWithoutOurBar()
    freshSettings()
}

private enum class SettingsRow(val middle: Float) { SIZE(190f), LOOK(530f) }

/** Nothing chosen yet. A tap on the page writes the settings without the bench, so the next section needs this too. */
private fun Bench.freshSettings() {
    for (key in listOf(AppSettings.KEY_UI_SIZE, AppSettings.KEY_CAR_LOOK, "video_dpi_auto", "video_dpi_manual")) setting(key, null)
}

/** The middle of the choice [at] of a row, counted from the start of the text's direction. In units, as in the build sheet. */
private fun CarRig.middleOf(at: Int): Float {
    val card = HomeLayout.androidAuto(units)
    val fromInside = 48 + 8 + (2.5f - at) * units.pick(208, 164)
    return if (window!!.layer.layoutDirection == View.LAYOUT_DIRECTION_RTL) card.x + fromInside else card.right - fromInside
}

private fun CarRig.choose(row: SettingsRow, at: Int) = tapUnits(middleOf(at), row.middle)

/** The choices of a row that look selected in the car's picture. */
private fun CarRig.chosen(row: SettingsRow): List<Int> {
    val ink = CarColors.of(NightMode.night.value).ink.toArgb()
    // Above the text of the button.
    return (0..2).filter { near(colourAt(middleOf(it), row.middle - 44), ink) }
}

/** True when the car's picture has the one large card of Settings, also where Home has the ground between its cards. */
private fun CarRig.settingsShows(night: Boolean? = NightMode.night.value): Boolean {
    val clock = home.clock
    return door.settings && near(colourAt(clock.x + clock.width / 2, clock.bottom + 10), CarColors.of(night).card.toArgb())
}

private fun BarRig.openSettings() {
    openHome()
    rig.tapMiddle(rig.home.settings)
    checkNotNull(waitUntil { rig.settingsShows() }) { "Settings does not show" }
}

private fun Bench.settingsPage(look: Look) {
    val screen = BarRig(this, look.width, look.height)
    val rig = screen.rig
    nightLook(look.night)
    phone.setClock()
    screen.startVideo()
    screen.openHome()
    pictures.save("settings-${look.name}-home", rig.car.still())
    screen.openSettings()
    pictures.save("settings-${look.name}", rig.car.still())
    check(
        "$look: Settings shows Small and Auto, at their places", rig.chosen(SettingsRow.SIZE) == listOf(0) && rig.chosen(SettingsRow.LOOK) == listOf(0),
        "size ${rig.chosen(SettingsRow.SIZE)}, look ${rig.chosen(SettingsRow.LOOK)}",
    )
    check("$look: Home is the selected button", rig.inFront.chosen == BarButton.HOME && rig.inFront.timeShows)
    rig.end()
}

/** The driver opens and leaves the page 20 times, and Android Auto draws all the time. */
private fun Bench.opensAndCloses() {
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
    screen.openSettings()
    check("before Android Auto runs, Settings opens too", rig.settingsShows())
    screen.startVideo()
    check("a new session comes to the front", !rig.inFront.onHome && !rig.door.open)
    val window = rig.window
    var goesOn = true
    var drawn = 0
    val video = thread(name = "moving map") {
        while (goesOn) {
            screen.paint(listOf(400 + drawn++ % 200 to 300))
            SystemClock.sleep(33)
        }
    }
    rig.touches.clear()
    var opened = 0
    var left = 0
    var behind = 0
    repeat(20) { i ->
        screen.openSettings()
        opened++
        val before = drawn
        SystemClock.sleep(200)
        if (drawn > before) behind++
        // Each way out in turn.
        val button = listOf(BarButton.HOME, BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)[i % 4]
        screen.tap(button)
        val out = waitUntil(5000) { if (button == BarButton.HOME) rig.homeShows() else !rig.door.open && !rig.settingsShows() && !rig.homeShows() }
        if (out != null) left++
    }
    goesOn = false
    video.join()
    check("Settings opens and closes 20 times", opened == 20 && left == 20, "opened $opened, left $left")
    check(
        "the video goes on below it, with the same surface in the same window",
        behind == 20 && screen.surfaces == 1 && screen.lostSurfaces == 0 && rig.window === window,
        "went on $behind times, surfaces ${screen.surfaces} (lost ${screen.lostSurfaces})",
    )
    check("no tap on Settings or the bar reaches Android Auto", rig.touches.isEmpty(), rig.touches)
    rig.end()
}

/** Each choice changes its setting, and a change of the phone app shows on the page. */
private fun Bench.choices() {
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    screen.startVideo()
    screen.openSettings()
    var restarts = 0
    AaReconnectBus.onVideoSettingsChanged = { restarts++ }
    val sizes = listOf(1, 2, 0).map { at ->
        rig.choose(SettingsRow.SIZE, at)
        waitUntil(5000) { rig.chosen(SettingsRow.SIZE) == listOf(at) } != null && AppSettings.uiSize(app) == UiSize.entries[at]
    }
    check("each size changes the setting and looks selected", sizes.all { it }, sizes)
    val looks = listOf(1, 2, 0).map { at ->
        rig.choose(SettingsRow.LOOK, at)
        waitUntil(5000) { rig.chosen(SettingsRow.LOOK) == listOf(at) } != null && AppSettings.carLook(app) == CarLook.entries[at]
    }
    check("each look changes the setting and looks selected", looks.all { it }, looks)
    SystemClock.sleep(1000)
    AaReconnectBus.onVideoSettingsChanged = null
    check("no choice restarts the session", restarts == 0 && screen.surfaces == 1 && screen.lostSurfaces == 0 && rig.settingsShows(), "restarts $restarts")

    rig.onMain {
        AppSettings.setUiSize(app, UiSize.LARGE)
        NightMode.choose(app, CarLook.DAY)
    }
    val seen = waitUntil(5000) { rig.chosen(SettingsRow.SIZE) == listOf(2) && rig.chosen(SettingsRow.LOOK) == listOf(1) }
    check("a change on the phone shows on the open page", seen != null, "after $seen ms")
    pictures.save("settings-large-and-day", rig.car.still())
    rig.onMain { AppSettings.useDpiNumber(app, densityNow = 200) }
    check("with a number from the phone, no size looks selected", waitUntil(5000) { rig.chosen(SettingsRow.SIZE).isEmpty() } != null)
    rig.end()
    freshSettings()
}

/** A tap changes our pages and Android Auto. The session looks by itself only every 5 s, so a message before that is the tap's own. */
private fun Bench.lookOnBothSides() {
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    screen.startVideo()
    val auto = FakePhone(this)
    auto.connect(rig)
    auto.askForNight()
    SystemClock.sleep(1000)
    check("without a choice and a location, Android Auto gets no message", auto.nights().isEmpty(), auto.nights())
    screen.openSettings()
    for ((at, night) in listOf(1 to false, 2 to true, 1 to false)) {
        val before = auto.nights().size
        rig.choose(SettingsRow.LOOK, at)
        val told = waitUntil(8000) { auto.nights().size > before }
        val ours = waitUntil(8000) { rig.settingsShows(night) }
        val name = if (night) "Night" else "Day"
        check("$name changes our page", ours != null, "after $ours ms more")
        check("$name reaches Android Auto at once", told != null && told < 2500 && auto.nights().last() == night, "after $told ms, ${auto.nights()}")
    }
    screen.tap(BarButton.HOME)
    check("Home has the look too", waitUntil(5000) { rig.homeShows(night = false) } != null)
    check("the session goes on", auto.session.isConnectionActive)
    auto.end()
    rig.end()
    freshSettings()
}

private fun Bench.callOnSettings() {
    for ((width, height) in listOf(1760 to 720, 1024 to 600)) {
        val s = CallScreen(this, width, height)
        s.screen.startVideo()
        s.screen.openSettings()
        s.session.calls(MadeUpCall(State.ACTIVE, MadeUpCall.MAMA, seconds = 134))
        val timed = waitUntil(5000) { s.rig.inFront.timedCall != null }
        SystemClock.sleep(1000)
        pictures.save("settings-call", s.rig.car.bitmap())
        check("$width x $height: during a call, the Phone button shows its time and no strip comes", timed != null && !s.stripShows() && s.rig.settingsShows())
        s.screen.tap(BarButton.HOME)
        check("$width x $height: Home has the call card", waitUntil(5000) { s.rig.homeShows() } != null && s.cardHasCall() && s.rig.inFront.timedCall == null)
        s.end()
    }
}

private fun Bench.noCardWithoutOurBar() {
    setting(AppSettings.KEY_AA_OWN_BAR, true)
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    fun cardIsGone(): Boolean {
        val card = rig.home.settings
        return near(rig.colourAt(card.x + 30, card.y + 70), CarColors.of(NightMode.night.value).ground.toArgb())
    }
    rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
    check("with Android Auto's own bar, Home has no Settings card before Android Auto runs", waitUntil(5000) { cardIsGone() } != null)
    screen.startVideo()
    rig.openHome()
    rig.tapMiddle(rig.home.settings)
    SystemClock.sleep(700)
    pictures.save("settings-own-bar-home", rig.car.still())
    check("and none over Android Auto. A tap there does nothing", cardIsGone() && rig.homeShows() && !rig.door.settings)
    rig.end()
    setting(AppSettings.KEY_AA_OWN_BAR, null)
}
