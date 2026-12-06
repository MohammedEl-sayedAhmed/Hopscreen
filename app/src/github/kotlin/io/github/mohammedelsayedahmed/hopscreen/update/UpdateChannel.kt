package io.github.mohammedelsayedahmed.hopscreen.update

import org.json.JSONArray
import org.json.JSONObject

/**
 * Which builds the update check offers. Stored as text, so another channel can be added later.
 * An unknown or missing stored value reads as [STABLE].
 */
internal enum class UpdateChannel(val stored: String) {
    STABLE("stable"),
    PREVIEW("preview"),
    ;

    companion object {
        const val KEY = "update_channel"

        fun fromStored(value: String?): UpdateChannel = entries.firstOrNull { it.stored == value } ?: STABLE
    }
}

/** How many releases one request asks for. The release workflow prunes old previews, so the newest stable release stays inside. */
internal const val RELEASES_PAGE_SIZE = 50

/** One entry of GitHub's release list, with only the fields the update check uses. */
internal data class ReleaseEntry(
    val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val htmlUrl: String,
    /** The first `.apk` asset's direct download URL, or null if the release has none attached. */
    val apkUrl: String?,
    /** The size in bytes that GitHub reports for the APK asset, or null if it did not say. */
    val apkSize: Long? = null,
)

/** A release the check offers, with its parsed version. */
internal data class Offer(val release: ReleaseEntry, val version: ReleaseVersion) {
    val isPreview: Boolean get() = version.preview != null

    /** False if the release has neither an APK nor a page, so the user could do nothing with the offer. */
    val hasTarget: Boolean get() = release.apkUrl != null || release.htmlUrl.isNotEmpty()

    /** The version as shown to the user, without the leading `v`. */
    val versionText: String get() = release.tag.trim().removePrefix("v")
}

/** The releases in a `GET /releases` answer. An entry that is not an object with a tag is skipped. */
internal fun parseReleases(body: String): List<ReleaseEntry> {
    val array = JSONArray(body)
    return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::parseRelease) }
}

private fun parseRelease(json: JSONObject): ReleaseEntry? {
    val tag = json.optString("tag_name", "")
    if (tag.isEmpty()) return null
    return ReleaseEntry(
        tag = tag,
        draft = json.optBoolean("draft", false),
        prerelease = json.optBoolean("prerelease", false),
        htmlUrl = json.optString("html_url", ""),
        apkUrl = apkAssetUrl(json),
        apkSize = apkAsset(json)?.optLong("size", -1L)?.takeIf { it >= 0 },
    )
}

private fun apkAsset(release: JSONObject): JSONObject? {
    val assets = release.optJSONArray("assets") ?: return null
    for (i in 0 until assets.length()) {
        val asset = assets.optJSONObject(i) ?: continue
        if (asset.optString("name", "").endsWith(".apk")) return asset
    }
    return null
}

private fun apkAssetUrl(release: JSONObject): String? = apkAsset(release)?.optString("browser_download_url", "")?.ifEmpty { null }

/**
 * The release to offer, or null for no update. This is the one place for the not-newer rule. A draft
 * never counts. A pre-release counts only on [UpdateChannel.PREVIEW]. The newest build wins, and it is
 * offered only if it is strictly newer than [installedName]: an equal or older build is never
 * offered. A tag that is not a version is skipped (see [unreadableNewestTag]). [log] gets the reason when nothing is offered. Plain Kotlin, no Android types.
 */
internal fun chooseOffer(
    releases: List<ReleaseEntry>,
    channel: UpdateChannel,
    installedName: String,
    log: (String) -> Unit = {},
): Offer? {
    val installed = ReleaseVersion.parse(installedName)
        ?: return null.also { log("no update offered: installed version '$installedName' is not a version") }
    val candidates = releases.asSequence()
        .filter { !it.draft }
        .filter { channel == UpdateChannel.PREVIEW || !it.prerelease }
        .mapNotNull { release -> ReleaseVersion.parse(release.tag)?.let { Offer(release, it) } }
        // On Stable a tag with a preview suffix is not a final release, whatever GitHub's flag says.
        .filter { channel == UpdateChannel.PREVIEW || !it.isPreview }
        .toList()
    val newest = candidates.maxByOrNull { it.version }
        ?: return null.also { log("no update offered: no ${channel.stored} release found") }
    if (newest.version <= installed) {
        log("no update offered: newest ${channel.stored} release ${newest.release.tag} is not newer than installed $installedName")
        return null
    }
    return newest
}

/**
 * The tag of the newest release that this channel could offer when the app cannot read the tag as a
 * version, or null. "Newest" is the first entry of the list, which GitHub sorts newest first. The
 * manual check says so instead of "Already on the latest release", because the app cannot tell whether
 * that release is newer. An older entry with a strange tag is not reported.
 */
internal fun unreadableNewestTag(releases: List<ReleaseEntry>, channel: UpdateChannel): String? =
    releases.firstOrNull { !it.draft && (channel == UpdateChannel.PREVIEW || !it.prerelease) }
        ?.tag?.takeIf { ReleaseVersion.parse(it) == null }
