package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaKeys
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/** The bar beside Android Auto (#253): what it hides, where touches go, what each button does, and its pictures. */
internal val barChecks = Section("bar") {
    // The unit tests prove the numbers of every size (AaBesideBarTest).
    for ((width, height) in SCREENS) nothingOfTheOtherBarShows(width, height, "small")
    nothingOfTheOtherBarShows(1760, 720, "large")
    nothingOfTheOtherBarShows(1024, 600, "medium")
    setting(AppSettings.KEY_UI_SIZE, null)
    buttons()
    keysOfTheButtons()
    coverOnMusic()
    otherBar()
    rates()
    inEachLook { barOnEachPage(it) }
}

private fun Bitmap.count(what: (Int) -> Boolean): Int {
    val all = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    return all.count(what)
}

private fun isBlack(c: Int) = Color.red(c) < 6 && Color.green(c) < 6 && Color.blue(c) < 6
private fun isPink(c: Int) = Color.red(c) > 200 && Color.green(c) < 60 && Color.blue(c) > 200
private fun isRed(c: Int) = Color.red(c) > 200 && Color.green(c) < 60 && Color.blue(c) < 60
private fun isGreen(c: Int) = Color.red(c) < 60 && Color.green(c) > 200 && Color.blue(c) < 60
private fun isBlue(c: Int) = Color.red(c) < 60 && Color.green(c) < 60 && Color.blue(c) > 200
private fun isOrange(c: Int) = Color.red(c) > 200 && Color.green(c) in 90..170 && Color.blue(c) < 60
private fun isWhite(c: Int) = Color.red(c) > 235 && Color.green(c) > 235 && Color.blue(c) > 235

private fun Bench.nothingOfTheOtherBarShows(width: Int, height: Int, size: String) {
    setting(AppSettings.KEY_UI_SIZE, size)
    val screen = BarRig(this, width, height)
    screen.startVideo()
    val name = "$width x $height $size"
    val picture = screen.rig.car.still()
    pictures.save("bar-size-$size", picture)
    val area = checkNotNull(screen.config.area) { "no area" }
    val seen = area.visible
    val black = picture.count(::isBlack)
    val pink = picture.count(::isPink)
    check(
        "$name: nothing of Android Auto's own bar and of the margins shows", black == 0 && pink == 0,
        "$black black and $pink pink pixels, its bar is ${area.ownBar} px, density ${area.density}",
    )
    val y = height / 3
    val x = width / 2
    val edges = listOf(
        isRed(picture.getPixel(seen.left, y)), !isRed(picture.getPixel(seen.left - 1, y)),
        isGreen(picture.getPixel(seen.right - 1, y)), !isGreen(picture.getPixel(seen.right, y)),
        isBlue(picture.getPixel(x, seen.top)), !isBlue(picture.getPixel(x, seen.top - 1)),
        isOrange(picture.getPixel(x, seen.bottom - 1)), !isOrange(picture.getPixel(x, seen.bottom)),
    )
    check("$name: the map shows from its first pixel to its last one", edges.all { it }, "$seen $edges")
    touches(screen, name)
    screen.rig.end()
}

/** A touch must reach the point of Android Auto that shows under the finger: Android Auto then draws a mark there. */
private fun Bench.touches(screen: BarRig, name: String) {
    val rig = screen.rig
    val area = screen.config.area!!
    val seen = area.visible
    rig.touches.clear()
    for (x in listOf(seen.left, seen.right - 1)) for (y in listOf(seen.top, seen.bottom - 1)) rig.tap(x, y)
    val corners = downs(rig)
    val lastX = seen.width - 1 + area.ownBar
    val lastY = seen.height - 1
    val wanted = listOf(area.ownBar to 0, area.ownBar to lastY, lastX to 0, lastX to lastY)
    check("$name: the four corners of the picture reach Android Auto", corners == wanted, "got $corners, wanted $wanted")

    // Inside the round corners, where the picture shows.
    val inset = seen.height / 34
    val points = listOf(seen.left + inset, seen.right - 1 - inset).flatMap { x -> listOf(x to seen.top + inset, x to seen.bottom - 1 - inset) } +
        ((seen.left + seen.right) / 2 to (seen.top + seen.bottom) / 2)
    rig.touches.clear()
    points.forEach { (x, y) -> rig.tap(x, y) }
    val marks = downs(rig)
    val picture = rig.car.after { screen.paint(marks) }
    val hit = points.map { (x, y) -> isWhite(picture.getPixel(x, y)) }
    check("$name: a touch reaches what shows under the finger", marks.size == points.size && hit.all { it }, "$points gave $marks, marks there: $hit")

    rig.touches.clear()
    val beside = listOf(
        seen.left - 1 to rig.car.height / 2, seen.right to rig.car.height / 2,
        rig.car.width / 2 to seen.top - 1, rig.car.width / 2 to seen.bottom, 60 to 5,
    )
    beside.forEach { (x, y) -> rig.tap(x, y) }
    check("$name: a touch beside the picture does not reach Android Auto", rig.touches.isEmpty(), rig.touches)
}

