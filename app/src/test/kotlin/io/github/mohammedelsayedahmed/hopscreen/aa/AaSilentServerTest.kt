package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.Context
import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** The real session loop against a local server, with short limits (#216). */
class AaSilentServerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val connections = AtomicInteger()

    /** One value for each call of `onGaveUp`: true for a silent server. */
    private val gaveUp = ArrayList<Boolean>()

    /** A version answer: control channel, plain, 8 bytes, version 1.7, status 0. */
    private val versionAnswer = byteArrayOf(0, 3, 0, 8, 0, 2, 0, 1, 0, 7, 0, 0)

    /** Runs the loop on the test's own thread, because a static mock of `Log` holds for one thread only. */
    private fun runLoop(wasLive: Boolean = false, runs: Int = 1, serve: (Socket) -> Unit) {
        val dir = tmp.newFolder()
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(dir)
        File(dir, "aa").mkdirs()
        listOf("headunit.crt", "headunit.key").forEach { File("src/main/assets/aa/$it").copyTo(File(dir, "aa/$it")) }
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            Thread {
                runCatching {
                    while (true) {
                        val socket = server.accept()
                        connections.incrementAndGet()
                        socket.use { runCatching { serve(it) } }
                    }
                }
            }.apply { isDaemon = true }.start()
            val probe = AaSessionProbe(
                context,
                AaSessionProbe.Config(
                    port = server.localPort, versionTimeoutMs = 400, readTimeoutMs = 1_200, maxAttempts = 3, retryDelayMs = 20,
                ),
            )
            probe.onGaveUp = { gaveUp += it }
            field("everEstablished").setBoolean(probe, wasLive)
            mockStatic(Log::class.java).use {
                repeat(runs) {
                    (field("running").get(probe) as AtomicBoolean).set(true)
                    AaSessionProbe::class.java.getDeclaredMethod("run").apply { isAccessible = true }.invoke(probe)
                }
            }
        }
    }

    private fun field(name: String) = AaSessionProbe::class.java.getDeclaredField(name).apply { isAccessible = true }

    /** Reads until the app closes the connection. */
    private fun Socket.readToEnd() {
        val buffer = ByteArray(1024)
        while (getInputStream().read(buffer) >= 0) Unit
    }

    @Test(timeout = 20_000)
    fun `a server that never answers gets one try`() {
        runLoop { it.readToEnd() }
        assertEquals("tries", 1, connections.get())
        assertEquals("one call, for a silent server", listOf(true), gaveUp)
    }

    @Test(timeout = 20_000)
    fun `a server that goes silent after a live session gets one try too`() {
        runLoop(wasLive = true) { it.readToEnd() }
        assertEquals("tries", 1, connections.get())
        assertEquals("one call, for a silent server", listOf(true), gaveUp)
    }

    @Test(timeout = 20_000)
    fun `after the version answer the long limit holds and all tries are used`() {
        val waits = ArrayList<Long>()
        runLoop {
            it.getInputStream().read(ByteArray(64))
            Thread.sleep(100)
            it.getOutputStream().write(versionAnswer)
            val answered = System.nanoTime()
            it.readToEnd()
            synchronized(waits) { waits += (System.nanoTime() - answered) / 1_000_000 }
        }
        assertEquals("tries", 3, connections.get())
        assertEquals(listOf(false), gaveUp)
        synchronized(waits) { assertTrue("waits after the answer: $waits", waits.isNotEmpty() && waits.all { it >= 1_000 }) }
    }

    @Test(timeout = 20_000)
    fun `a server that closes the connection gets all tries`() {
        runLoop { it.getInputStream().read(ByteArray(64)) }
        assertEquals("tries", 3, connections.get())
        assertEquals(listOf(false), gaveUp)
    }

    @Test(timeout = 20_000)
    fun `a second run of the same session starts with no silent server`() {
        runLoop(runs = 2) { if (connections.get() == 1) it.readToEnd() else it.getInputStream().read(ByteArray(64)) }
        assertEquals("one try, then three", 4, connections.get())
        assertEquals(listOf(true, false), gaveUp)
    }

    @Test
    fun `the limits of the app`() {
        assertEquals(5_000, AaSessionProbe.Config().versionTimeoutMs)
        assertEquals(15_000, AaSessionProbe.Config().readTimeoutMs)
    }
}
