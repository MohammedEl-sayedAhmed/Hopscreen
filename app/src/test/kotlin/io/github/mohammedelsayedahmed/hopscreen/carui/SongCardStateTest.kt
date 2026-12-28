package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.compose.ui.graphics.ImageBitmap
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog.Music
import io.github.mohammedelsayedahmed.hopscreen.aa.CarSong
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/** #251: what the music card shows for the song of #242. The clock and the songs are made up. */
class SongCardStateTest {
    private val cover = mock(ImageBitmap::class.java)
    private val state = SongCardState(holdMs = 2_000)

    private fun song(
        title: String? = TITLE, artist: String? = ARTIST, music: Music = Music.PLAYING,
        durationMs: Long? = 200_000, positionMs: Long? = 50_000, atMs: Long = 1_000, picture: ImageBitmap? = cover,
    ) = CarSong(title, artist, ALBUM, picture, music, durationMs, positionMs, atMs)

    @Test
    fun `a playing song shows its texts, its cover and the pause button`() {
        val card = state.show(song(), nowMs = 1_000)!!
        assertEquals(TITLE, card.title)
        assertEquals(ARTIST, card.artist)
        assertSame(cover, card.cover)
        assertTrue(card.playing)
    }

    @Test
    fun `a paused and a stopped song show the play button at once`() {
        state.show(song(), nowMs = 1_000)
        assertFalse(state.show(song(music = Music.PAUSED, positionMs = 52_000, atMs = 3_000), nowMs = 3_000)!!.playing)
        assertNull(state.askAgainAtMs)
        val fresh = SongCardState(holdMs = 2_000)
        assertFalse(fresh.show(song(music = Music.STOPPED, positionMs = 0), nowMs = 1_000)!!.playing)
        assertNull(fresh.askAgainAtMs)
    }

    @Test
    fun `no session, and a song without a text and a cover, show nothing`() {
        assertNull(state.show(null, nowMs = 1_000))
        assertNull(state.show(song(title = null, artist = null, picture = null), nowMs = 1_000))
        assertNull(state.show(song(title = " ", artist = "", picture = null), nowMs = 1_000))
        assertNotNull(state.show(song(title = null, artist = null), nowMs = 1_000))
        assertNotNull(state.show(song(artist = null, picture = null), nowMs = 1_000))
    }

    @Test
    fun `an empty text is no text`() {
        val card = state.show(song(title = "  ", artist = ""), nowMs = 1_000)!!
        assertNull(card.title)
        assertNull(card.artist)
    }

    @Test
    fun `the progress moves by itself while the song plays, and stops at the end`() {
        val card = state.show(song(), nowMs = 1_000)!!
        assertEquals(50_000L, card.positionAt(1_000))
        assertEquals(0.25f, card.progressAt(1_000)!!, 0.0001f)
        assertEquals(60_000L, card.positionAt(11_000))
        assertEquals(0.3f, card.progressAt(11_000)!!, 0.0001f)
        assertEquals(200_000L, card.positionAt(900_000))
        assertEquals(1f, card.progressAt(900_000)!!, 0f)
        // A clock that reads a little earlier than the message must not give a negative value.
        assertEquals(0L, state.show(song(positionMs = 0), nowMs = 1_000)!!.positionAt(500))
    }

    @Test
    fun `the progress stands still while the song is paused`() {
        val card = state.show(song(music = Music.PAUSED), nowMs = 1_000)!!
        assertEquals(50_000L, card.positionAt(90_000))
    }

    @Test
    fun `a song with an unknown length has no progress`() {
        val card = state.show(song(durationMs = null), nowMs = 1_000)!!
        assertNull(card.progressAt(5_000))
        assertNull(card.durationMs)
        assertNull(state.show(song(durationMs = 0), nowMs = 1_000)!!.progressAt(5_000))
    }

    @Test
    fun `a song with a length and no position starts at 0`() {
        val card = state.show(song(positionMs = null, atMs = 0), nowMs = 1_000)!!
        assertEquals(0f, card.progressAt(5_000)!!, 0f)
    }

