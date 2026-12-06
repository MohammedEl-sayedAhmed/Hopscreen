package io.github.mohammedelsayedahmed.hopscreen.update

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.security.MessageDigest

/**
 * What the update check reads from an APK, or from the installed app: the package name, the
 * version code, and the SHA-256 digest of each signing certificate. [signers] is null when the
 * platform gave no signing information (a null `signingInfo`), which counts as a failure.
 */
internal data class ApkFacts(val packageName: String?, val versionCode: Long, val signers: Set<String>?)

/** The result of [checkApk]: the file may be offered, or it is rejected for the stated reason. */
internal sealed interface ApkVerdict {
    data object Ok : ApkVerdict
    data class Rejected(val reason: String) : ApkVerdict
}

/**
 * Decides whether a downloaded APK may be offered. All three must hold: the same package name as
 * the installed app, a higher version code, and the same signing certificates. A missing value
 * (an unreadable file, no signing information, on either side) is a rejection. Plain Kotlin.
 */
internal fun checkApk(candidate: ApkFacts?, installed: ApkFacts): ApkVerdict {
    if (candidate == null || candidate.packageName == null) return ApkVerdict.Rejected("the file is not a readable APK")
    if (candidate.packageName != installed.packageName) {
        return ApkVerdict.Rejected("package name ${candidate.packageName} is not ${installed.packageName}")
    }
    if (candidate.versionCode <= installed.versionCode) {
        return ApkVerdict.Rejected("version code ${candidate.versionCode} is not higher than installed ${installed.versionCode}")
    }
    val installedSigners = installed.signers
    if (installedSigners.isNullOrEmpty()) return ApkVerdict.Rejected("the installed app has no readable signing certificate")
    val candidateSigners = candidate.signers
    if (candidateSigners.isNullOrEmpty()) return ApkVerdict.Rejected("the APK has no readable signing certificate")
    if (candidateSigners != installedSigners) {
        return ApkVerdict.Rejected("signing certificate ${shortDigests(candidateSigners)} is not the installed ${shortDigests(installedSigners)}")
    }
    return ApkVerdict.Ok
}

/** The first 8 hex digits of each digest, sorted. A certificate is public, and this is enough to tell two apart in the log. */
internal fun shortDigests(digests: Set<String>): String = digests.sorted().joinToString(",") { it.take(8) }

/** The SHA-256 of [bytes] as lower-case hex. */
internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/**
 * The flags for reading an APK file. Android 10 (API 29) reads the certificates of an archive only when
 * GET_SIGNATURES is set: with GET_SIGNING_CERTIFICATES alone, `signingInfo` is null there. Android 11
 * and later read them for either flag. The facts come from `signingInfo` in every case. A unit test pins these flags.
 */
@Suppress("DEPRECATION") // GET_SIGNATURES is deprecated, and API 29 needs it.
internal const val ARCHIVE_FLAGS = PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES

/** The facts of the APK file at [path], or null if the platform cannot read it as an APK. */
@Suppress("DEPRECATION", "PackageManagerGetSignatures") // The PackageInfoFlags overloads need API 33. minSdk is 29.
internal fun readApkFacts(pm: PackageManager, path: String): ApkFacts? =
    pm.getPackageArchiveInfo(path, ARCHIVE_FLAGS)?.let(::factsOf)

/** The facts of the installed app [packageName]. */
@Suppress("DEPRECATION")
internal fun installedFacts(pm: PackageManager, packageName: String): ApkFacts =
    factsOf(pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES))

@Suppress("DEPRECATION") // longVersionCode needs API 28; minSdk is 29.
private fun factsOf(info: PackageInfo): ApkFacts {
    // apkContentsSigners are the certificates that signed this APK, one per signer.
    val signers = info.signingInfo?.apkContentsSigners?.map { sha256Hex(it.toByteArray()) }?.toSet()
    return ApkFacts(info.packageName, info.longVersionCode, signers)
}
