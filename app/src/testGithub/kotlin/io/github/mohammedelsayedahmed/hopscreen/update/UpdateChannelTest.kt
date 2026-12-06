package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import io.github.mohammedelsayedahmed.hopscreen.settings.setUpdateChannel
import io.github.mohammedelsayedahmed.hopscreen.settings.updateChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which release each channel offers (#87), from release lists in the shape of GitHub's `GET /releases`. */
class UpdateChannelTest {

    /** One entry as GitHub sends it, cut to the fields that matter. */
    private fun release(tag: String, draft: Boolean = false, prerelease: Boolean = false, apk: Boolean = true): String {
        val assets = if (apk) {
            """[{"name":"Hopscreen-$tag.apk","browser_download_url":"https://example.invalid/dl/$tag/Hopscreen.apk","size":1234},
               {"name":"checksums.txt","browser_download_url":"https://example.invalid/dl/$tag/checksums.txt"}]"""
        } else {
            "[]"
        }
        return """{"tag_name":"$tag","name":"Hopscreen $tag","draft":$draft,"prerelease":$prerelease,
            "html_url":"https://example.invalid/releases/tag/$tag","assets":$assets}"""
    }

    private fun list(vararg entries: String) = parseReleases(entries.joinToString(prefix = "[", postfix = "]", separator = ","))

    private fun offered(releases: List<ReleaseEntry>, channel: UpdateChannel, installed: String): String? =
        chooseOffer(releases, channel, installed)?.release?.tag

    @Test
    fun `the default channel is Stable`() {
        assertEquals(UpdateChannel.STABLE, AppSettings.updateChannel(FakeSharedPreferences().context()))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.fromStored(null))
    }

    @Test
    fun `a stored channel is read back and an unknown stored value is Stable`() {
        assertEquals(UpdateChannel.PREVIEW, AppSettings.updateChannel(FakeSharedPreferences(mapOf("update_channel" to "preview")).context()))
        assertEquals(UpdateChannel.STABLE, AppSettings.updateChannel(FakeSharedPreferences(mapOf("update_channel" to "nightly")).context()))
        assertEquals("stable", UpdateChannel.STABLE.stored)
        assertEquals("preview", UpdateChannel.PREVIEW.stored)
    }

    @Test
    fun `the release list is read in the real shape`() {
        val releases = list(release("v1.0.1"), release("v1.0.1-preview.2", prerelease = true, apk = false))
        assertEquals(2, releases.size)
        assertEquals("v1.0.1", releases[0].tag)
        assertEquals("https://example.invalid/dl/v1.0.1/Hopscreen.apk", releases[0].apkUrl)
        assertEquals("https://example.invalid/releases/tag/v1.0.1", releases[0].htmlUrl)
        assertTrue(releases[1].prerelease)
        assertNull(releases[1].apkUrl)
    }

    @Test
    fun `drafts are skipped on both channels`() {
        val releases = list(release("v1.2.0", draft = true), release("v1.1.0-preview.1", draft = true, prerelease = true), release("v1.0.5"))
        assertEquals("v1.0.5", offered(releases, UpdateChannel.STABLE, "1.0.0"))
        assertEquals("v1.0.5", offered(releases, UpdateChannel.PREVIEW, "1.0.0"))
    }

    @Test
    fun `a pre-release counts only on Preview`() {
        val releases = list(release("v1.0.1-preview.3", prerelease = true), release("v1.0.0"))
        assertNull(offered(releases, UpdateChannel.STABLE, "1.0.0"))
        assertEquals("v1.0.1-preview.3", offered(releases, UpdateChannel.PREVIEW, "1.0.0"))
    }

    @Test
    fun `Stable ignores a preview tag even if GitHub does not flag it`() {
        val releases = list(release("v1.0.1-preview.3", prerelease = false))
        assertNull(offered(releases, UpdateChannel.STABLE, "1.0.0"))
    }

    @Test
    fun `the newest build wins whatever the list order`() {
        val releases = list(
            release("v1.0.1-preview.1", prerelease = true),
            release("v1.0.1-preview.10", prerelease = true),
            release("v1.0.1-preview.9", prerelease = true),
            release("v1.0.2"),
            release("v1.0.1"),
        )
        assertEquals("v1.0.2", offered(releases.reversed(), UpdateChannel.STABLE, "1.0.0"))
        assertEquals("v1.0.2", offered(releases, UpdateChannel.STABLE, "1.0.0"))
        val previews = releases.filter { it.prerelease }
        assertEquals("v1.0.1-preview.10", offered(previews, UpdateChannel.PREVIEW, "1.0.0"))
        assertEquals("v1.0.1-preview.10", offered(previews.reversed(), UpdateChannel.PREVIEW, "1.0.0"))
    }

    @Test
    fun `Preview with a newer stable than the newest preview offers the stable`() {
        val releases = list(release("v1.0.1-preview.4", prerelease = true), release("v1.0.1"), release("v1.0.0"))
        val offer = chooseOffer(releases, UpdateChannel.PREVIEW, "1.0.0")
        assertEquals("v1.0.1", offer?.release?.tag)
        assertEquals(false, offer?.isPreview)
    }

    @Test
    fun `Preview offers the newest preview when it is above the stable`() {
        val releases = list(release("v1.0.1"), release("v1.0.2-preview.1", prerelease = true))
        val offer = chooseOffer(releases, UpdateChannel.PREVIEW, "1.0.1")
        assertEquals("v1.0.2-preview.1", offer?.release?.tag)
        assertEquals(true, offer?.isPreview)
        assertEquals("1.0.2-preview.1", offer?.versionText)
    }

    @Test
    fun `an equal or older build is never offered`() {
        val releases = list(release("v1.0.0"), release("v0.9.0"), release("v1.0.1-preview.2", prerelease = true))
        assertNull(offered(releases, UpdateChannel.STABLE, "1.0.0"))
        assertNull(offered(releases, UpdateChannel.STABLE, "1.5.0"))
        assertNull(offered(releases, UpdateChannel.PREVIEW, "1.0.1-preview.2"))
        assertNull(offered(releases, UpdateChannel.PREVIEW, "1.0.1"))
    }

    @Test
    fun `an installed preview is moved up to a newer preview or to its stable release`() {
        val releases = list(release("v1.0.1-preview.3", prerelease = true), release("v1.0.1-preview.4", prerelease = true))
        assertEquals("v1.0.1-preview.4", offered(releases, UpdateChannel.PREVIEW, "1.0.1-preview.3"))
        assertNull(offered(releases, UpdateChannel.STABLE, "1.0.1-preview.3"))
        // Going back to Stable keeps the preview until a newer stable release: 1.0.1 is above preview.3.
        assertEquals("v1.0.1", offered(list(release("v1.0.1")), UpdateChannel.STABLE, "1.0.1-preview.3"))
    }

    /** The real list on GitHub today: one pre-release with an APK, and the stable 1.0.0. */
    private fun liveList() = list(release("v1.0.1-preview.3", prerelease = true), release("v1.0.0"))

    @Test
    fun `an installed preview gets no offer on Stable because the stable release is older`() {
        val reasons = mutableListOf<String>()
        assertNull(chooseOffer(liveList(), UpdateChannel.STABLE, "1.0.1-preview.3") { reasons += it })
        assertEquals(1, reasons.size)
        assertTrue(reasons[0].contains("v1.0.0 is not newer"))
    }

    @Test
    fun `an installed preview gets no offer on Preview when it is already the newest`() {
        val reasons = mutableListOf<String>()
        assertNull(chooseOffer(liveList(), UpdateChannel.PREVIEW, "1.0.1-preview.3") { reasons += it })
        assertEquals(1, reasons.size)
        assertTrue(reasons[0].contains("v1.0.1-preview.3 is not newer"))
    }

    @Test
    fun `the real list gives a phone on 1_0_0 the preview only on Preview`() {
        assertNull(offered(liveList(), UpdateChannel.STABLE, "1.0.0"))
        assertEquals("v1.0.1-preview.3", offered(liveList(), UpdateChannel.PREVIEW, "1.0.0"))
    }

    @Test
    fun `an offer with neither an APK nor a page has no target`() {
        val noPage = """[{"tag_name":"v1.0.1","draft":false,"prerelease":false,"assets":[]}]"""
        assertEquals(false, chooseOffer(parseReleases(noPage), UpdateChannel.STABLE, "1.0.0")?.hasTarget)
        assertEquals(true, chooseOffer(list(release("v1.0.1", apk = false)), UpdateChannel.STABLE, "1.0.0")?.hasTarget)
        assertEquals(true, chooseOffer(list(release("v1.0.1")), UpdateChannel.STABLE, "1.0.0")?.hasTarget)
    }

    @Test
    fun `a tag that is not a version is skipped and an empty list offers nothing`() {
        val releases = list(release("nightly"), release("v1.0.1"))
        assertEquals("v1.0.1", offered(releases, UpdateChannel.STABLE, "1.0.0"))
        assertNull(offered(emptyList(), UpdateChannel.PREVIEW, "1.0.0"))
        assertNull(offered(list(release("v1.0.1")), UpdateChannel.PREVIEW, "dev-build"))
    }

    @Test
    fun `the reason is logged when nothing is offered`() {
        val reasons = mutableListOf<String>()
        chooseOffer(list(release("v1.0.0")), UpdateChannel.STABLE, "1.0.0") { reasons += it }
        assertEquals(1, reasons.size)
        assertTrue(reasons[0].contains("not newer"))
    }

    @Test
    fun `a release with no APK is still offered so the page can open`() {
        val offer = chooseOffer(list(release("v1.0.1", apk = false)), UpdateChannel.STABLE, "1.0.0")
        assertEquals("v1.0.1", offer?.release?.tag)
        assertNull(offer?.release?.apkUrl)
    }
}
