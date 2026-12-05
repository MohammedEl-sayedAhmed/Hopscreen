package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class LogFormatTest {

    @Test
    fun `a line has wall time, seconds since start, session, category and tag`() {
        val line = LogFormat.line("2026-12-05T10:00:00.000", 83_042, "a1b2c3", LogCategory.UI, "ui", "tap home.connect_wireless")
        assertEquals("2026-12-05T10:00:00.000 +83.042 s=a1b2c3 UI      [ui] tap home.connect_wireless", line)
    }

    @Test
    fun `the seconds keep three digits`() {
        val line = LogFormat.line("t", 5, "s", LogCategory.CAR, "car-session", "x")
        assertEquals("t +0.005 s=s CAR     [car-session] x", line)
    }

    @Test
    fun `the next lines of a long message are indented, so each event starts at column 0`() {
        val line = LogFormat.line("t", 0, "s", LogCategory.ERROR, "app", "FATAL\nat a.b()\nat c.d()")
        assertEquals("t +0.000 s=s ERROR   [app] FATAL\n    at a.b()\n    at c.d()", line)
    }

    @Test
    fun `old tags get a category`() {
        assertEquals(LogCategory.AUDIO, LogFormat.categoryFor("aa-audio"))
        assertEquals(LogCategory.TOUCH, LogFormat.categoryFor("aa-touch"))
        assertEquals(LogCategory.AA, LogFormat.categoryFor("aa-session"))
        assertEquals(LogCategory.CAR, LogFormat.categoryFor("car-session"))
        assertEquals(LogCategory.VIDEO, LogFormat.categoryFor("car-display"))
        assertEquals(LogCategory.LINK, LogFormat.categoryFor("wireless"))
        assertEquals(LogCategory.SETTING, LogFormat.categoryFor("car-profiles"))
        assertEquals(LogCategory.SYSTEM, LogFormat.categoryFor("phone"))
        assertEquals(LogCategory.APP, LogFormat.categoryFor("update-checker"))
    }

    @Test
    fun `a bare carriage return cannot start a line, so a value cannot fake a crash mark or a time line`() {
        val fake = "2026-12-05T10:00:00.000 +1.000 s=aaaaaa ERROR   [crash] ${LogFormat.CRASH_MARK}: fake"
        val line = LogFormat.line("2026-12-05T10:00:05.000", 5000, "bbbbbb", LogCategory.APP, "app", "value\r$fake\r\nmore\nend")
        assertFalse(line.contains('\r'))
        val parts = line.lines()
        assertEquals(4, parts.size)
        parts.drop(1).forEach { assertTrue(it, it.startsWith("    ")) }
        assertEquals(null, parts.drop(1).firstNotNullOfOrNull { LogFormat.crashedSession(it) })
        assertEquals(null, parts.drop(1).firstNotNullOfOrNull { LogFormat.timeAndSession(it) })
    }
}