    @Test
    fun `a short gap between two songs keeps the playing look`() {
        val first = state.show(song(), nowMs = 1_000)!!
        // The phone sends the old song, stopped at 0.
        val stopped = song(music = Music.STOPPED, positionMs = 0, atMs = 151_000)
        val inGap = state.show(stopped, nowMs = 151_000)!!
        assertSame("the same look", first, inGap)
        assertTrue(inGap.playing)
        assertEquals(153_000L, state.askAgainAtMs)
        assertEquals("the line does not fall to 0", 200_000L, inGap.positionAt(152_000))

        val next = state.show(song(title = TITLE_2, positionMs = 0, atMs = 152_600), nowMs = 152_600)!!
        assertEquals(TITLE_2, next.title)
        assertTrue(next.playing)
        assertEquals(0L, next.positionAt(152_600))
        assertNull(state.askAgainAtMs)
    }

    @Test
    fun `a new song that comes in the gap shows at once, with the playing look`() {
        state.show(song(), nowMs = 1_000)
        state.show(song(music = Music.STOPPED, positionMs = 0, atMs = 151_000), nowMs = 151_000)
        val card = state.show(song(title = TITLE_2, music = Music.STOPPED, positionMs = 0, atMs = 151_400), nowMs = 151_400)!!
        assertEquals(TITLE_2, card.title)
        assertTrue(card.playing)
        assertEquals(0L, card.positionAt(152_900))
        assertEquals("the gap is counted from its start", 153_000L, state.askAgainAtMs)
    }

    @Test
    fun `a stop that lasts longer than the gap shows as stopped`() {
        state.show(song(), nowMs = 1_000)
        val stopped = song(music = Music.STOPPED, positionMs = 0, atMs = 151_000)
        assertTrue(state.show(stopped, nowMs = 151_000)!!.playing)
        assertTrue(state.show(stopped, nowMs = 152_999)!!.playing)
        val after = state.show(stopped, nowMs = 153_000)!!
        assertFalse(after.playing)
        assertEquals(0L, after.positionAt(160_000))
        assertNull(state.askAgainAtMs)
        // The next stop message does not start a new gap.
        assertFalse(state.show(song(music = Music.STOPPED, positionMs = 0, atMs = 154_000), nowMs = 154_000)!!.playing)
        assertNull(state.askAgainAtMs)
    }

    @Test
    fun `a pause and the end of the session end the gap at once`() {
        state.show(song(), nowMs = 1_000)
        state.show(song(music = Music.STOPPED, positionMs = 0, atMs = 151_000), nowMs = 151_000)
        assertFalse(state.show(song(music = Music.PAUSED, positionMs = 0, atMs = 151_500), nowMs = 151_500)!!.playing)
        assertNull(state.askAgainAtMs)

        state.show(song(atMs = 160_000), nowMs = 160_000)
        state.show(song(music = Music.STOPPED, positionMs = 0, atMs = 170_000), nowMs = 170_000)
        assertNull(state.show(null, nowMs = 170_100))
        assertNull(state.askAgainAtMs)
        // A stopped song of the next session is not a gap.
        assertFalse(state.show(song(music = Music.STOPPED, positionMs = 0, atMs = 171_000), nowMs = 171_000)!!.playing)
    }

    @Test
    fun `a new position of the same song changes only the position`() {
        val before = state.show(song(), nowMs = 1_000)!!
        val after = state.show(song(positionMs = 58_000, atMs = 6_000), nowMs = 6_000)!!
        assertEquals(before.title, after.title)
        assertSame(before.cover, after.cover)
        assertEquals(58_000L, after.positionAt(6_000))
    }

