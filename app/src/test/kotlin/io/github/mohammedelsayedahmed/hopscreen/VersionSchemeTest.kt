package io.github.mohammedelsayedahmed.hopscreen

import io.github.mohammedelsayedahmed.hopscreen.versioning.VersionScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The version scheme of AgDR-0006: versionCode = MAJOR * 10000 + MINOR * 100 + PATCH, from versionName.
 * [VersionScheme] is the file the build runs (buildSrc), so these tests cover the real checks.
 */
class VersionSchemeTest {

    private fun codeOf(name: String): Int = VersionScheme.codeOf(name)

    private fun assertRejected(name: String, reason: String) {
        try {
            codeOf(name)
            fail("'$name' must be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue("message for '$name' was: ${e.message}", e.message.orEmpty().contains(reason))
        }
    }

    @Test
    fun `the built versionCode follows the built versionName`() {
        assertEquals(codeOf(BuildConfig.VERSION_NAME), BuildConfig.VERSION_CODE)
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

    @Test
    fun `a name that is not MAJOR_MINOR_PATCH is rejected`() {
        listOf("", "1", "1.0", "1.0.0.0", "01.0.0", "1.00.0", "1.0.00", "v1.0.0", "1.0.0-beta", "1.0.0+5", "1.a.0", " 1.0.0", "-1.0.0")
            .forEach { assertRejected(it, "is not MAJOR.MINOR.PATCH") }
    }

    @Test
    fun `MINOR or PATCH above 99 is rejected`() {
        assertRejected("1.100.0", "MINOR and PATCH must be 99 or lower")
        assertRejected("1.0.100", "MINOR and PATCH must be 99 or lower")
        assertRejected("1.100.100", "MINOR and PATCH must be 99 or lower")
    }

    @Test
    fun `the Play limit is the largest accepted code`() {
        assertEquals(2_100_000_000, codeOf("210000.0.0"))
        assertRejected("210000.0.1", "above the Play limit")
        assertRejected("210001.0.0", "above the Play limit")
    }

    @Test
    fun `a MAJOR that would overflow the formula is rejected`() {
        // 922337203685478 * 10000 is above Long.MAX_VALUE, so the product would wrap to a small number.
        assertRejected("922337203685478.0.0", "above the Play limit")
        assertRejected("9223372036854775807.0.0", "above the Play limit")
    }

    @Test
    fun `a number too large for a Long is rejected`() {
        assertRejected("99999999999999999999.0.0", "too large")
    }
}
