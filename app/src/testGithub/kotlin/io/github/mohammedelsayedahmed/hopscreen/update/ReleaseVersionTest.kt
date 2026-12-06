package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.versioning.VersionScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionTest {

    private fun entry(tag: String) = ReleaseEntry(tag, draft = false, prerelease = ReleaseVersion.parse(tag)?.preview != null, htmlUrl = "https://example.invalid/$tag", apkUrl = null)

    /** The one not-newer rule is [chooseOffer]: a one-entry list on the Preview channel, so a preview tag can count. */
    private fun offered(latest: String, installed: String) = chooseOffer(listOf(entry(latest)), UpdateChannel.PREVIEW, installed) != null

    private fun notOffered(latest: String, installed: String) = !offered(latest, installed)

    @Test
    fun `a newer release is offered`() {
        assertTrue(offered("1.0.1", "1.0.0"))
        assertTrue(offered("1.1.0", "1.0.9"))
        assertTrue(offered("2.0.0", "1.99.99"))
    }

    @Test
    fun `an older release is not offered`() {
        assertTrue(notOffered("0.9.0", "1.0.0"))
        assertTrue(notOffered("1.0.0", "1.0.1"))
        assertTrue(notOffered("1.9.9", "2.0.0"))
    }

    @Test
    fun `the same release is not offered`() {
        assertTrue(notOffered("1.0.0", "1.0.0"))
        assertTrue(notOffered("v1.0.0", "1.0.0"))
        assertTrue(notOffered("v1.0.1-preview.7", "1.0.1-preview.7"))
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
        assertTrue(notOffered("1.9.9", "1.10.0"))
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
        assertTrue(notOffered("1.0.1-preview.7", "1.0.1"))
        assertTrue(notOffered("1.0.1-preview.7", "1.0.1-preview.8"))
    }

    @Test
    fun `a name that is not a version does not parse`() {
        listOf(
            "", "v", "1", "1.0", "v1.0", "1.0.0.0", "1.a.0", "1.0.0-beta", "1.0.0-preview", "1.0.0-preview.", "1.0.0-preview.x",
            "1.0.0-preview.1.2", "1.0.0+5", "V1.0.0", "vv1.0.0", "-1.0.0", "1.-1.0", "latest", "99999999999.0.0", "1.0.0-preview.99999999999",
        ).forEach { assertNull("'$it' must not parse", ReleaseVersion.parse(it)) }
    }

    @Test
    fun `an unparseable tag or installed name is not an update and the log says why`() {
        val tagReasons = mutableListOf<String>()
        assertNull(chooseOffer(listOf(entry("nightly")), UpdateChannel.PREVIEW, "1.0.0") { tagReasons += it })
        assertEquals(1, tagReasons.size)
        val installedReasons = mutableListOf<String>()
        assertNull(chooseOffer(listOf(entry("1.0.1")), UpdateChannel.PREVIEW, "dev") { installedReasons += it })
        assertTrue(installedReasons.single().contains("'dev'"))
    }

    @Test
    fun `the reason for an older release names both versions`() {
        val reasons = mutableListOf<String>()
        chooseOffer(listOf(entry("0.9.0")), UpdateChannel.STABLE, "1.0.0") { reasons += it }
        assertTrue(reasons.single().contains("0.9.0") && reasons.single().contains("1.0.0"))
    }

    // ReleaseVersion (app, lenient) and VersionScheme (build, strict) read one format. These tests keep them in step.

    private val accepted = listOf(
        "1.0.0", "1.0.1", "1.2.3", "1.0.99", "1.99.99", "2.0.0", "10.0.0", "1.0.1-preview.1", "1.0.1-preview.7", "1.0.1-preview.98",
        "1.2.4-preview.50", "2099.99.99-preview.98",
    )

    @Test
    fun `every name that the build scheme accepts is read by the app`() {
        accepted.forEach { assertNotNull("'$it' must parse", ReleaseVersion.parse(it)) }
    }

    @Test
    fun `the app orders versions like the build orders their codes`() {
        for (a in accepted) for (b in accepted) {
            val byCode = VersionScheme.codeOf(a).compareTo(VersionScheme.codeOf(b))
            val byApp = ReleaseVersion.parse(a)!!.compareTo(ReleaseVersion.parse(b)!!)
            assertEquals("$a vs $b", byCode.coerceIn(-1, 1), byApp.coerceIn(-1, 1))
        }
    }

    @Test
    fun `a name of another shape is rejected by the build scheme and by the app`() {
        listOf("", "1", "1.0", "1.0.0.0", "1.a.0", "1.0.0-beta", "1.0.0+5", "1.0.1-preview", "1.0.1-preview.", "1.0.1-preview.x", "1.0.1-rc.1", "1.0.1-Preview.1")
            .forEach { name ->
                assertNull("'$name' must not parse in the app", ReleaseVersion.parse(name))
                assertTrue("'$name' must be rejected by the build", runCatching { VersionScheme.codeOf(name) }.isFailure)
            }
    }

    @Test
    fun `the app reads more shapes than the build scheme does`() {
        // ReleaseVersion is the lenient parser. It also reads a leading v (release tags have one), trims spaces, reads leading zeros
        // and preview 0, and has no limit of 98 on the preview number, of 99 on MINOR and PATCH, or of 2099 on MAJOR (the Play limit). VersionScheme refuses all of these.
        // The build refuses them, so no release has such a name. The app is not the gate for a build, only a reader of tags.
        listOf("v1.0.0", " 1.0.0 ", "01.0.0", "1.0.1-preview.0", "1.0.1-preview.99", "1.100.0", "1.0.100", "2100.0.0", "2101.0.0").forEach { name ->
            assertNotNull("'$name' parses in the app", ReleaseVersion.parse(name))
            assertTrue("'$name' is refused by the build", runCatching { VersionScheme.codeOf(name) }.isFailure)
        }
    }
}
