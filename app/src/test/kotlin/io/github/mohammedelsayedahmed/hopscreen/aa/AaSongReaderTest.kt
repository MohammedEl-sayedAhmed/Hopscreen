package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.ARABIC_TITLE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.COVER
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.TITLE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.metadata
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.playback
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog.Music
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** #242: the song messages of Android Auto as one value for the car screen. The clock is a plain number. */
class AaSongReaderTest {
    private val decoder = AaCarDataMessages.Decoder()
    private val covers = CoverCache(decoder)
    private val reader = SongReader()
    private var now = 100_000L
    private var raw = RawSong(covers)

    private fun metadata(body: ByteArray) { raw = RawSong(raw.covers, RawMessage(body, now), raw.status) }
    private fun status(state: Int, seconds: Long) { raw = RawSong(raw.covers, raw.metadata, RawMessage(playback(state, seconds), now)) }
    private fun read() = reader.read(raw)!!

    @Test
    fun `a new song has its texts, its cover, its length, its state and its position`() {
        metadata(metadata())
        status(2, 30)
        val song = read()

        assertEquals(TITLE, song.title)
        assertEquals(AaCarDataMessages.ARTIST, song.artist)
        assertEquals(AaCarDataMessages.ALBUM, song.album)
        assertNotNull(song.cover)
        assertEquals(215_000L, song.durationMs)
        assertEquals(Music.PLAYING, song.state)
        assertEquals(30_000L, song.positionAt(now))
        assertEquals("the screen moves the bar by itself", 37_500L, song.positionAt(now + 7_500))
        assertEquals("never past the end", 215_000L, song.positionAt(now + 900_000))
    }

    @Test
    fun `a position each second does not change the value`() {
        metadata(metadata())
        status(2, 30)
        val first = read()
        for (second in 1L..60L) {
            now += 1_000 + (if (second % 2 == 0L) 240 else -240) // the messages do not come at exact seconds
            status(2, 30 + second)
            assertFalse(reader.mayBeSongChange(raw))
            assertEquals(first, read())
        }
    }

    @Test
    fun `a seek, a pause and a play change the value`() {
        metadata(metadata())
        status(2, 30)
        read()
        now += 1_000
        status(2, 120)
        assertEquals("seek", 120_000L, read().positionAt(now))
        now += 1_000
        status(3, 121)
        assertFalse("a pause does not wait", reader.mayBeSongChange(raw))
        val paused = read()
        assertEquals(Music.PAUSED, paused.state)
        assertEquals("a paused song stands still", 121_000L, paused.positionAt(now + 60_000))
        now += 60_000
        status(2, 121)
        assertFalse("play does not wait", reader.mayBeSongChange(raw))
        assertEquals(122_000L, read().positionAt(now + 1_000))
        status(1, 0)
        assertEquals(Music.STOPPED, read().state)
    }

    @Test
    fun `new song data, a stop and a jump can start a song change`() {
        metadata(metadata())
        assertFalse("the first value does not wait", reader.mayBeSongChange(raw))
        status(2, 200)
        read()
        val before = raw
        metadata(metadata(title = "Another Invented Title"))
        assertTrue(reader.mayBeSongChange(raw))
        raw = before
        status(1, 0)
        assertTrue(reader.mayBeSongChange(raw))
        status(2, 1)
        assertTrue(reader.mayBeSongChange(raw))
    }

    @Test
    fun `the same song again is the same value, and its cover is decoded once`() {
        metadata(metadata())
        status(2, 30)
        val first = read()
        repeat(10) {
            metadata(metadata())
            assertEquals(first, read())
        }
        assertSame(first.cover, read().cover)
        // Another song of the same album.
        metadata(metadata(title = "Another Invented Title"))
        assertSame(first.cover, read().cover)
        // The app shows the page again: a new reader of the same session.
        assertSame(first.cover, SongReader().read(raw)!!.cover)
        assertEquals(1, decoder.count.get())
    }

    @Test
    fun `a song without a cover`() {
        metadata(metadata(cover = null))
        assertNull(read().cover)
        metadata(metadata(cover = ByteArray(0)))
        assertNull(read().cover)
        assertEquals(0, decoder.count.get())
    }

