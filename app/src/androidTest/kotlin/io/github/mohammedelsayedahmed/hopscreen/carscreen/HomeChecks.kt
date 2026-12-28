package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.content.Intent
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Button
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaPage
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.carui.Place
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/** Home (#250): its pages, the way in and out of Android Auto, its music buttons, the clock, and day and night. */
internal val homeChecks = Section("home") {
    inEachLook { homePages(it) }
    exitIcon()
    firstOpening()
    exitIconWithoutHome()
    testButtons()
    musicKeys()
    nextMinute()
    nightWithAndroidAuto()
    dayWithTheNextMinute()
}

/** The start guide in each state, and Home over Android Auto while nothing plays. */
private fun Bench.homePages(look: Look) {
    val screen = BarRig(this, look.width, look.height)
    val rig = screen.rig
    nightLook(look.night)
    phone.setClock()
    val still = listOf(CarScreen.WAITING, CarScreen.NOT_RESPONDING, CarScreen.CLOSED).associateWith { state ->
        rig.car.after { rig.display.showStatus(state) }.also { pictures.save("home-${look.name}-${name(state)}", it) }
    }
    check("$look: Home shows before Android Auto runs", rig.homeShows() && rig.inFront.onHome)
    rig.display.showStatus(CarScreen.STARTING)
    SystemClock.sleep(900)
    // Its line moves, so this picture never stands still.
    val starting = rig.car.bitmap()
    pictures.save("home-${look.name}-${name(CarScreen.STARTING)}", starting)
    val all = still.values + starting
    val changes = all.zipWithNext().map { (a, b) -> changedBox(a, b) }
    check("$look: the start guide changes with the state, and nothing else does", changes.all { it != null && rig.home.music.holds(it, rig) }, changes)

    screen.startVideo()
    check("$look: Android Auto comes to the front", !rig.homeShows() && !rig.inFront.onHome)
    screen.openHome()
    pictures.save("home-${look.name}-nothing-plays", rig.car.still())
    rig.end()
}

private fun name(state: CarScreen) = state.name.lowercase().replace('_', '-')

/** True when [box], in pixels, is inside this place. One pixel more at each side is only rounding. */
private fun Place.holds(box: Rect, rig: CarRig): Boolean {
    val scale = rig.units.scale
    return box.left >= x * scale - 1 && box.top >= y * scale - 1 && box.right <= right * scale + 1 && box.bottom <= bottom * scale + 1
}

/** The driver taps Android Auto's exit icon: Home opens over the running video, and All apps closes it again. */
private fun Bench.exitIcon() {
    val rig = rig(true)
    rig.display.showStatus(CarScreen.STARTING)
    rig.startVideo()
    val window = rig.window
    val auto = FakePhone(this)
    auto.connect(rig)

    auto.leaveScreen()
    SystemClock.sleep(1000)
    check("the request at the start of a session does not open Home", !rig.inFront.onHome && auto.session.isConnectionActive)
    auto.sendVideo()
    auto.leaveScreen(phoneScreenOff = true)
    SystemClock.sleep(1000)
    check("the phone's screen goes off: Home stays closed", !rig.inFront.onHome && auto.session.isConnectionActive)

    val answers = auto.screenAnswers().size
    auto.leaveScreen()
    val opened = waitUntil { rig.homeShows() }
    check("the exit icon opens Home", opened != null, "after $opened ms")
    waitUntil(5000) { auto.screenAnswers().size > answers }
    val answer = auto.screenAnswers().drop(answers)
    check("the session goes on, and Android Auto keeps its screen", auto.session.isConnectionActive && answer == listOf(1L), "answers=$answer")
    val before = rig.drawn
    SystemClock.sleep(3000)
    check("the video goes on below Home", rig.drawn - before > 10, "${rig.drawn - before} pictures in 3 s")

    rig.touches.clear()
    rig.tapAllApps()
    val back = rig.waitForVideo()
    val closed = back != null && !rig.inFront.onHome
    check("All apps brings Android Auto back, and its touch stays with us", closed && rig.touches.isEmpty(), "after $back ms, map=${rig.touches}")
    val wanted = listOf("${AaPage.APPS.keycode} down", "${AaPage.APPS.keycode} up")
    waitUntil(5000) { auto.keys().size >= 2 }
    check("All apps asks Android Auto for its list of apps", auto.keys() == wanted, auto.keys())
    val again = List(3) {
        auto.leaveScreen()
        val home = waitUntil { rig.homeShows() }
        rig.tapAllApps()
        home to rig.waitForVideo()
    }
    check("three more times", again.all { it.first != null && it.second != null }, again)
    check(
        "one video surface, never lost, in the same window", rig.surfaces == 1 && rig.lostSurfaces == 0 && rig.window === window,
        "surfaces=${rig.surfaces} lost=${rig.lostSurfaces}",
    )
    check("the app never took the screen from Android Auto", 2L !in auto.screenAnswers(), auto.screenAnswers())

    rig.openHome()
    val old = rig.changeCar(1760, 720)
    waitUntil { rig.car.pictures > 0 }
    check("a new encoder surface keeps Home open", waitUntil(5000) { rig.homeShows() } != null && rig.lostSurfaces == 0)
    old.close()
    rig.car.after { rig.display.showStatus(CarScreen.CLOSED) }
    val keys = auto.keys().size
    rig.tapAllApps()
    SystemClock.sleep(500)
    check("All apps does nothing without Android Auto", rig.homeShows() && rig.inFront.onHome && auto.keys().size == keys)
    rig.startVideo()
    check("a new session comes to the front", !rig.inFront.onHome && !rig.homeShows())
    auto.end()
    rig.end()
}

