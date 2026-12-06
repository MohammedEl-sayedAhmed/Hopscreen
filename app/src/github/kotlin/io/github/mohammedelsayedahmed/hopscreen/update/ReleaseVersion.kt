package io.github.mohammedelsayedahmed.hopscreen.update

/**
 * A release version as the update check reads it: `MAJOR.MINOR.PATCH`, with an optional
 * `-preview.N` suffix and an optional leading `v`. A preview sorts below the same version without
 * the suffix, so 1.0.0 < 1.0.1-preview.7 < 1.0.1-preview.8 < 1.0.1. Plain Kotlin, no Android types.
 */
internal data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int, val preview: Int?) : Comparable<ReleaseVersion> {

    override fun compareTo(other: ReleaseVersion): Int {
        val core = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
        if (core != 0) return core
        // No suffix is the final release, which is above every preview of the same version.
        return when {
            preview == null && other.preview == null -> 0
            preview == null -> 1
            other.preview == null -> -1
            else -> preview.compareTo(other.preview)
        }
    }

    companion object {
        private val FORMAT = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-preview\.(\d+))?""")

        /** The version in [name], or null if [name] is not in the format above. */
        fun parse(name: String): ReleaseVersion? {
            val match = FORMAT.matchEntire(name.trim()) ?: return null
            val numbers = match.groupValues.drop(1).map { if (it.isEmpty()) null else it.toIntOrNull() ?: return null }
            return ReleaseVersion(numbers[0]!!, numbers[1]!!, numbers[2]!!, numbers[3])
        }
    }
}

/** Why a release is or is not offered as an update. */
internal sealed interface UpdateVerdict {
    data object Newer : UpdateVerdict
    data class NotNewer(val reason: String) : UpdateVerdict
    data class Unparseable(val reason: String) : UpdateVerdict
}

/** Offers [latestTag] only if it is strictly newer than [installedName]. Never throws. */
internal fun judgeRelease(latestTag: String, installedName: String): UpdateVerdict {
    val latest = ReleaseVersion.parse(latestTag) ?: return UpdateVerdict.Unparseable("release tag '$latestTag' is not a version")
    val installed = ReleaseVersion.parse(installedName) ?: return UpdateVerdict.Unparseable("installed version '$installedName' is not a version")
    return if (latest > installed) UpdateVerdict.Newer
    else UpdateVerdict.NotNewer("release $latestTag is not newer than installed $installedName")
}