    @Test
    fun `a cover that is too large is left out and the texts stay`() {
        metadata(metadata(cover = ByteArray(CoverCache.MAX_BYTES + 1)))
        assertNull(read().cover)
        assertEquals(TITLE, read().title)
        assertEquals("not decoded", 0, decoder.count.get())
    }

    @Test
    fun `a cover that cannot be decoded is tried once`() {
        val tries = AaCarDataMessages.Decoder { throw OutOfMemoryError("made up") }
        raw = RawSong(CoverCache(tries))
        repeat(3) {
            metadata(metadata())
            assertNull(read().cover)
            assertEquals(TITLE, read().title)
        }
        assertEquals(1, tries.count.get())
    }

    @Test
    fun `Arabic text stays as it is, and an endless text is cut between two characters`() {
        metadata(metadata(title = ARABIC_TITLE, artist = "\uD83C\uDFB5".repeat(5_000), album = " a\nb\u0000c\u2028 "))
        val song = read()
        assertEquals(ARABIC_TITLE, song.title)
        assertEquals("\uD83C\uDFB5".repeat(100), song.artist)
        assertEquals("a bc", song.album)
        metadata(metadata(title = "x" + "\uD83C\uDFB5".repeat(5_000)))
        assertEquals("x" + "\uD83C\uDFB5".repeat(99), read().title)
    }

    @Test
    fun `a length or a position that is missing or makes no sense is not known`() {
        metadata(metadata(seconds = null))
        raw = RawSong(covers, raw.metadata, RawMessage(AaProtobuf.Writer().int(1, 2).build(), now))
        assertNull(read().durationMs)
        assertNull(read().positionAt(now))
        metadata(metadata(seconds = 0))
        assertNull(read().durationMs)
        metadata(metadata(seconds = -1))
        status(2, -1)
        assertNull(read().durationMs)
        assertNull(read().positionAt(now))
    }

    @Test
    fun `an unknown state is paused, as in the status log`() {
        metadata(metadata())
        assertEquals("no state yet", Music.PAUSED, read().state)
        status(9, 5)
        assertEquals(Music.PAUSED, read().state)
    }

    @Test
    fun `a broken message keeps the last good values`() {
        metadata(metadata())
        status(2, 30)
        val good = read()
        metadata(metadata().copyOf(400)) // cut inside the cover
        raw = RawSong(covers, raw.metadata, RawMessage(byteArrayOf(0x08, 0x82.toByte()), now))
        assertEquals(good, read())

        val random = Random(242)
        repeat(2_000) {
            raw = RawSong(
                covers,
                metadata = RawMessage(random.nextBytes(random.nextInt(0, 64)), now),
                status = RawMessage(random.nextBytes(random.nextInt(0, 64)), now),
            )
            reader.mayBeSongChange(raw)
            read()
        }
    }

    @Test
    fun `without a session there is no song, and nothing of the last one comes back`() {
        metadata(metadata())
        status(2, 30)
        read()
        assertNull(reader.read(null))
        assertNull(reader.read(RawSong(covers)))
        raw = RawSong(covers)
        status(2, 5)
        assertNull(read().title)
    }

    @Test
    fun `a large picture is made smaller and an extreme one is refused`() {
        assertEquals(1, AaCoverDecoder.sampleSize(300, 300))
        assertEquals(1, AaCoverDecoder.sampleSize(640, 640))
        assertEquals(2, AaCoverDecoder.sampleSize(1_000, 1_000))
        assertEquals(8, AaCoverDecoder.sampleSize(4_096, 100))
        assertNull(AaCoverDecoder.sampleSize(4_097, 100))
        assertNull(AaCoverDecoder.sampleSize(30_000, 30_000))
        assertNull("not a picture", AaCoverDecoder.sampleSize(-1, -1))
    }

    @Test
    fun `the cover decoder gets the bytes of the cover`() {
        var got: ByteArray? = null
        raw = RawSong(CoverCache { data, offset, length -> got = data.copyOfRange(offset, offset + length); null })
        metadata(metadata())
        read()
        assertTrue(COVER.contentEquals(got))
    }
}
