package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildIdentityTest {

    private val clean = BuildIdentity(
        versionName = "1.3.0", versionCode = 7, commit = "90f83230ec", branch = "main",
        builtAt = "2026-12-05T10:11:12Z", buildType = "debug", dirty = false, label = "",
    )

    private val base = "build=90f83230ec version=1.3.0 (7) branch=main built=2026-12-05T10:11:12Z type=debug"

    @Test
    fun `no label and not dirty - only the fixed fields`() {
        assertEquals(base, clean.line())
    }

    @Test
    fun `dirty build - the dirty mark follows the type`() {
        assertEquals("$base dirty", clean.copy(dirty = true).line())
    }

    @Test
    fun `label set - it ends the line in quotes`() {
        assertEquals("$base label=\"cartest-20261205e main+43+61\"", clean.copy(label = "cartest-20261205e main+43+61").line())
    }

    @Test
    fun `dirty build with a label - dirty comes before the label`() {
        assertEquals("$base dirty label=\"cartest\"", clean.copy(dirty = true, label = "cartest").line())
    }

    @Test
    fun `an empty or blank label is no label`() {
        assertEquals(base, clean.copy(label = "").line())
        assertEquals(base, clean.copy(label = " \t\n ").line())
        assertNull(clean.copy(label = "  ").aboutLabel())
    }

    @Test
    fun `a label with new lines, tabs and quotes stays on one line`() {
        val line = clean.copy(label = "first\nsecond\r\n\tthird \"quoted\"").line()
        assertFalse(line, line.contains('\n') || line.contains('\r') || line.contains('\t'))
        assertEquals("$base label=\"first second third 'quoted'\"", line)
    }

    @Test
    fun `a very long label is cut`() {
        val label = clean.copy(label = "x".repeat(500)).aboutLabel()!!
        assertEquals(100, label.length)
    }

    @Test
    fun `the file tag has the version and the commit, and dirty when it is`() {
        assertEquals("1.3.0-90f83230ec", clean.fileTag())
        assertEquals("1.3.0-90f83230ec-dirty", clean.copy(dirty = true).fileTag())
    }

    @Test
    fun `the file tag is safe in a file name`() {
        val tag = clean.copy(versionName = "1.3.0 beta/2:x").fileTag()
        assertEquals("1.3.0_beta_2_x-90f83230ec", tag)
        assertTrue(tag.matches(Regex("[A-Za-z0-9._+-]+")))
    }

    @Test
    fun `a build without git still has a line`() {
        val line = clean.copy(commit = "unknown", branch = "unknown", builtAt = "unknown").line()
        assertEquals("build=unknown version=1.3.0 (7) branch=unknown built=unknown type=debug", line)
    }

    @Test
    fun `the About screen shows the commit with dirty, and the label`() {
        assertEquals("90f83230ec", clean.aboutCommit())
        assertEquals("90f83230ec dirty", clean.copy(dirty = true).aboutCommit())
        assertNull(clean.aboutLabel())
        assertEquals("cartest", clean.copy(label = "cartest").aboutLabel())
    }

    @Test
    fun `the running build comes from BuildConfig and has a one-line build line`() {
        val line = BuildIdentity.current.line()
        assertTrue(line, line.startsWith("build="))
        assertFalse(line, line.contains('\n'))
    }

    @Test
    fun `only a nightly preview is a preview`() {
        assertTrue(clean.copy(versionName = "1.3.1-preview.4").isPreview)
        assertFalse(clean.isPreview)
    }
}