/** As after a reconnect: Android Auto shows at once, and the driver never saw Home on this car screen. */
private fun Bench.firstOpening() {
    val rig = rig(true)
    // Every picture from the start counts, because Home would cover the video only for a moment.
    rig.car.watch = { rig.homeShows() }
    rig.startVideo()
    val drew = waitUntil { rig.homeDrew }
    val before = rig.car.pictures
    waitUntil { rig.car.pictures > before + 10 }
    val covered = rig.car.watched
    check("Home does not cover the video while it draws for the first time", drew != null && covered == 0, "Home shows in $covered of ${rig.car.pictures} pictures")
    rig.openHome()
    check("Home opens for the first time, and the same search finds it", waitUntil(5000) { rig.car.watched > covered } != null)
    rig.car.watch = null
    rig.end()
}

private fun Bench.exitIconWithoutHome() {
    val rig = rig(false)
    rig.startVideo()
    val auto = FakePhone(this)
    auto.connect(rig, newScreen = false)
    auto.sendVideo()
    auto.leaveScreen()
    check("switch off: the exit icon ends the session, as before", waitUntil(5000) { AaSessionProbe.active !== auto.session } != null)
    auto.end()
    rig.end()
}

private fun Bench.testButtons() {
    setting(AppSettings.KEY_AA_TEST_BUTTONS, true)
    val rig = rig(true)
    rig.startVideo()
    val auto = FakePhone(this)
    auto.connect(rig)
    val middle = IntArray(2)
    rig.onMain {
        val button = checkNotNull(find(rig.window!!.videoView!!) { it is Button }) { "no test button" }
        button.getLocationInWindow(middle)
        middle[0] += button.width / 2
        middle[1] += button.height / 2
    }
    rig.touches.clear()
    rig.tap(middle[0], middle[1])
    waitUntil(5000) { auto.keys().size >= 2 }
    check("a test button sends its key, down and up", auto.keys().map { it.substringAfter(' ') } == listOf("down", "up") && rig.touches.isEmpty(), auto.keys())
    rig.openHome()
    rig.tap(middle[0], middle[1])
    SystemClock.sleep(700)
    check("Home covers the test buttons", auto.keys().size == 2, auto.keys())
    auto.end()
    rig.end()
    setting(AppSettings.KEY_AA_TEST_BUTTONS, null)
}

