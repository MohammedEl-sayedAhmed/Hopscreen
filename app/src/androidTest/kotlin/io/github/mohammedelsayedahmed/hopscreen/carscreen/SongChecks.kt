package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.carui.CarColors
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ProtocolSniffer
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/** The song card of Home (#251): its looks, that it rests while nobody sees it, and that the song stays private. */
internal val songChecks = Section("song") {
    inEachLook { songCards(it) }
    hiddenCard()
    songStaysPrivate()
}

/**
 * The songs for one look. Everywhere: one in the language of the page, and one that is too long. Two songs in a row have
 * different covers, so the cover of the song before does not pass for the new one.
 */
private fun songsFor(look: Look): Map<String, MadeUpSong> = buildMap {
    val english = MadeUpSong.ENGLISH
    val wide = look.width == 1760
    put("song", if (look.arabic) MadeUpSong.ARABIC else english)
    if (!look.night) put("long", MadeUpSong.LONG)
    when {
        look.arabic -> put("question", MadeUpSong.QUESTION)
        look.night -> {
            put("light-cover", english.copy(cover = MadeUpCover.LIGHT))
            put("dark-cover", english.copy(cover = MadeUpCover.DARK))
        }
        wide -> {
            put("paused", english.copy(playing = false))
            put("no-cover-no-length", english.copy(cover = null, seconds = null))
            put("light-cover", english.copy(cover = MadeUpCover.LIGHT))
            put("dark-cover", english.copy(cover = MadeUpCover.DARK))
        }
    }
    if (!look.night && !look.arabic && look.width in listOf(1760, 1024)) put("arabic-live", MadeUpSong.ARABIC_LIVE)
}

private fun Bench.songCards(look: Look) {
    val screen = BarRig(this, look.width, look.height)
    val rig = screen.rig
    nightLook(look.night)
    phone.setClock()
    val session = AaCarData.shared.start()
    screen.startVideo()
    screen.openHome()
    for ((name, song) in songsFor(look)) {
        session.play(song)
        val read = waitUntil(8000) {
            AaCarData.shared.song.value.let { it != null && it.title == song.title && (it.cover != null) == (song.cover != null) }
        }
        val ground = song.cover?.ground ?: CarColors.of(look.night).raised.toArgb()
        val shows = waitUntil(8000) { near(rig.coverCorner(look), ground) }
        // The song's line moves, so the picture never stands still.
        SystemClock.sleep(700)
        pictures.save("song-${look.name}-$name", rig.car.bitmap())
        check(
            "$look: the card shows the song \"$name\" with its cover", read != null && shows != null,
            "read after $read ms, cover after $shows ms, ${hex(rig.coverCorner(look))}",
        )
    }
    session.end()
    rig.end()
}

/** The colour near the corner of the cover at the start of the card, inside its round corner. */
private fun CarRig.coverCorner(look: Look): Int {
    val card = home.music
    val edge = if (units.wide) 40 else 32
    // The cover's own corner at the left has only its ground, and that is inside the cover also when the page is mirrored.
    val left = if (look.arabic) card.right - edge - (if (units.wide) 240 else 210) else card.x + edge
    return colourAt(left + 24, card.y + edge + 24)
}

private fun hex(colour: Int) = "#%06x".format(colour and 0xFFFFFF)

/** Behind Android Auto, the card asks for no song and draws nothing. Our bar is off here, because it reads the song for its cover. */
private fun Bench.hiddenCard() {
    val song = AaCarData.shared.song
    val rig = rig(true)
    rig.startVideo()
    rig.paused = true
    val session = AaCarData.shared.start()
    fun rests(name: String, next: MadeUpSong) {
        session.play(next)
        SystemClock.sleep(1500)
        check("$name: nobody asks for the song", song.value == null, if (song.value == null) "nobody" else "somebody")
        rig.car.still()
        val before = rig.car.pictures
        SystemClock.sleep(4000)
        check("$name: no new picture in 4 s", rig.car.pictures == before, "${rig.car.pictures - before}")
    }
    rests("a hidden card", MadeUpSong.ENGLISH)

    rig.openHome()
    check("an open card asks for the song", waitUntil(8000) { song.value?.cover != null } != null)
    SystemClock.sleep(2000)
    val before = rig.car.pictures
    val start = SystemClock.uptimeMillis()
    SystemClock.sleep(10_000)
    val rate = (rig.car.pictures - before) * 1000.0 / (SystemClock.uptimeMillis() - start)
    check("while a song plays, only its line moves", rate > 0.3 && rate <= 2.5, "%.2f pictures per second".format(Locale.US, rate))
    session.play(MadeUpSong.ENGLISH.copy(playing = false))
    SystemClock.sleep(1500)
    rig.car.still()
    val paused = rig.car.pictures
    SystemClock.sleep(4000)
    check("a paused song: no new picture in 4 s", rig.car.pictures == paused, "${rig.car.pictures - paused}")

    rig.tapAllApps()
    checkNotNull(rig.waitForVideo()) { "Android Auto did not come back" }
    check("the card is hidden again: nobody asks for the song", waitUntil(5000) { song.value == null } != null)
    rests("a card that is hidden again, with a new song", MadeUpSong.ARABIC)
    rig.openHome()
    check("open again: the new song is there", waitUntil(8000) { song.value?.title == MadeUpSong.ARABIC.title } != null)
    session.end()
    rig.end()
}

