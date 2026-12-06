package io.github.mohammedelsayedahmed.hopscreen.versioning

/**
 * The version scheme of AgDR-0006, updated by AgDR-0009 for preview builds. The build script and the unit
 * tests both use this file, so a test checks the same code that the build runs. Keep it free of Gradle and
 * Android types: the app's unit tests compile it as a plain source file.
 */
object VersionScheme {
    /** The most that Google Play accepts as a versionCode. */
    const val PLAY_LIMIT = 2_100_000_000L

    /** The last two digits of the code of a stable release. */
    const val STABLE_N = 99

    /** The previews of one release are numbered from 1 up to this number. */
    const val MAX_PREVIEW_N = 98

    private val format =
        Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-preview\.([1-9]\d*))?""")

    /**
     * versionCode = MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N, where N is [STABLE_N] for a
     * name MAJOR.MINOR.PATCH and N from 1 to [MAX_PREVIEW_N] for MAJOR.MINOR.PATCH-preview.N.
     * Throws [IllegalArgumentException] for any other name, for MINOR or PATCH above 99 (two versions
     * would share one code), for N out of range, and for a code above [PLAY_LIMIT].
     */
    fun codeOf(name: String): Int {
        val m = format.matchEntire(name)
            ?: throw IllegalArgumentException(
                "versionName '$name' is not MAJOR.MINOR.PATCH or MAJOR.MINOR.PATCH-preview.N",
            )
        val (majorText, minorText, patchText, previewText) = m.destructured
        fun number(text: String) =
            text.toLongOrNull() ?: throw IllegalArgumentException("versionName '$name' has a number that is too large")
        val major = number(majorText)
        val minor = number(minorText)
        val patch = number(patchText)
        val n = if (previewText.isEmpty()) STABLE_N.toLong() else number(previewText)
        require(minor <= 99 && patch <= 99) { "versionName '$name': MINOR and PATCH must be 99 or lower" }
        require(n <= MAX_PREVIEW_N || previewText.isEmpty()) {
            "versionName '$name': the preview number must be from 1 to $MAX_PREVIEW_N"
        }
        // Check MAJOR first: a very large MAJOR makes major * 1,000,000 overflow a Long.
        require(major <= PLAY_LIMIT / 1_000_000) { "versionName '$name' gives a versionCode above the Play limit" }
        val code = major * 1_000_000 + minor * 10_000 + patch * 100 + n
        require(code <= PLAY_LIMIT) { "versionName '$name' gives a versionCode above the Play limit" }
        return code.toInt()
    }
}
