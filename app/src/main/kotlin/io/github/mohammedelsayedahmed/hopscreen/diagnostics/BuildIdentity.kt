package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.BuildConfig

/**
 * Which build this is: the values Gradle wrote into BuildConfig. The formatting is kept free of
 * Android calls so it can be unit-tested; [current] is the build that is running.
 *
 * [builtAt] is the time of the commit in UTC, not the wall clock (see app/build.gradle.kts).
 * [label] is free text from `-PbuildLabel`; empty means no label.
 */
internal data class BuildIdentity(
    val versionName: String,
    val versionCode: Int,
    val commit: String,
    val branch: String,
    val builtAt: String,
    val buildType: String,
    val dirty: Boolean,
    val label: String,
) {

    /** The label on one line with no quotes, or null when it is empty. */
    private val cleanLabel: String?
        get() = label.map { if (it.isISOControl() || it.isWhitespace()) ' ' else if (it == '"') '\'' else it }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
            .take(MAX_LABEL_CHARS)
            .takeIf { it.isNotEmpty() }

    /**
     * The build line for the log, always one line:
     * `build=<commit> version=<name> (<code>) branch=<branch> built=<UTC time> type=<type>`, then
     * ` dirty` only when the build had changes that were not committed, then ` label="<text>"`
     * only when a label is set.
     */
    fun line(): String = buildString {
        append("build=$commit version=$versionName ($versionCode) branch=$branch built=$builtAt type=$buildType")
        if (dirty) append(" dirty")
        cleanLabel?.let { append(" label=\"$it\"") }
    }

    /** A nightly preview, as the preview workflow names it: `X.Y.Z-preview.N` (AgDR-0009). */
    val isPreview: Boolean get() = "-preview." in versionName

    /** `<version>-<commit>`, plus `-dirty`, safe in a file name: only letters, digits and `._+-`. */
    fun fileTag(): String = "$versionName-$commit${if (dirty) "-dirty" else ""}".replace(Regex("[^A-Za-z0-9._+-]"), "_")

    /** The commit for the About screen, with `dirty` after it when the build had uncommitted changes. */
    fun aboutCommit(): String = if (dirty) "$commit dirty" else commit

    /** The label for the About screen, or null when there is none. */
    fun aboutLabel(): String? = cleanLabel

    companion object {
        private const val MAX_LABEL_CHARS = 100

        /** The build that is running. */
        val current = BuildIdentity(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            commit = BuildConfig.GIT_SHA,
            branch = BuildConfig.GIT_BRANCH,
            builtAt = BuildConfig.BUILD_TIME,
            buildType = BuildConfig.BUILD_TYPE,
            dirty = BuildConfig.GIT_DIRTY,
            label = BuildConfig.BUILD_LABEL,
        )
    }
}
