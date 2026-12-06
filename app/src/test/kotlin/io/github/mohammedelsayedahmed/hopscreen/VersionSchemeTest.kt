package io.github.mohammedelsayedahmed.hopscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The version scheme of AgDR-0006: versionCode = MAJOR * 10000 + MINOR * 100 + PATCH, from versionName. */
class VersionSchemeTest {

    private fun codeOf(name: String): Int {
        val (major, minor, patch) = name.split(".").map { it.toInt() }
        return major * 10000 + minor * 100 + patch
    }

    @Test
    fun `the built versionCode follows the built versionName`() {
        val name = BuildConfig.VERSION_NAME
        assertTrue("versionName '$name' is not MAJOR.MINOR.PATCH", Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""").matches(name))
        val parts = name.split(".").map { it.toInt() }
        assertTrue("MINOR and PATCH must be 99 or lower", parts[1] <= 99 && parts[2] <= 99)
        assertEquals(codeOf(name), BuildConfig.VERSION_CODE)
    }

    @Test
    fun `the formula on fixed values`() {
        assertEquals(10000, codeOf("1.0.0"))
        assertEquals(10203, codeOf("1.2.3"))
        assertEquals(20000, codeOf("2.0.0"))
        assertEquals(10099, codeOf("1.0.99"))
        assertEquals(19999, codeOf("1.99.99"))
    }

    @Test
    fun `the first release is above the code of the earlier test builds`() {
        assertTrue(codeOf("1.0.0") > 7)
    }

    @Test
    fun `versions sort like their codes inside the limits`() {
        val versions = listOf("1.0.0", "1.0.1", "1.0.99", "1.1.0", "1.99.99", "2.0.0", "10.0.0")
        assertEquals(versions.map(::codeOf), versions.map(::codeOf).sorted())
    }
}