    @Test
    fun `the times have Latin digits in every language`() {
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG"))
            assertEquals("0:00", songTime(0))
            assertEquals("0:07", songTime(7_999))
            assertEquals("1:24", songTime(84_000))
            assertEquals("3:41", songTime(221_000))
            assertEquals("59:59", songTime(3_599_000))
            assertEquals("1:00:00", songTime(3_600_000))
            assertEquals("12:03:09", songTime(43_389_000))
            assertEquals("0:00", songTime(-5))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun `a text starts at the side of its first letter`() {
        assertTrue(startsRightToLeft("أغنية من الخيال"))
        assertTrue(startsRightToLeft("12 أغنية (Live)"))
        assertFalse(startsRightToLeft("Paper Boats At Noon"))
        assertFalse(startsRightToLeft("Live في القاهرة"))
        assertFalse(startsRightToLeft("1999"))
        assertFalse(startsRightToLeft(""))
    }

    @Test
    fun `the song and the artist get the direction of their own first letter, not the one of the page`() {
        val title = androidx.compose.ui.text.TextStyle(fontSize = androidx.compose.ui.unit.TextUnit.Unspecified)
        val mixed = listOf("أغنية من الخيال (Live)", "أغنية - Remix", "What Now?", "Nobody feat. حد من الخيال", "1999")
        for (text in mixed) {
            // As the card asks for the song, and then for the artist.
            val song = title.forSongText(text, arabicLine = 1.45f, latinLine = 1.12f, latinSpacing = -0.015f)
            val artist = title.forSongText(text, arabicLine = 1.3f, latinLine = 1.25f)
            for (style in listOf(song, artist)) {
                assertEquals(text, androidx.compose.ui.text.style.TextDirection.ContentOrLtr, style.textDirection)
            }
            val arabic = startsRightToLeft(text)
            assertEquals(if (arabic) 1.45f else 1.12f, song.lineHeight.value, 0f)
            assertEquals(if (arabic) 1.3f else 1.25f, artist.lineHeight.value, 0f)
            assertEquals(if (arabic) 0f else -0.015f, song.letterSpacing.value, 0f)
        }
    }

    @Test
    fun `no text form shows the song`() {
        val card = state.show(song(title = UNUSUAL, artist = ARTIST), nowMs = 1_000)!!
        for (text in listOf(card.toString(), state.toString(), "$card", listOf(card).toString())) {
            for (personal in listOf(UNUSUAL, ARTIST, ALBUM, "50000", "200000")) assertFalse(text, personal in text)
        }
    }

    @Test(timeout = 20_000)
    fun `the flow shows the gap, and the stop after it without a new message`() {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val songs = MutableStateFlow<CarSong?>(null)
        val seen = CopyOnWriteArrayList<SongCard?>()
        val now = AtomicLong(1_000)
        try {
            scope.launch(Dispatchers.Unconfined) { songs.songCards(holdMs = 300, now = { now.get() }).collect { seen += it } }
            songs.value = song()
            waitFor("the song") { seen.lastOrNull()?.playing == true }
            now.set(151_000)
            songs.value = song(music = Music.STOPPED, positionMs = 0, atMs = 151_000)
            Thread.sleep(100)
            assertTrue("still playing in the gap", seen.last()!!.playing)
            now.set(151_300)
            waitFor("the stop") { seen.lastOrNull()?.playing == false }
            assertTrue("no value twice in a row", seen.zipWithNext().none { (a, b) -> a == b })
            songs.value = null
            waitFor("nothing") { seen.last() == null }
        } finally {
            scope.cancel()
        }
    }

    @Test(timeout = 20_000)
    fun `each card comes with the colours of its cover, worked out once and away from the caller's thread`() {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val songs = MutableStateFlow<CarSong?>(null)
        val seen = CopyOnWriteArrayList<Heard>()
        val threads = CopyOnWriteArrayList<Thread>()
        val red = IntArray(64) { 0xFFCC2020.toInt() }
        try {
            scope.launch(Dispatchers.Unconfined) {
                songLooks(songs, MutableStateFlow(true), { threads += Thread.currentThread(); red }, firstWaitMs = 0).collect { seen += it }
            }
            songs.value = song()
            waitFor("the song") { seen.lastOrNull()?.song?.card?.title == TITLE }
            assertEquals(CoverColors.from(red, night = true), seen.last().song!!.colors!!.of(night = true))
            assertEquals(CoverColors.from(red, night = false), seen.last().song!!.colors!!.of(night = false))

            songs.value = song(positionMs = 90_000, atMs = 9_000)
            waitFor("the new position") { seen.last().song!!.card.positionAt(9_000) == 90_000L }
            songs.value = song(title = TITLE_2, picture = null)
            waitFor("the song without a cover") { seen.last().song!!.card.title == TITLE_2 }
            assertNull(seen.last().song!!.colors)
            assertEquals("one cover, read once", 1, threads.size)
            assertFalse(threads.single() === Thread.currentThread())

            songs.value = null
            waitFor("nothing") { seen.last().song == null }
            songs.value = song()
            waitFor("the song again") { seen.last().song != null }
            assertEquals("the covers went with the last song", 2, threads.size)
        } finally {
            scope.cancel()
        }
    }

    @Test(timeout = 20_000)
    fun `a hidden card does not ask for the song, and it hears nothing`() {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val songs = MutableStateFlow<CarSong?>(song())
        val shown = MutableStateFlow(false)
        val seen = CopyOnWriteArrayList<Heard>()
        try {
            scope.launch(Dispatchers.Unconfined) { songLooks(songs, shown, { IntArray(4) }).collect { seen += it } }
            Thread.sleep(200)
            assertEquals("nobody asks", 0, songs.subscriptionCount.value)
            assertTrue(seen.isEmpty())

            shown.value = true
            waitFor("the song") { seen.lastOrNull()?.song?.card?.title == TITLE }
            assertEquals(1, songs.subscriptionCount.value)

            shown.value = false
            waitFor("nobody asks again") { songs.subscriptionCount.value == 0 }
            val before = seen.size
            songs.value = song(title = TITLE_2)
            songs.value = song(title = TITLE_2, music = Music.STOPPED, positionMs = 0)
            Thread.sleep(300)
            assertEquals("no new look while hidden", before, seen.size)
            assertEquals(0, songs.subscriptionCount.value)

            shown.value = true
            waitFor("the song of now") { seen.last().song?.card?.title == TITLE_2 }
            assertFalse("no gap is left from before", seen.last().song!!.card.playing)
        } finally {
            scope.cancel()
        }
    }

    @Test(timeout = 20_000)
    fun `a card that shows again does not show 'no song' before the song`() {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        // As the song data of #242: empty for each new watcher, and the song a moment later.
        val songs = kotlinx.coroutines.flow.flow {
            emit(null)
            kotlinx.coroutines.delay(100)
            emit(song())
            kotlinx.coroutines.awaitCancellation()
        }
        val shown = MutableStateFlow(true)
        val seen = CopyOnWriteArrayList<Heard>()
        try {
            scope.launch(Dispatchers.Unconfined) { songLooks(songs, shown, { IntArray(4) }, firstWaitMs = 5_000).collect { seen += it } }
            waitFor("the song") { seen.isNotEmpty() }
            shown.value = false
            Thread.sleep(100)
            shown.value = true
            waitFor("the song again") { seen.size == 2 }
            assertTrue(seen.all { it.song?.card?.title == TITLE })
        } finally {
            scope.cancel()
        }
    }

    @Test(timeout = 20_000)
    fun `a card that shows while nothing plays says so after a short wait`() {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val seen = CopyOnWriteArrayList<Heard>()
        try {
            scope.launch(Dispatchers.Unconfined) {
                songLooks(MutableStateFlow<CarSong?>(null), MutableStateFlow(true), { IntArray(4) }, firstWaitMs = 300).collect { seen += it }
            }
            Thread.sleep(100)
            assertTrue(seen.isEmpty())
            waitFor("nothing plays") { seen.singleOrNull()?.song == null && seen.size == 1 }
        } finally {
            scope.cancel()
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out: $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private companion object {
        const val TITLE = "Paper Boats At Noon"
        const val TITLE_2 = "The Second Invented One"
        const val ARTIST = "The Window Counters"
        const val ALBUM = "An Album Nobody Made"
        const val UNUSUAL = "Zq%s {0} \\n $9 ‏أغنية‏ <b>'; --"
    }
}
