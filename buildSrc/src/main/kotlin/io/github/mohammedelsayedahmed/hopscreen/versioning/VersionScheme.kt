package io.github.mohammedelsayedahmed.hopscreen.versioning

/**
 * The version scheme of AgDR-0006. The build script and the unit tests both use this file, so a
 * test checks the same code that the build runs. Keep it free of Gradle and Android types: the
 * app's unit tests compile it as a plain source file.
 */
object VersionScheme {
    /** The most that Google Play accepts as a versionCode. */
    const val PLAY_LIMIT = 2_100_000_000L

    private val format = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""")

    /**
     * versionCode = MAJOR * 10000 + MINOR * 100 + PATCH.
     * Throws [IllegalArgumentException] for a name that is not MAJOR.MINOR.PATCH, for MINOR or
     * PATCH above 99 (two versions would share one code), and for a code above [PLAY_LIMIT].
     */
    fun codeOf(name: String): Int {
        val m = format.matchEntire(name)
            ?: throw IllegalArgumentException("versionName '$name' is not MAJOR.MINOR.PATCH")
        val parts = m.destructured.toList().map {
            it.toLongOrNull() ?: throw IllegalArgumentException("versionName '$name' has a number that is too large")
        }
        val (major, minor, patch) = parts
        require(minor <= 99 && patch <= 99) { "versionName '$name': MINOR and PATCH must be 99 or lower" }
        // Check MAJOR first: a very large MAJOR makes major * 10000 overflow a Long.
        require(major <= PLAY_LIMIT / 10000) { "versionName '$name' gives a versionCode above the Play limit" }
        val code = major * 10000 + minor * 100 + patch
        require(code <= PLAY_LIMIT) { "versionName '$name' gives a versionCode above the Play limit" }
        return code.toInt()
    }
}
