package io.github.mohammedelsayedahmed.hopscreen.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The checks on a downloaded APK, on made-up facts in the shape that the platform returns. */
class ApkCheckTest {

    private val pkg = "io.example.app"
    private val ownCert = sha256Hex("own certificate".toByteArray())
    private val otherCert = sha256Hex("another certificate".toByteArray())
    private val installed = ApkFacts(pkg, versionCode = 1_000_099, signers = setOf(ownCert))

    private fun rejectedReason(candidate: ApkFacts?, installedFacts: ApkFacts = installed): String =
        (checkApk(candidate, installedFacts) as ApkVerdict.Rejected).reason

    @Test
    fun `the same package, a higher code and the same certificate pass`() {
        assertEquals(ApkVerdict.Ok, checkApk(ApkFacts(pkg, 1_000_103, setOf(ownCert)), installed))
    }

    @Test
    fun `another package name is rejected`() {
        assertTrue(rejectedReason(ApkFacts("io.example.other", 1_000_103, setOf(ownCert))).contains("package name io.example.other"))
    }

    @Test
    fun `an equal or lower version code is rejected`() {
        assertTrue(rejectedReason(ApkFacts(pkg, 1_000_099, setOf(ownCert))).contains("not higher"))
        assertTrue(rejectedReason(ApkFacts(pkg, 999_999, setOf(ownCert))).contains("not higher"))
    }

    @Test
    fun `another signing certificate is rejected and the reason shows both digests`() {
        val reason = rejectedReason(ApkFacts(pkg, 1_000_103, setOf(otherCert)))
        assertTrue(reason.contains("signing certificate"))
        assertTrue(reason.contains(otherCert.take(8)) && reason.contains(ownCert.take(8)))
        assertTrue("the reason must not hold a full digest", !reason.contains(ownCert))
    }

    @Test
    fun `a missing signing information is a failure on either side`() {
        // A null signingInfo, as the platform can return for a file it cannot verify.
        assertTrue(rejectedReason(ApkFacts(pkg, 1_000_103, null)).contains("no readable signing certificate"))
        assertTrue(rejectedReason(ApkFacts(pkg, 1_000_103, emptySet())).contains("no readable signing certificate"))
        assertTrue(rejectedReason(ApkFacts(pkg, 1_000_103, setOf(ownCert)), installed.copy(signers = null)).contains("installed app"))
    }

    @Test
    fun `an APK with several signers must match all of them`() {
        val both = installed.copy(signers = setOf(ownCert, otherCert))
        assertEquals(ApkVerdict.Ok, checkApk(ApkFacts(pkg, 1_000_103, setOf(otherCert, ownCert)), both))
        assertTrue(checkApk(ApkFacts(pkg, 1_000_103, setOf(ownCert)), both) is ApkVerdict.Rejected)
        assertTrue(checkApk(ApkFacts(pkg, 1_000_103, setOf(ownCert, otherCert)), installed) is ApkVerdict.Rejected)
    }

    @Test
    fun `a file that is not an APK is rejected`() {
        assertTrue(rejectedReason(null).contains("not a readable APK"))
        assertTrue(rejectedReason(ApkFacts(null, 0, null)).contains("not a readable APK"))
    }

    @Test
    fun `the checks run in order, so the first failure is the reason`() {
        // Wrong package, low code and wrong certificate: the package is named.
        assertTrue(rejectedReason(ApkFacts("io.example.other", 1, setOf(otherCert))).contains("package name"))
    }

    @Test
    fun `the digest is the SHA-256 in lower-case hex`() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha256Hex(ByteArray(0)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256Hex("abc".toByteArray()))
        assertEquals(64, ownCert.length)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `the archive is read with both flags, because Android 10 reads certificates only with GET_SIGNATURES`() {
        // Android 10 (API 29) leaves signingInfo null for an archive unless GET_SIGNATURES is set. This pins the flags: the
        // platform call itself runs only on a device, and Android 10 is checked by this test alone.
        assertEquals(android.content.pm.PackageManager.GET_SIGNATURES or android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES, ARCHIVE_FLAGS)
        assertTrue(ARCHIVE_FLAGS and android.content.pm.PackageManager.GET_SIGNATURES != 0)
        assertTrue(ARCHIVE_FLAGS and android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES != 0)
    }
}