/**
 * The song comes through a whole session, with the app's most detailed log turned on. After that, neither the system log
 * nor a file of the app has its title, its artist, its album or its cover. The same search must find what the app does
 * write, so a search in the wrong place fails. It finds a cover by its mark ([MadeUpCover.MARK]): as a file, as text and
 * as hex. It does not find Base64, a picture that was saved again, or the first 32 bytes alone.
 *
 * No line of the checks may have a text of a song: the report goes into the system log too.
 */
private fun Bench.songStaysPrivate() {
    setting("debug_verbose_logging", true)
    val rig = rig(true)
    rig.startVideo()
    val auto = FakePhone(this)
    auto.connect(rig)
    rig.openHome()
    val songs = listOf(MadeUpSong.ENGLISH, MadeUpSong.ARABIC)
    for (song in songs) {
        auto.play(song)
        val shown = waitUntil(8000) { AaCarData.shared.song.value?.let { it.title == song.title && it.cover != null } == true }
        check("a song comes through the session to the card", shown != null)
        SystemClock.sleep(1500)
    }
    auto.play(MadeUpSong.ARABIC.copy(playing = false))
    SystemClock.sleep(1500)
    auto.end()
    rig.end()

    // The name of the music app is not private: the app writes it into its own log, next to the state of the music.
    val written = Secret("the music app's name", MadeUpSong.MUSIC_APP.toByteArray())
    Log.i("CarScreenChecks", "a line for the search: ${MadeUpSong.MUSIC_APP}")
    val cover = Secret("the cover", MadeUpCover.MARK.toByteArray())
    val secrets = songs.flatMap { song ->
        // The start of a text is enough. The lines of the app can be cut.
        listOf(Secret("the title", song.title.take(12).toByteArray()), Secret("the artist", song.artist!!.take(12).toByteArray()))
    } + Secret("the album", MadeUpSong.ALBUM.take(18).toByteArray()) + cover
    val png = songs.first().cover!!.png
    val forms = mapOf(
        "a file" to png, "text" to png.decodeToString().toByteArray(),
        "the app's hex of 256 bytes" to ProtocolSniffer.hexPreview(png, 256).toByteArray(),
    )
    val missed = forms.filterValues { found(it.inputStream(), listOf(cover)).isEmpty() }.keys
    check("the search knows a cover as a file, as text and as hex", missed.isEmpty(), missed)

    val files = listOf(app.dataDir, app.getExternalFilesDir(null)!!.parentFile!!)
        .flatMap { root -> root.walkTopDown().filter { it.isFile && it.canRead() } }
        // Our own pictures.
        .filter { "car-screen" !in it.path.split(File.separator) }
    waitUntil(5000) { files.any { found(it.inputStream(), listOf(written)).isNotEmpty() } }
    val inFiles = files.flatMap { file -> found(file.inputStream(), secrets).map { "$it in ${file.name}" } }
    check("the search reads the app's own log", files.any { found(it.inputStream(), listOf(written)).isNotEmpty() }, "${files.size} files")
    check("no file of the app has the song", inFiles.isEmpty(), inFiles)
    val inLog = phone.read("logcat -d") { found(it, secrets + written) }
    check("the search reads the system log", written.name in inLog)
    check("the system log does not have the song", (inLog - written.name).isEmpty(), inLog - written.name)
}

/** Something that no log may have, as it is and as the two kinds of hex that the app writes. */
private class Secret(val name: String, bytes: ByteArray) {
    private val forms = listOf(
        String(bytes, StandardCharsets.ISO_8859_1),
        bytes.joinToString(" ") { "%02x".format(it) },
        bytes.joinToString("") { "%02x".format(it) },
    )

    fun isIn(line: String) = forms.any { line.contains(it, ignoreCase = true) }
}

/** The names of the secrets that are in this text. Each byte is one letter, so it also finds Arabic. */
private fun found(input: InputStream, secrets: List<Secret>): Set<String> {
    val names = mutableSetOf<String>()
    input.bufferedReader(StandardCharsets.ISO_8859_1).useLines { lines ->
        for (line in lines) secrets.filter { it.isIn(line) }.mapTo(names) { it.name }
    }
    return names
}
