package io.github.mohammedelsayedahmed.hopscreen.aa

import android.util.Log
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.ARABIC_NAME
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.ARABIC_TITLE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.MEDIA
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.NAME_2
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.NUMBER_2
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.ODD_TITLE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.PERSONAL
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.PHONE
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.call
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.metadata
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.phoneStatus
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarDataMessages.playback
import io.github.mohammedelsayedahmed.hopscreen.carui.SongCard
import io.github.mohammedelsayedahmed.hopscreen.carui.songCards
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/**
 * #242: a made-up phone talks to the real session loop over a socket, with the real TLS and the real framing. The test
 * then looks for the made-up song and callers in the log file, in logcat and in the exported zip.
 */
class AaCarDataSessionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** The phone's end of the connection. */
    private class Phone(private val socket: Socket, private val engine: SSLEngine) {
        private val input = DataInputStream(socket.getInputStream())
        private val packet = ByteBuffer.allocate(engine.session.packetBufferSize)

        /** Reads one frame; returns its payload. */
        private fun readFrame(): ByteArray {
            input.readFully(ByteArray(2))
            return ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
        }

        fun handshake() {
            readFrame() // the version request
            socket.getOutputStream().write(byteArrayOf(0, 3, 0, 8, 0, 2, 0, 1, 0, 7, 0, 0))
            engine.useClientMode = false
            engine.beginHandshake()
            val app = ByteBuffer.allocate(engine.session.applicationBufferSize)
            var pending = ByteBuffer.allocate(0)
            while (true) when (engine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_TASK -> engine.delegatedTask.run()
                SSLEngineResult.HandshakeStatus.NEED_WRAP ->
                    socket.getOutputStream().write(AaFraming.controlMessage(AaFraming.MSG_ENCAPSULATED_SSL, wrap(ByteArray(0))))
                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    if (!pending.hasRemaining()) pending = ByteBuffer.wrap(readFrame().let { it.copyOfRange(2, it.size) })
                    engine.unwrap(pending, app)
                }
                else -> return
            }
        }

        private fun wrap(plain: ByteArray): ByteArray {
            packet.clear()
            engine.wrap(ByteBuffer.wrap(plain), packet)
            packet.flip()
            return ByteArray(packet.remaining()).also { packet.get(it) }
        }

        /** One message in encrypted frames of at most 16,000 bytes, as the phone cuts a large one. */
        fun send(channel: Int, id: Int, body: ByteArray) {
            val plain = byteArrayOf((id shr 8).toByte(), id.toByte()) + body
            val parts = plain.toList().chunked(16_000) { it.toByteArray() }
            parts.forEachIndexed { i, part ->
                val type = when {
                    parts.size == 1 -> AaFraming.FRAME_BULK
                    i == 0 -> AaFraming.FRAME_FIRST
                    i == parts.lastIndex -> AaFraming.FRAME_LAST
                    else -> AaFraming.FRAME_MIDDLE
                }
                val frame = AaFraming.frame(channel, type, AaFraming.ENCRYPTION_ENCRYPTED, AaFraming.MESSAGE_SPECIFIC, wrap(part), plain.size)
                socket.getOutputStream().write(frame)
            }
        }
    }

    private val logcat = CopyOnWriteArrayList<String>()
    private lateinit var logText: String

    /**
     * Runs one real session, with the protocol sniffer on, on the test's own thread, because a static mock holds for
     * one thread only. [talk] is the phone; its error fails the test.
     */
    private fun session(talk: Phone.() -> Unit) {
        val dir = tmp.newFolder()
        val context = FakeSharedPreferences(mapOf("debug_verbose_logging" to true)).context()
        `when`(context.getExternalFilesDir(null)).thenReturn(dir)
        File(dir, "aa").mkdirs()
        listOf("headunit.crt", "headunit.key").forEach { File("src/main/assets/aa/$it").copyTo(File(dir, "aa/$it")) }
        DiagnosticLogger.clearAll(context)
        var failed: Throwable? = null
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            mockStatic(Log::class.java) { call ->
                logcat += call.arguments.joinToString(" ")
                if (call.method.returnType == Int::class.javaPrimitiveType) 0 else null
            }.use {
                val identity = AaIdentity.load(context)
                val phone = Thread {
                    server.accept().use { socket ->
                        socket.soTimeout = 10_000
                        try {
                            Phone(socket, identity.sslContextLeafOnly.createSSLEngine()).apply { handshake() }.let { phone ->
                                // The answers of the app are not read by the test, but they must not fill the socket.
                                Thread { runCatching { while (socket.getInputStream().read(ByteArray(4_096)) >= 0) Unit } }
                                    .apply { isDaemon = true }.start()
                                phone.talk()
                            }
                        } catch (e: Throwable) {
                            failed = e
                        }
                    }
                }.apply { isDaemon = true; start() }
                val probe = AaSessionProbe(context, AaSessionProbe.Config(port = server.localPort, maxAttempts = 1, retryDelayMs = 1))
                (AaSessionProbe::class.java.getDeclaredField("running").apply { isAccessible = true }.get(probe) as AtomicBoolean).set(true)
                AaSessionProbe::class.java.getDeclaredMethod("run").apply { isAccessible = true }.invoke(probe)
                phone.join(10_000)
            }
        }
        failed?.let { throw it }
        logText = DiagnosticLogger(context, "test").latestLogFile().parentFile!!.listFiles()!!.joinToString("\n") { it.readText() }
        val zip = File(dir, "export.zip")
        DiagnosticLogger.writeMaskedZip(File(dir, "logs").listFiles()!!.toList(), zip)
        java.util.zip.ZipFile(zip).use { z ->
            z.entries().asSequence().forEach { logText += "\n" + z.getInputStream(it).reader().readText() }
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out: $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02X".format(it) }

    /** Looks for each made-up text as text, as hex and as numbers, also for a short part of it. */
    private fun assertNothingPersonalIn(text: String) {
        for (value in PERSONAL + "Another Invented Title" + "COVER-BYTES") {
            assertFalse("'$value' as text", value in text)
            val bytes = value.toByteArray()
            for (i in 0..bytes.size - 5) {
                val part = bytes.copyOfRange(i, i + 5)
                assertFalse("'$value' as hex", hex(part) in text)
                assertFalse("'$value' as numbers", part.joinToString(", ") in text)
            }
        }
    }

    private fun lines(start: String) = logText.substringBefore("Hopscreen logs.").lines()
        .filter { "[aa-session] $start" in it }.map { it.substringAfter("[aa-session] ") }

    @Test(timeout = 60_000)
    fun `the song and two calls reach the screen, and no text of them reaches a log`() {
        val data = AaCarData.shared
        val scope = CoroutineScope(Dispatchers.Default + Job())
        scope.launch { data.song.collect {} }
        // The music card of #251 reads the song in this way.
        val cards = CopyOnWriteArrayList<SongCard?>()
        scope.launch { data.song.songCards().collect { cards += it } }
        scope.launch { data.calls.collect {} }
        try {
            session {
                send(PHONE, AaStatusLog.MSG_PHONE_STATUS, phoneStatus())
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2, 30))
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_METADATA, metadata())
                waitFor("the song") { data.song.value?.title == AaCarDataMessages.TITLE }
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_METADATA, metadata(title = ARABIC_TITLE, cover = null))
                waitFor("the Arabic song") { data.song.value?.title == ARABIC_TITLE }
                waitFor("the card of the Arabic song") { cards.lastOrNull()?.title == ARABIC_TITLE }
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_METADATA, metadata(title = ODD_TITLE))
                waitFor("the card of the song with the unusual title") { cards.lastOrNull()?.let { it.title == ODD_TITLE && it.playing } == true }
                // A gap between two songs: the card keeps its look and logs nothing about it.
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_STATUS, playback(1, 0))
                waitFor("the stopped song") { data.song.value?.state == AaStatusLog.Music.STOPPED }
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_STATUS, playback(2, 0))
                waitFor("the song after the gap") { data.song.value?.state == AaStatusLog.Music.PLAYING }

                send(PHONE, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(1), call(4, number = NUMBER_2, name = ARABIC_NAME)))
                waitFor("two calls") { data.calls.value.map { it.name } == listOf(AaCarDataMessages.NAME, ARABIC_NAME) }

                // Broken messages and a cover over the limit: the session goes on.
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_METADATA, metadata().copyOf(300))
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_STATUS, byteArrayOf(0x08, 0x82.toByte()))
                send(PHONE, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(1)).copyOf(30))
                send(MEDIA, AaStatusLog.MSG_PLAYBACK_METADATA, metadata(title = "Another Invented Title", cover = ByteArray(CoverCache.MAX_BYTES + 1) { 65 }))
                waitFor("the song with the large cover") { data.song.value?.title == "Another Invented Title" }
                assertNull(data.song.value?.cover)
                send(PHONE, AaStatusLog.MSG_PHONE_STATUS, phoneStatus(call(2), call(1, number = NUMBER_2, name = NAME_2)))
                waitFor("the calls after the broken message") { data.calls.value.map { it.state } == listOf(CarCall.State.ON_HOLD, CarCall.State.ACTIVE) }
            }
            waitFor("nothing after the session") { data.song.value == null && data.calls.value.isEmpty() }
        } finally {
            scope.cancel()
        }

        assertTrue("the cards were made", cards.count { it != null } >= 3)
        assertNothingPersonalIn(cards.joinToString())
        assertNothingPersonalIn(logText)
        assertNothingPersonalIn(logcat.joinToString("\n"))
        assertTrue("the messages were logged by size", logText.split(AaMessageLine.OMITTED).size > 8)
        // The lines of #131 stay as they were.
        assertEquals(
            listOf("call status: none", "call status: IN_CALL, INCOMING", "call status: unreadable (30B)", "call status: ON_HOLD, IN_CALL"),
            lines("call status: ").distinct(),
        )
        assertEquals(
            listOf(
                "media status: PLAYING (app=Tunebox, at 30 s)", "media status: STOPPED (app=Tunebox, at 0 s)",
                "media status: PLAYING (app=Tunebox, at 0 s)", "media status: unreadable (2B)",
            ),
            lines("media status: ").distinct(),
        )
    }
}
