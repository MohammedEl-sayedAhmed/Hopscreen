package io.github.mohammedelsayedahmed.hopscreen.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionTest {

    private fun offered(latest: String, installed: String) = judgeRelease(latest, installed) == UpdateVerdict.Newer

    @Test
    fun `a newer release is offered`() {
        assertTrue(offered("1.0.1", "1.0.0"))
        assertTrue(offered("1.1.0", "1.0.9"))
        assertTrue(offered("2.0.0", "1.99.99"))
    }

    @Test
    fun `an older release is not offered`() {
        assertTrue(judgeRelease("0.9.0", "1.0.0") is UpdateVerdict.NotNewer)
        assertTrue(judgeRelease("1.0.0", "1.0.1") is UpdateVerdict.NotNewer)
        assertTrue(judgeRelease("1.9.9", "2.0.0") is UpdateVerdict.NotNewer)
    }

    @Test
    fun `the same release is not offered`() {
        assertTrue(judgeRelease("1.0.0", "1.0.0") is UpdateVerdict.NotNewer)
        assertTrue(judgeRelease("v1.0.0", "1.0.0") is UpdateVerdict.NotNewer)
        assertTrue(judgeRelease("v1.0.1-preview.7", "1.0.1-preview.7") is UpdateVerdict.NotNewer)
    }

    @Test
    fun `a leading v is ignored`() {
        assertEquals(ReleaseVersion.parse("1.2.3"), ReleaseVersion.parse("v1.2.3"))
        assertTrue(offered("v1.0.1", "1.0.0"))
    }

    @Test
    fun `numbers compare as numbers, not as text`() {
        assertTrue(offered("1.10.0", "1.9.9"))
        assertTrue(offered("1.0.10", "1.0.9"))
        assertTrue(offered("10.0.0", "9.0.0"))
        assertTrue(judgeRelease("1.9.9", "1.10.0") is UpdateVerdict.NotNewer)
    }

    @Test
    fun `previews sort between the earlier and the final release`() {
        val ordered = listOf("1.0.0", "1.0.1-preview.7", "1.0.1-preview.8", "1.0.1-preview.10", "1.0.1", "1.0.2-preview.1")
        val versions = ordered.map { ReleaseVersion.parse(it)!! }
        assertEquals(versions, versions.shuffled(java.util.Random(7)).sorted())
        for (i in versions.indices) for (j in versions.indices) {
            assertEquals("${ordered[i]} vs ${ordered[j]}", i.compareTo(j), versions[i].compareTo(versions[j]).coerceIn(-1, 1))
        }
    }

    @Test
    fun `an installed release is updated by a preview of a later version only`() {
        assertTrue(offered("1.0.1-preview.7", "1.0.0"))
        assertTrue(offered("1.0.1-preview.8", "1.0.1-preview.7"))
        assertTrue(offered("1.0.1", "1.0.1-preview.8"))
        assertTrue(judgeRelease("1.0.1-preview.7", "1.0.1") is UpdateVerdict.NotNewer)
        assertTrue(judgeRelease("1.0.1-preview.7", "1.0.1-preview.8") is UpdateVerdict.NotNewer)
    }

    @Test
    fun `a name that is not a version does not parse`() {
        listOf(
            "", "v", "1", "1.0", "v1.0", "1.0.0.0", "1.a.0", "1.0.0-beta", "1.0.0-preview", "1.0.0-preview.", "1.0.0-preview.x",
            "1.0.0-preview.1.2", "1.0.0+5", "V1.0.0", "vv1.0.0", "-1.0.0", "1.-1.0", "latest", "99999999999.0.0", "1.0.0-preview.99999999999",
        ).forEach { assertNull("'$it' must not parse", ReleaseVersion.parse(it)) }
    }

    @Test
    fun `an unparseable tag is not an update and the verdict says why`() {
        val tag = judgeRelease("nightly", "1.0.0")
        assertTrue(tag is UpdateVerdict.Unparseable)
        assertTrue((tag as UpdateVerdict.Unparseable).reason.contains("'nightly'"))
        val installed = judgeRelease("1.0.1", "dev")
        assertTrue(installed is UpdateVerdict.Unparseable)
        assertTrue((installed as UpdateVerdict.Unparseable).reason.contains("'dev'"))
    }

    @Test
    fun `the reason for an older release names both versions`() {
        val verdict = judgeRelease("0.9.0", "1.0.0") as UpdateVerdict.NotNewer
        assertTrue(verdict.reason.contains("0.9.0") && verdict.reason.contains("1.0.0"))
    }
}