/** The three rows of music buttons on 1760 x 720. Android must hand each key to the app that plays, as with a headset. */
private fun Bench.musicKeys() {
    phone.openApp()
    val player = Player(this)
    try {
        val screen = BarRig(this, 1760, 720)
        val rig = screen.rig
        rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
        fun row(name: String, middle: Float, y: Float, step: Float) {
            player.keys.clear()
            for (x in listOf(middle - step, middle, middle + step)) {
                val before = player.keys.size
                rig.tapUnits(x, y)
                waitUntil(3000) { player.keys.size >= before + 2 }
            }
            val wanted = listOf(KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT).flatMap { listOf("$it down", "$it up") }
            check("the music buttons $name send previous, play or pause, and next", player.keys == wanted, player.keys)
        }
        row("beside the start guide", 1195f, 550f, 192f)
        screen.startVideo()
        screen.openHome()
        rig.car.still()
        row("while nothing plays", 490f, 440f, 198f)
        val session = AaCarData.shared.start()
        session.play(MadeUpSong.ENGLISH)
        waitUntil { AaCarData.shared.song.value?.cover != null }
        SystemClock.sleep(1500)
        row("under a song", 490f, 578f, 192f)
        session.end()
        rig.end()
    } finally {
        player.end()
    }
}

/** A music app that plays silence and writes down the keys that it gets. */
private class Player(bench: Bench) {
    val keys = CopyOnWriteArrayList<String>()
    @Volatile private var playing = true
    private val session = MediaSession(bench.app, "made-up music app")
    private val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(
            AudioFormat.Builder().setSampleRate(44_100).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
        ).build()
    private val silence = Thread { ShortArray(4410).let { while (playing) track.write(it, 0, it.size) } }

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(intent: Intent): Boolean {
                @Suppress("DEPRECATION") val event = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                keys += "${event.keyCode} ${if (event.action == KeyEvent.ACTION_DOWN) "down" else "up"}"
                return true
            }
        }, bench.carThread)
        session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE).setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        session.isActive = true
        track.play()
        silence.start()
        SystemClock.sleep(1500)
    }

    fun end() {
        playing = false
        silence.join(3000)
        track.release()
        session.release()
    }
}

/** Nobody touches anything, and the clock of Home still changes with the minute. */
private fun Bench.nextMinute() {
    val rig = rig(true)
    rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
    phone.setClock(Phone.FULL_MINUTE - 15_000)
    val before = rig.car.still()
    val stillBefore = System.currentTimeMillis() < Phone.FULL_MINUTE
    val seen = rig.car.pictures
    waitUntil(40_000) { rig.car.pictures > seen }
    val late = System.currentTimeMillis() - Phone.FULL_MINUTE
    val after = rig.car.still()
    val changed = changedBox(before, after)
    check(
        "the clock changes with the next minute, and nothing else does",
        stillBefore && late in 0..10_000 && changed != null && rig.home.clock.holds(changed, rig), "$late ms after the full minute, in $changed",
    )
    rig.end()
}

/** Android Auto and Home get the same answer about the night. The app's session asks for it every 5 s. */
private fun Bench.nightWithAndroidAuto() {
    phone.openApp()
    phone.setClock()
    phone.moveTo(day = true)
    val rig = rig(true)
    rig.display.showStatus(CarScreen.WAITING)
    check("by day, Home is light", waitUntil(5000) { rig.homeShows(night = false) } != null)
    val auto = FakePhone(this)
    auto.connect(rig)
    auto.askForNight()
    waitUntil(5000) { auto.nights().isNotEmpty() }
    check("by day, Android Auto gets day", auto.nights() == listOf(false), auto.nights())
    phone.moveTo(day = false)
    var home: Long? = null
    var androidAuto: Long? = null
    val start = SystemClock.uptimeMillis()
    waitUntil(40_000) {
        val now = SystemClock.uptimeMillis() - start
        if (home == null && rig.homeShows(night = true)) home = now
        if (androidAuto == null && auto.nights().lastOrNull() == true) androidAuto = now
        home != null && androidAuto != null
    }
    val apart = home?.let { h -> androidAuto?.let { abs(h - it) } }
    check("Home and Android Auto change to night together", apart != null && apart < 5000, "Home after $home ms, Android Auto after $androidAuto ms")
    auto.end()
    rig.end()
}

/** Without a session, Home asks by itself with each minute. */
private fun Bench.dayWithTheNextMinute() {
    val rig = rig(true)
    rig.display.showStatus(CarScreen.WAITING)
    check("by night, Home is dark", waitUntil(5000) { rig.homeShows(night = true) } != null)
    phone.setClock(Phone.FULL_MINUTE - 10_000)
    phone.moveTo(day = true)
    check("without Android Auto, Home follows the day with the next minute", waitUntil(40_000) { rig.homeShows(night = false) } != null)
    rig.end()
}
