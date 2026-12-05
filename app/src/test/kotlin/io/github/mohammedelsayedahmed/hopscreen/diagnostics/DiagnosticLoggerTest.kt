package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.File
import java.io.RandomAccessFile
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class DiagnosticLoggerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `lines from concurrent writers all reach the exported file in per-writer order`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(tmp.root)
        DiagnosticLogger.clearAll(context)

        val writers = (0 until 4).map { t ->
            Thread { DiagnosticLogger(context, "t$t").let { log -> repeat(500) { log.log("line $it") } } }
        }
        writers.forEach { it.start() }
        writers.forEach { it.join() }

        val lines = DiagnosticLogger(context, "export").latestLogFile().readLines()
        for (t in 0 until 4) {
            val mine = lines.filter { "[t$t] " in it }.map { it.substringAfter("line ").toInt() }
            assertEquals((0 until 500).toList(), mine)
        }
    }

    @Test
    fun `a new log file starts with the build line`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(tmp.root)
        DiagnosticLogger.clearAll(context)

        DiagnosticLogger(context, "t").log("first message")

        val lines = DiagnosticLogger(context, "export").latestLogFile().readLines()
        assertTrue(lines[0], lines[0].contains("[build] new log file ${BuildIdentity.current.line()}"))
        assertTrue(lines[1], lines[1].endsWith("[t] first message"))
    }

    private fun contextFor(dir: File): Context = mock(Context::class.java).also { `when`(it.getExternalFilesDir(null)).thenReturn(dir) }

    @Test
    fun `a crash leaves a crash mark in the log in the app's own storage`() {
        val context = contextFor(tmp.root)
        DiagnosticLogger.clearAll(context)
        val logger = DiagnosticLogger(context, "app")
        logger.log("before the crash")

        logger.crash("main", IllegalStateException("boom"))

        // No wait and no flush call by the test: crash() returns with both lines on disk.
        val files = File(tmp.root, "logs").listFiles().orEmpty().toList()
        assertEquals(1, files.size)
        val lines = files[0].readLines()
        assertTrue(lines.any { it.contains("[app] FATAL on main: java.lang.IllegalStateException: boom") })
        val mark = lines.single { LogFormat.crashedSession(it) != null }
        assertTrue(mark, mark.contains("${LogFormat.CRASH_MARK}: java.lang.IllegalStateException on main"))
        assertEquals(listOf(DiagnosticLogger.sessionId), LogMetadata.scan(files).crashed)
        // Nothing but the app's folder was touched.
        assertEquals(listOf("logs"), tmp.root.list().orEmpty().toList())
    }

    @Test
    fun `a session that did not crash has no crash mark`() {
        val context = contextFor(tmp.root)
        DiagnosticLogger.clearAll(context)
        DiagnosticLogger(context, "app").log("all fine")
        val files = DiagnosticLogger(context, "x").latestLogFile().let { listOf(it) }
        assertEquals(emptyList<String>(), LogMetadata.scan(files).crashed)
    }

    @Test
    fun `the limits are 4 MiB for a file and 64 MiB for all files`() {
        assertEquals(4L * 1024 * 1024, DiagnosticLogger.MAX_BYTES_PER_FILE)
        assertEquals(64L * 1024 * 1024, DiagnosticLogger.MAX_BYTES_TOTAL)
    }

    @Test
    fun `a file rolls over after 4 MiB`() {
        val context = contextFor(tmp.root)
        DiagnosticLogger.clearAll(context)
        val logger = DiagnosticLogger(context, "fill")
        val text = "x".repeat(1000)
        repeat(5300) { logger.log(text) }
        logger.latestLogFile()

        val files = File(tmp.root, "logs").listFiles().orEmpty()
        assertEquals(2, files.size)
        // A file may pass the limit by the one line that was being written.
        files.forEach { assertTrue("${it.name} ${it.length()}", it.length() <= DiagnosticLogger.MAX_BYTES_PER_FILE + 2000) }
    }

    @Test
    fun `the oldest files go so that the folder stays within 64 MiB, and the current one stays`() {
        val context = contextFor(tmp.root)
        DiagnosticLogger.clearAll(context)
        val dir = File(tmp.root, "logs").apply { mkdirs() }
        // 17 sparse files of 4 MiB are 68 MiB. Setting the length costs no disk space.
        val old = (1..17).map { n ->
            File(dir, "hopscreen-old-%02d.log".format(n)).also {
                RandomAccessFile(it, "rw").use { f -> f.setLength(DiagnosticLogger.MAX_BYTES_PER_FILE) }
                it.setLastModified(1_000_000L * n)
            }
        }

        DiagnosticLogger(context, "new").log("starts a new file, which trims the folder")
        val current = DiagnosticLogger(context, "new").latestLogFile()

        val left = dir.listFiles().orEmpty()
        // The new file may still grow to one full file, so the old files leave room for it.
        assertTrue(left.sumOf { it.length() } <= DiagnosticLogger.MAX_BYTES_TOTAL - DiagnosticLogger.MAX_BYTES_PER_FILE + current.length())
        assertTrue(current.exists())
        assertFalse(old[0].exists())
        assertFalse(old[1].exists())
        assertTrue(old[2].exists())
        assertTrue(old[16].exists())
    }
}