/** The points where a finger went down, as Android Auto got them. */
private fun downs(rig: CarRig) = rig.touches.filter { it.startsWith("0/") }.map { touch ->
    touch.substringAfter(':').substringBefore(' ').split(",").let { (x, y) -> x.toInt() to y.toInt() }
}

private fun Bench.buttons() {
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
    BarButton.entries.forEach(screen::tap)
    SystemClock.sleep(300)
    check("before Android Auto, no button asks for a page", screen.asked.isEmpty(), screen.asked)

    screen.startVideo()
    rig.touches.clear()
    for (button in listOf(BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)) {
        rig.car.after { screen.tap(BarButton.HOME) }
        val opened = rig.inFront.onHome
        val back = rig.car.after { screen.tap(button) }
        val surface = Color.red(back.getPixel(34, screen.middle(button)))
        check("${button.log}: Home was open, and Android Auto is in front again", opened && !rig.inFront.onHome && isRed(back.getPixel(141, 240)), "home=$opened")
        check("${button.log}: the button looks selected", surface > 200, "red=$surface in the night look")
    }
    screen.tap(BarButton.VOICE)
    waitUntil(3000) { screen.asked.size == 4 }
    check("each button asks for its own page", screen.asked == listOf("maps", "music", "phone", "assistant"), screen.asked)
    check("no tap on the bar reaches Android Auto", rig.touches.isEmpty(), rig.touches)
    reaction(screen)
    rig.end()
}

/** The same buttons with a whole session: Android Auto gets the key of each page, and the one of the wheel's voice button. */
private fun Bench.keysOfTheButtons() {
    val screen = BarRig(this, 1760, 720, session = true)
    screen.startVideo()
    val auto = FakePhone(this)
    auto.connect(screen.rig)
    val pages = listOf(BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)
    for (button in pages + BarButton.VOICE) {
        val before = auto.keys().size
        screen.tap(button)
        waitUntil(5000) { auto.keys().size >= before + 2 }
    }
    val wanted = (pages.map { it.page!!.keycode } + AaKeys.KEYCODE_SEARCH).flatMap { listOf("$it down", "$it up") }
    check("Android Auto gets the keys of Maps, Music, Phone and voice", auto.keys() == wanted, auto.keys())
    auto.end()
    screen.rig.end()
}

/** The time from a finger on Home to the first picture with the pressed button, and from its end to the picture of Home. */
private fun Bench.reaction(screen: BarRig) {
    val rig = screen.rig
    val shows = mutableListOf<Long>()
    val opens = mutableListOf<Long>()
    val home = finger(0, BarRig.MIDDLE_X, screen.middle(BarButton.HOME))
    fun timed(action: Int): Long {
        rig.car.still()
        val before = rig.car.pictures
        val start = SystemClock.uptimeMillis()
        rig.display.touch(action, listOf(home))
        waitUntil { rig.car.pictures > before }
        return SystemClock.uptimeMillis() - start
    }
    repeat(5) {
        shows += timed(MotionEvent.ACTION_DOWN)
        opens += timed(MotionEvent.ACTION_UP)
        rig.car.after { screen.tap(BarButton.MAPS) }
    }
    say("INFO a press shows after $shows ms, and Home after $opens ms")
    // Wide, because an emulator is slow.
    check("a press shows soon", shows.sorted()[2] < 1500, "$shows ms")
}

