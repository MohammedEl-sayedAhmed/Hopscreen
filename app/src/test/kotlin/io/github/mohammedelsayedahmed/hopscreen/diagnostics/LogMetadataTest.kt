package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.car.CarFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class LogMetadataTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun line(time: String, session: String, category: LogCategory, tag: String, message: String) =
        LogFormat.line(time, 1234, session, category, tag, message)

    private fun file(name: String, vararg lines: String) = File(tmp.root, name).apply { writeText(lines.joinToString("\n", postfix = "\n")) }

    private val facts = DeviceFacts("Xiaomi", "2107113SG", "12", 31, "13.2.6 (132600)", CarFacts("Geely", "Geely Emgrand", "SS11"))
    private val build = "build=0123456789 version=1.3.0 (7) branch=main built=2026-12-05T10:00:00Z type=debug"

    @Test
    fun `the scan finds the time range, the sessions and the crashed ones`() {
        val a = file(
            "a.log",
            line("2026-12-05T10:00:00.000", "aaaaaa", LogCategory.APP, "app", "session start"),
            line("2026-12-05T10:05:00.000", "aaaaaa", LogCategory.CAR, "car-session", "something"),
            "    an indented line of a trace, s=ffffff",
        )
        val b = file(
            "b.log",
            line("2026-12-05T11:00:00.000", "bbbbbb", LogCategory.APP, "app", "session start"),
            line("2026-12-05T11:01:00.000", "bbbbbb", LogCategory.ERROR, LogFormat.CRASH_TAG, "${LogFormat.CRASH_MARK}: java.lang.IllegalStateException on main"),
            line("2026-12-05T12:00:00.000", "cccccc", LogCategory.APP, "app", "session start"),
        )
        val scan = LogMetadata.scan(listOf(a, b))
        assertEquals(2, scan.files)
        assertEquals(a.length() + b.length(), scan.bytes)
        assertEquals("2026-12-05T10:00:00.000", scan.from)
        assertEquals("2026-12-05T12:00:00.000", scan.to)
        assertEquals(listOf("aaaaaa", "bbbbbb", "cccccc"), scan.sessions)
        assertEquals(listOf("bbbbbb"), scan.crashed)
    }

    @Test
    fun `the time range does not depend on the order of the files`() {
        val late = file("late.log", line("2026-12-05T12:00:00.000", "cccccc", LogCategory.APP, "app", "x"))
        val early = file("early.log", line("2026-12-05T10:00:00.000", "aaaaaa", LogCategory.APP, "app", "x"))
        val scan = LogMetadata.scan(listOf(late, early))
        assertEquals("2026-12-05T10:00:00.000", scan.from)
        assertEquals("2026-12-05T12:00:00.000", scan.to)
    }

    @Test
    fun `a line that only talks about a crash is not a crash mark`() {
        val f = file(
            "a.log",
            line("2026-12-05T10:00:00.000", "aaaaaa", LogCategory.ERROR, "app", "Previous run crashed -- carried forward from the crash marker:\n${LogFormat.CRASH_MARK}"),
            line("2026-12-05T10:00:01.000", "aaaaaa", LogCategory.ERROR, "app", "${LogFormat.CRASH_MARK}: not from the crash tag"),
            line("2026-12-05T10:00:02.000", "aaaaaa", LogCategory.APP, LogFormat.CRASH_TAG, "${LogFormat.CRASH_MARK}: wrong category"),
        )
        assertEquals(emptyList<String>(), LogMetadata.scan(listOf(f)).crashed)
    }

    @Test
    fun `an empty log folder scans to nothing`() {
        val scan = LogMetadata.scan(emptyList())
        assertEquals(LogScan(0, 0, null, null, emptyList(), emptyList()), scan)
    }

    @Test
    fun `the json carries every field, with a schema number`() {
        val scan = LogScan(2, 5000, "2026-12-05T10:00:00.000", "2026-12-05T12:00:00.000", listOf("aaaaaa", "bbbbbb"), listOf("bbbbbb"))
        val expected = """
            {
              "schema": 1,
              "build": "$build",
              "phone": {
                "maker": "Xiaomi",
                "model": "2107113SG"
              },
              "android": {
                "version": "12",
                "sdk": 31
              },
              "androidAuto": "13.2.6 (132600)",
              "car": {
                "make": "Geely",
                "name": "Geely Emgrand",
                "project": "SS11"
              },
              "logs": {
                "from": "2026-12-05T10:00:00.000",
                "to": "2026-12-05T12:00:00.000",
                "timeZone": "Africa/Cairo",
                "files": 2,
                "bytes": 5000
              },
              "sessions": ["aaaaaa", "bbbbbb"],
              "crashedSessions": ["bbbbbb"]
            }
        """.trimIndent() + "\n"
        assertEquals(expected, LogMetadata.json(build, facts, scan, "Africa/Cairo"))
    }

    @Test
    fun `unknown car, no Android Auto and no logs are written as plain words`() {
        val noCar = facts.copy(car = null, androidAuto = "not installed")
        val text = LogMetadata.json(build, noCar, LogMetadata.scan(emptyList()), "UTC")
        listOf(
            "\"androidAuto\": \"not installed\"", "\"make\": \"unknown\"", "\"name\": \"unknown\"", "\"project\": \"unknown\"",
            "\"from\": \"unknown\"", "\"sessions\": []", "\"crashedSessions\": []",
        ).forEach { assertTrue(it, text.contains(it)) }
    }

    @Test
    fun `a car with only a name has the other parts unknown`() {
        val text = LogMetadata.json(build, facts.copy(car = CarFacts(null, "Family car", null)), LogMetadata.scan(emptyList()), "UTC")
        assertTrue(text.contains("\"make\": \"unknown\""))
        assertTrue(text.contains("\"name\": \"Family car\""))
    }

    @Test
    fun `quotes, backslashes and control characters in a value are escaped`() {
        val odd = facts.copy(phoneModel = "A \"B\" \\ C\nD\u0001")
        val text = LogMetadata.json(build, odd, LogMetadata.scan(emptyList()), "UTC")
        assertTrue(text, text.contains("\"model\": \"A \\\"B\\\" \\\\ C\\nD\\u0001\""))
    }

    @Test
    fun `the zip holds the metadata file next to the logs and the readme`() {
        val log = file("hopscreen-1.log", line("2026-12-05T10:00:00.000", "aaaaaa", LogCategory.APP, "app", "x"))
        val zip = File(tmp.root, "out.zip")
        val meta = LogMetadata.json(build, facts, LogMetadata.scan(listOf(log)), "UTC")
        DiagnosticLogger.writeMaskedZip(listOf(log), zip, meta)
        ZipFile(zip).use { z ->
            assertEquals(listOf("hopscreen-1.log", "metadata.json", "README.txt"), z.entries().toList().map { it.name })
            assertEquals(meta, z.getInputStream(z.getEntry("metadata.json")).reader().readText())
            assertTrue(z.getInputStream(z.getEntry("README.txt")).reader().readText().contains("metadata.json"))
        }
    }

    @Test
    fun `the zip has no metadata entry when none is given`() {
        val log = file("hopscreen-1.log", "x")
        val zip = File(tmp.root, "out.zip")
        DiagnosticLogger.writeMaskedZip(listOf(log), zip)
        ZipFile(zip).use { assertNull(it.getEntry("metadata.json")) }
    }

    @Test
    fun `the metadata holds no unique id`() {
        val scan = LogScan(1, 10, "2026-12-05T10:00:00.000", "2026-12-05T10:00:01.000", listOf("aaaaaa"), emptyList())
        val text = LogMetadata.json(build, facts, scan, "Africa/Cairo")
        // The masker finds no ID, secret or hardware address in it.
        val masker = LogMasker()
        text.lines().forEach(masker::collect)
        assertEquals(0, masker.size)
        assertFalse(Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}").containsMatchIn(text))
    }
}
