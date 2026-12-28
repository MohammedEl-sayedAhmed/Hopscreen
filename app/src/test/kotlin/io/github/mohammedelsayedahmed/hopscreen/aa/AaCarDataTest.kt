package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.MEDIA
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.PERSONAL
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.PHONE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.TITLE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.call
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.metadata
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.phoneStatus
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.playback
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #242: who gets the song and the calls, when they are read, and when they are gone. Real threads, made-up messages. */
class AaCarDataTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val decoder = AaCarDataMessages.Decoder()

    @After
    fun tearDown() = scope.cancel()

    private fun carData(settleMs: Long = 400, decode: AaCarDataMessages.Decoder = decoder) = AaCarData(scope, decode, settleMs)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out: $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    /**
     * Watches as a screen does, and keeps each value. It runs in the thread that sets the value: a watcher in another
     * thread can miss a value that lives only for a moment.
     */
    private fun <T> StateFlow<T>.watch(seen: MutableList<T>): Job = scope.launch(Dispatchers.Unconfined) { collect { seen += it } }

    private fun AaCarData.Session.song(body: ByteArray) = onMessage(MEDIA, AaStatusLog.MSG_PLAYBACK_METADATA, body)
    private fun AaCarData.Session.status(state: Int, seconds: Long) = onMessage(MEDIA, AaStatusLog.MSG_PLAYBACK_STATUS, playback(state, seconds))
    private fun AaCarData.Session.calls(vararg calls: ByteArray) = onMessage(PHONE, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(*calls))

    @Test
    fun `nothing is decoded while nobody asks, and a screen that asks later gets the running song and call`() {
        val data = carData()
        val session = data.start()
        session.status(2, 30)
        session.song(metadata())
        session.calls(call(1))
        Thread.sleep(300)
        assertEquals(0, decoder.count.get())
        assertNull(data.song.value)
        assertEquals(emptyList<CarCall>(), data.calls.value)

        val songs = CopyOnWriteArrayList<CarSong?>()
        val screen = data.song.watch(songs)
        waitFor("the song") { data.song.value?.title == TITLE }
        assertEquals(1, decoder.count.get())
        assertEquals("only the calls' own watcher reads the calls", emptyList<CarCall>(), data.calls.value)

        // The screen goes away: no value stays, and new messages are not read.
        screen.cancel()
        waitFor("the value to go") { data.song.value == null }
        session.song(metadata(cover = ByteArray(50) { 7 }))
        Thread.sleep(300)
        assertNull(data.song.value)
        assertEquals(1, decoder.count.get())
    }

    @Test
    fun `a burst at a song change is one change for the screen`() {
        val data = carData()
        val session = data.start()
        session.status(2, 200)
        session.song(metadata())
        val seen = CopyOnWriteArrayList<CarSong?>()
        data.song.watch(seen)
        waitFor("the first song") { data.song.value?.title == TITLE }
        seen.clear()

        // The order and the shape of recorded song changes: a stop, a start, a small picture, then the real one.
        val small = ByteArray(1_600) { 1 }
        session.status(1, 0)
        session.status(2, 1)
        repeat(4) { session.song(metadata(title = "Another Invented Title", cover = small)) }
        Thread.sleep(50)
        repeat(4) { session.song(metadata(title = "Another Invented Title", cover = ByteArray(90_000) { 2 })) }
        waitFor("the second song") { data.song.value?.title == "Another Invented Title" }
        Thread.sleep(600)

        assertEquals("$seen", 1, seen.size)
        assertEquals("the small picture was never decoded", 2, decoder.count.get())
    }

    @Test
    fun `a slow cover does not hold the receive thread or the calls`() {
        val release = CountDownLatch(1)
        val decoding = CountDownLatch(1)
        val data = carData(decode = AaCarDataMessages.Decoder { decoding.countDown(); release.await(20, TimeUnit.SECONDS) })
        val session = data.start()
        val songs = CopyOnWriteArrayList<CarSong?>()
        val calls = CopyOnWriteArrayList<List<CarCall>>()
        data.song.watch(songs)
        data.calls.watch(calls)
        session.song(metadata())
        assertTrue(decoding.await(10, TimeUnit.SECONDS))

        val start = System.nanoTime()
        repeat(200) { session.song(metadata()); session.status(2, 30L + it) }
        session.calls(call(4))
        val tookMs = (System.nanoTime() - start) / 1_000_000
        waitFor("the call") { data.calls.value.isNotEmpty() }
        assertTrue("the decoder still works", release.count == 1L)
        assertTrue("400 messages took $tookMs ms", tookMs < 5_000)
        release.countDown()
        waitFor("the song") { data.song.value?.title == TITLE }
    }

    @Test
    fun `at the end of the session everything is gone at once, also in the middle of a song change`() {
        val data = carData(settleMs = 60_000)
        val session = data.start()
        data.song.watch(CopyOnWriteArrayList())
        data.calls.watch(CopyOnWriteArrayList())
        session.song(metadata())
        session.calls(call(1), call(2))
        waitFor("the song and the calls") { data.song.value?.title == TITLE && data.calls.value.size == 2 }
        session.song(metadata(title = "Another Invented Title")) // now it waits for the end of the burst
        Thread.sleep(50)

        session.end()
        waitFor("no song and no call") { data.song.value == null && data.calls.value.isEmpty() }
        session.song(metadata())
        session.calls(call(1))
        Thread.sleep(200)
        assertNull("a late message of an ended session", data.song.value)
        assertEquals(emptyList<CarCall>(), data.calls.value)
    }

    @Test
    fun `an old session that ends late does not take the data of the new one`() {
        val data = carData()
        val old = data.start()
        old.song(metadata(title = "Another Invented Title"))
        val new = data.start()
        new.song(metadata())
        old.song(metadata(title = "Another Invented Title"))
        old.end()
        data.song.watch(CopyOnWriteArrayList())
        waitFor("the song of the new session") { data.song.value?.title == TITLE }
    }

    @Test
    fun `a cover that takes longer than its session never shows the old song`() {
        val release = CountDownLatch(1)
        val decoding = CountDownLatch(1)
        val data = carData(decode = AaCarDataMessages.Decoder { decoding.countDown(); release.await(20, TimeUnit.SECONDS) })
        val old = data.start()
        old.song(metadata())
        val seen = CopyOnWriteArrayList<CarSong?>()
        data.song.watch(seen)
        assertTrue(decoding.await(10, TimeUnit.SECONDS))

        old.end()
        data.start().status(2, 7)
        release.countDown()
        waitFor("the state of the new session") { data.song.value?.state == AaStatusLog.Music.PLAYING }
        Thread.sleep(100)

        assertNull(data.song.value?.title)
        assertNull(data.song.value?.cover)
        assertTrue("$seen", seen.all { it?.title == null })
    }

    @Test
    fun `a new session in the middle of a song change does not wait for the end of that change`() {
        val data = carData(settleMs = 8_000)
        val old = data.start()
        old.status(2, 30)
        old.song(metadata())
        data.song.watch(CopyOnWriteArrayList())
        waitFor("the song") { data.song.value?.title == TITLE }

        old.song(metadata(title = "Another Invented Title"))
        Thread.sleep(100)
        val start = System.nanoTime()
        data.start().status(2, 7)
        waitFor("the state of the new session") { data.song.value?.let { it.title == null && it.state == AaStatusLog.Music.PLAYING } == true }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 4_000)
    }

    @Test
    fun `a screen that comes back during a call gets the same start, and the next call a new one`() {
        val data = carData()
        val session = data.start()
        /** What a screen sees that opens now and closes again. */
        fun look(): CarCall {
            val screen = data.calls.watch(CopyOnWriteArrayList())
            waitFor("the call") { data.calls.value.size == 1 }
            val call = data.calls.value.single()
            screen.cancel()
            waitFor("the closed screen") { data.calls.value.isEmpty() }
            Thread.sleep(50)
            return call
        }
        session.calls(call(1))
        val start = look().startedAtMs!!
        session.calls(call(2)) // the phone sends 0 as the length
        assertEquals(start, look().startedAtMs)
        session.calls(call(1))
        assertEquals(start, look().startedAtMs)

        // While no screen is open, the call ends and the same person calls again.
        session.calls()
        session.calls(call(1))
        val next = look().startedAtMs!!
        assertTrue("$next is after $start", next >= start + 50)

        session.end()
        val new = data.start()
        new.calls(call(1))
        assertTrue("a new session knows no old start", look().startedAtMs!! >= next + 50)
    }

    @Test
    fun `messages of other channels and ids are not kept`() {
        val data = carData()
        val session = data.start()
        data.song.watch(CopyOnWriteArrayList())
        data.calls.watch(CopyOnWriteArrayList())
        session.onMessage(AaServiceDiscovery.CHANNEL_MEDIA_BROWSER, AaStatusLog.MSG_PLAYBACK_METADATA, metadata())
        session.onMessage(MEDIA, 0x8002, metadata())
        session.onMessage(PHONE, null, phoneStatus(call(1)))
        Thread.sleep(200)
        assertNull(data.song.value)
        assertEquals(emptyList<CarCall>(), data.calls.value)
    }

    @Test
    fun `no toString on the way shows a song, a caller or a number`() {
        val data = carData()
        val session = data.start()
        val songs = CopyOnWriteArrayList<CarSong?>()
        val calls = CopyOnWriteArrayList<List<CarCall>>()
        data.song.watch(songs)
        data.calls.watch(calls)
        session.song(metadata())
        session.calls(call(1), call(4, number = AaCarDataMessages.NUMBER_2, name = AaCarDataMessages.ARABIC_NAME))
        waitFor("the values") { data.song.value?.title == TITLE && data.calls.value.size == 2 }

        val body = metadata()
        val raw = RawMessage(body, 1)
        val texts = listOf<Any?>(
            data, session, data.song, data.calls, data.song.value, data.calls.value, songs, calls, raw, RawSong(CoverCache(decoder), raw, raw),
            AaTlsChannel.Message(MEDIA, 0, body, 1), AaMessageAssembler.Message(MEDIA, 0, body, 1), AaProtobuf.parse(body),
        ).map { it.toString() }
        val bytes = body.take(12).joinToString(", ")
        for (text in texts) {
            PERSONAL.forEach { assertFalse(text.take(200), it in text) }
            // Kotlin prints a byte array of a data class as numbers.
            assertFalse(text.take(200), bytes in text || TITLE.toByteArray().joinToString(", ") in text)
        }
        assertEquals("CarSong(PAUSED)", data.song.value.toString())
        assertEquals("[CarCall(ACTIVE), CarCall(RINGING)]", data.calls.value.toString())
    }
}
