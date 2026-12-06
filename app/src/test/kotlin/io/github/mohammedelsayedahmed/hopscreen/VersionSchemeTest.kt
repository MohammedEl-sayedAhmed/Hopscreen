package io.github.mohammedelsayedahmed.hopscreen

import io.github.mohammedelsayedahmed.hopscreen.versioning.VersionScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The version scheme of AgDR-0009 (it updates AgDR-0006):
 * versionCode = MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N, with N = 99 for a stable release
 * and N = 1 to 98 for a preview. [VersionScheme] is the file the build runs (buildSrc), so these tests
 * cover the real checks.
 */
class VersionSchemeTest {

    /** The code of the published 1.0.0 release, made under AgDR-0006. Every new code must be above it. */
    private val publishedCodeOf100 = 10000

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
    fun `the formula on fixed values for a stable release`() {
        assertEquals(1_000_099, codeOf("1.0.0"))
        assertEquals(1_000_199, codeOf("1.0.1"))
        assertEquals(1_020_399, codeOf("1.2.3"))
        assertEquals(2_000_099, codeOf("2.0.0"))
        assertEquals(1_009_999, codeOf("1.0.99"))
        assertEquals(1_999_999, codeOf("1.99.99"))
    }

    @Test
    fun `the formula on fixed values for a preview`() {
        assertEquals(1_000_101, codeOf("1.0.1-preview.1"))
        assertEquals(1_000_198, codeOf("1.0.1-preview.98"))
        assertEquals(1_020_450, codeOf("1.2.4-preview.50"))
    }

    @Test
    fun `every new code is above the published code of 1_0_0`() {
        // A build named 1.0.0 would now get 1,000,099. It is still above 10000; the v1.0.0 tag is never built again.
        assertTrue(codeOf("1.0.0") > publishedCodeOf100)
        assertTrue(codeOf("1.0.1-preview.1") > publishedCodeOf100)
    }

    @Test
    fun `the first release is above the code of the earlier test builds`() {
        assertTrue(codeOf("1.0.0") > 7)
    }

    @Test
    fun `a preview sits between its release and the next one`() {
        val order = listOf(
            publishedCodeOf100, // 1.0.0 as published
            codeOf("1.0.1-preview.1"),
            codeOf("1.0.1-preview.2"),
            codeOf("1.0.1-preview.98"),
            codeOf("1.0.1"),
            codeOf("1.0.2-preview.1"),
            codeOf("1.0.2"),
            codeOf("1.1.0-preview.1"),
            codeOf("1.1.0"),
            codeOf("2.0.0-preview.1"),
            codeOf("2.0.0"),
        )
        assertEquals(order, order.sorted())
        assertEquals(order.size, order.toSet().size)
    }

    @Test
    fun `the whole preview range of one release is below that release and above the one before`() {
        val before = codeOf("1.0.0")
        val release = codeOf("1.0.1")
        for (n in 1..98) {
            val code = codeOf("1.0.1-preview.$n")
            assertTrue("preview $n", code in (before + 1) until release)
        }
    }

    @Test
    fun `versions sort like their codes inside the limits`() {
        val versions = listOf("1.0.0", "1.0.1", "1.0.99", "1.1.0", "1.99.99", "2.0.0", "10.0.0")
        assertEquals(versions.map(::codeOf), versions.map(::codeOf).sorted())
    }

    @Test
    fun `N runs from 1 to 98 for a preview`() {
        assertEquals(1_000_101, codeOf("1.0.1-preview.1"))
        assertEquals(1_000_198, codeOf("1.0.1-preview.98"))
        assertRejected("1.0.1-preview.99", "the preview number must be from 1 to 98")
        assertRejected("1.0.1-preview.100", "the preview number must be from 1 to 98")
        assertRejected("1.0.1-preview.0", "is not MAJOR.MINOR.PATCH")
        assertRejected("1.0.1-preview.01", "is not MAJOR.MINOR.PATCH")
    }

    @Test
    fun `a name that is not MAJOR_MINOR_PATCH or a preview is rejected`() {
        listOf(
            "", "1", "1.0", "1.0.0.0", "01.0.0", "1.00.0", "1.0.00", "v1.0.0", "1.0.0-beta", "1.0.0+5", "1.a.0",
            " 1.0.0", "-1.0.0", "1.0.1-preview", "1.0.1-preview.", "1.0.1-preview.x", "1.0.1-Preview.1",
            "1.0.1-preview.1-1", "1.0.1-preview.1 ", "1.0.1-rc.1",
        ).forEach { assertRejected(it, "is not MAJOR.MINOR.PATCH") }
    }

    @Test
    fun `MINOR or PATCH above 99 is rejected`() {
        assertRejected("1.100.0", "MINOR and PATCH must be 99 or lower")
        assertRejected("1.0.100", "MINOR and PATCH must be 99 or lower")
        assertRejected("1.100.100", "MINOR and PATCH must be 99 or lower")
        assertRejected("1.0.100-preview.1", "MINOR and PATCH must be 99 or lower")
        assertEquals(1_999_998, codeOf("1.99.99-preview.98"))
    }

    @Test
    fun `the Play limit is the largest accepted code`() {
        // 2100 * 1,000,000 is the limit itself, so no version of MAJOR 2100 fits (its smallest code is above it).
        assertEquals(2_099_999_999, codeOf("2099.99.99"))
        assertEquals(2_099_999_998, codeOf("2099.99.99-preview.98"))
        assertTrue(codeOf("2099.99.99").toLong() <= VersionScheme.PLAY_LIMIT)
        assertRejected("2100.0.0", "above the Play limit")
        assertRejected("2100.0.0-preview.1", "above the Play limit")
        assertRejected("2101.0.0", "above the Play limit")
    }

    @Test
    fun `a MAJOR that would overflow the formula is rejected`() {
        // 9223372036854 * 1,000,000 is above Long.MAX_VALUE, so the product would wrap to a small number.
        assertRejected("9223372036855.0.0", "above the Play limit")
        assertRejected("9223372036854775807.0.0", "above the Play limit")
    }

    @Test
    fun `a number too large for a Long is rejected`() {
        assertRejected("99999999999999999999.0.0", "too large")
        assertRejected("1.0.1-preview.99999999999999999999", "too large")
    }
}
