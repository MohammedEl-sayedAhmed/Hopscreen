package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.Context
import android.util.Log
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import java.io.EOFException
import java.io.File
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean

class AaSessionEndTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val lines = ArrayList<String>()
    private val failures = ArrayList<Exception>()
    private val end = AaSessionEnd({ lines += it }, { failures += it })

    @Test
    fun `a connection that closes after the stop is one line and no failure`() {
        end.ended(EOFException(), stopped = true)
        end.ended(SocketException("Socket closed"), stopped = true)
        end.settle(stopped = true)
        assertEquals(
            listOf("EOFException", "SocketException").map { "session ended with the stop: connection closed ($it)" },
            lines,
        )
        assertEquals(emptyList<Exception>(), failures)
    }

    @Test
    fun `a connection that closes just before the stop is one line and no failure`() {
        end.ended(EOFException(), stopped = false)
        assertEquals("nothing is logged before the outcome is known", 0, lines.size + failures.size)
        end.settle(stopped = true)
        end.settle(stopped = true)
        assertEquals(1, lines.size)
        assertEquals(emptyList<Exception>(), failures)
    }

    @Test
    fun `a connection that closes with no stop is a failure`() {
        val e = EOFException()
        end.ended(e, stopped = false)
        end.settle(stopped = false)
        end.settle(stopped = true)
        assertEquals(listOf<Exception>(e), failures)
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `every other exception is a failure at once, also after a stop`() {
        val reset = SocketException("Connection reset")
        val bug = IllegalStateException("made up")
        end.ended(reset, stopped = false)
        end.ended(bug, stopped = true)
        assertEquals(listOf(reset, bug), failures)
        assertEquals(emptyList<String>(), lines)
    }

    /**
     * The real session loop, against a server that closes the connection at once, as Android Auto does at a cable pull.
     * It runs on the test's own thread, because a static mock of `Log` holds for one thread only.
     */
    private fun logOfClosedSession(stop: Boolean): List<String> {
        val dir = tmp.newFolder()
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(dir)
        File(dir, "aa").mkdirs()
        listOf("headunit.crt", "headunit.key").forEach { File("src/main/assets/aa/$it").copyTo(File(dir, "aa/$it")) }
        DiagnosticLogger.clearAll(context)
        ServerSocket(0).use { server ->
            val probe = AaSessionProbe(context, AaSessionProbe.Config(port = server.localPort, maxAttempts = 1, retryDelayMs = 1_000))
            val running = AaSessionProbe::class.java.getDeclaredField("running").apply { isAccessible = true }
            (running.get(probe) as AtomicBoolean).set(true)
            val androidAuto = Thread {
                server.accept().use { it.getInputStream().read(ByteArray(64)) }
                Thread.sleep(200)
                if (stop) probe.stop()
            }.apply { start() }
            mockStatic(Log::class.java).use {
                AaSessionProbe::class.java.getDeclaredMethod("run").apply { isAccessible = true }.invoke(probe)
            }
            androidAuto.join()
        }
        return DiagnosticLogger(context, "test").latestLogFile().readLines()
    }

    @Test
    fun `the session loop logs a stop just after the close as a normal end`() {
        val log = logOfClosedSession(stop = true)
        assertEquals(log.joinToString("\n"), 1, log.count { "session ended with the stop: connection closed (EOFException)" in it })
        assertTrue(log.joinToString("\n"), log.none { " ERROR " in it })
    }

    @Test
    fun `the session loop logs a close with no stop as an error`() {
        val log = logOfClosedSession(stop = false)
        assertEquals(log.joinToString("\n"), 1, log.count { " ERROR " in it && "failed: EOFException" in it })
    }
}