/** The bar reads the song only while it can show its cover. */
private fun Bench.coverOnMusic() {
    val screen = BarRig(this, 1760, 720)
    val session = AaCarData.shared.start()
    screen.rig.car.after { screen.rig.display.showStatus(CarScreen.WAITING) }
    session.play(MadeUpSong.ENGLISH)
    SystemClock.sleep(1500)
    check("on the start guide, nobody reads the song", AaCarData.shared.song.value == null, AaCarData.shared.song.value ?: "none")
    screen.startVideo()
    // A point of the cover's plum ground.
    val y = screen.middle(BarButton.MUSIC) - 26
    fun cover() = screen.rig.car.bitmap().getPixel(34, y).let { Color.red(it) in 70..120 && Color.blue(it) in 80..135 && Color.green(it) < 65 }
    check("over Android Auto, Music shows the cover", waitUntil(8000, ::cover) != null)
    session.play(MadeUpSong.ENGLISH.copy(playing = false))
    check("a paused song shows the note again", waitUntil(8000) { !cover() } != null)
    session.end()
    screen.rig.end()
}

/** The switch "Show Android Auto's own bar". */
private fun Bench.otherBar() {
    setting(AppSettings.KEY_AA_OWN_BAR, true)
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    pictures.save("own-bar-guide", rig.car.after { rig.display.showStatus(CarScreen.WAITING) })
    val session = AaCarData.shared.start()
    session.play(MadeUpSong.ENGLISH)
    screen.startVideo()
    pictures.save("own-bar-android-auto", rig.car.still())
    check(
        "with Android Auto's own bar, ours is gone and nothing makes room for it",
        screen.config.area == null && screen.bar?.visibility == View.GONE, "area=${screen.config.area}",
    )
    check("a hidden bar reads no song", AaCarData.shared.song.value == null, AaCarData.shared.song.value ?: "none")
    rig.touches.clear()
    rig.tap(60, 300)
    check("a touch at the left edge reaches Android Auto", downs(rig) == listOf(60 to 300), rig.touches)
    check("the exit icon still opens Home", rig.display.openHome())
    waitUntil(5000) { rig.inFront.onHome }
    SystemClock.sleep(900)
    pictures.save("own-bar-home", rig.car.bitmap())
    check("Home is open, and our bar stays away", rig.inFront.onHome && screen.bar?.visibility == View.GONE)
    session.end()
    rig.end()
    setting(AppSettings.KEY_AA_OWN_BAR, null)
}

private fun Bench.barOnEachPage(look: Look) {
    val screen = BarRig(this, look.width, look.height)
    val rig = screen.rig
    nightLook(look.night)
    phone.setClock()
    val session = AaCarData.shared.start()
    screen.startVideo()
    session.play(MadeUpSong.ENGLISH)
    for (button in listOf(BarButton.MAPS, BarButton.MUSIC, BarButton.PHONE)) {
        // A paused song, so that one picture shows the note in place of the cover.
        if (button == BarButton.PHONE) session.play(MadeUpSong.ENGLISH.copy(playing = false))
        screen.tap(button)
        SystemClock.sleep(900)
        pictures.save("bar-${look.name}-${button.log}", rig.car.still())
    }
    val bar = checkNotNull(screen.bar) { "no bar" }
    val left = IntArray(2).also(bar::getLocationInWindow)[0]
    check(
        "$look: the bar is at the left", left == 0 && bar.visibility == View.VISIBLE && bar.width == Math.round(look.height / 6f),
        "x=$left width=${bar.width}",
    )
    session.end()
    rig.end()
}

/** Wide, because the speed of a shared machine changes from second to second. */
private const val LEAST_PART = 0.7

/** The bar and the frame lie over the video. The car must get as many pictures as with Android Auto's own bar. */
private fun Bench.rates() {
    fun picturesIn(ownBar: Boolean): Int {
        setting(AppSettings.KEY_AA_OWN_BAR, ownBar)
        val screen = BarRig(this, 1760, 720)
        screen.startVideo()
        val before = screen.rig.car.pictures
        var next = SystemClock.uptimeMillis()
        repeat(120) { i ->
            screen.paint(listOf(400 + i to 300))
            next += 33
            SystemClock.sleep((next - SystemClock.uptimeMillis()).coerceAtLeast(0))
        }
        return (screen.rig.car.pictures - before).also { screen.rig.end() }
    }
    val rounds = List(3) { picturesIn(ownBar = true) to picturesIn(ownBar = false) }
    val (other, ours) = rounds.map { it.first }.sorted()[1] to rounds.map { it.second }.sorted()[1]
    check(
        "our bar costs not many pictures of the video", ours >= other * LEAST_PART,
        "of 120 pictures: ${rounds.map { it.first }} with Android Auto's own bar, ${rounds.map { it.second }} with ours",
    )
}
