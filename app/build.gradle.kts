import io.github.mohammedelsayedahmed.hopscreen.versioning.VersionScheme
import java.time.Instant
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Release signing comes from the gitignored keystore.properties. Without it, release builds come out unsigned. */
val releaseKeys = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

/** Output of one git command, or null when git is missing, fails or prints nothing. A build never fails because of git. */
fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { it.isNotEmpty() }

/** The commit this build was made from: 10 hex digits, written to the diagnostic log. */
fun gitSha(): String = git("rev-parse", "HEAD")?.take(10) ?: "unknown"

/**
 * The branch name. A CI checkout is a detached HEAD, so the CI variables come first: the pull
 * request's source branch, then the pushed branch or tag. Locally the branch comes from git.
 */
fun gitBranch(): String =
    providers.environmentVariable("GITHUB_HEAD_REF").orNull?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable("GITHUB_REF_NAME").orNull?.takeIf { it.isNotBlank() }
        ?: git("rev-parse", "--abbrev-ref", "HEAD")?.let { if (it == "HEAD") "detached" else it }
        ?: "unknown"

/**
 * The time of the commit in UTC, not the wall clock. The value stays the same while the commit
 * stays the same, so rebuilding does not regenerate BuildConfig, and a build from one commit is
 * reproducible.
 */
fun commitTimeUtc(): String =
    git("show", "-s", "--format=%ct", "HEAD")?.toLongOrNull()
        ?.let { Instant.ofEpochSecond(it).toString() } ?: "unknown"

/**
 * True when tracked files have changes or there are new files that are not ignored. When it is true, the build log
 * lists the first paths, so that the cause of a "dirty" build shows in the log (GH-94). In CI (the CI variable is
 * set) the list is a warning, because a CI checkout is clean and a path there is a bug. On a developer machine
 * uncommitted changes are normal, so the list is info: shown with --info, not on every build.
 */
fun gitDirty(): Boolean {
    val changes = git("status", "--porcelain") ?: return false
    val lines = changes.lines()
    val message = "GIT_DIRTY is true: git status --porcelain lists ${lines.size} path(s):\n" +
        lines.take(10).joinToString("\n") { "  $it" } +
        if (lines.size > 10) "\n  ..." else ""
    if (providers.environmentVariable("CI").orNull.isNullOrBlank()) logger.info(message) else logger.warn(message)
    return true
}

/** The text of -PbuildLabel, as a Java string literal; empty when the property is not set. */
fun buildLabelLiteral(): String {
    val raw = providers.gradleProperty("buildLabel").orNull.orEmpty()
    val oneLine = raw.map { if (it.isISOControl()) ' ' else it }.joinToString("")
    return "\"" + oneLine.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

/**
 * The usage key in the Gradle property [name], as a Java string literal (AgDR-0019). A value that is not an EU key
 * of Aptabase (`A-EU-` and up to 64 letters or digits) gives "", which turns the counts off. The warning does not
 * print the value.
 */
fun usageKeyLiteral(name: String): String {
    val raw = providers.gradleProperty(name).orNull.orEmpty().trim()
    if (raw.isEmpty()) return "\"\""
    if (!Regex("A-EU-[A-Za-z0-9]{1,64}").matches(raw)) {
        logger.warn("-P$name is not an EU usage key (A-EU-...). This build has no usage counts.")
        return "\"\""
    }
    return "\"$raw\""
}

/** The release version. Change only this line: versionCode follows from it (docs/agdr/AgDR-0006-version-scheme.md). */
val appVersionName = "1.0.2"

/**
 * The version of this build. It is [appVersionName], except for a preview build: the preview workflow
 * passes -PpreviewVersion=X.Y.Z-preview.N (docs/agdr/AgDR-0009-preview-version-codes.md). N comes from that
 * name, so the name and the code cannot drift apart.
 */
val buildVersionName: String =
    providers.gradleProperty("previewVersion").orNull?.takeIf { it.isNotBlank() } ?: appVersionName

/**
 * versionCode = MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N, from buildSrc (VersionScheme). The
 * build stops with the reason when the name breaks a rule of the scheme. VersionSchemeTest checks the same code.
 */
fun versionCodeOf(name: String): Int =
    try {
        VersionScheme.codeOf(name)
    } catch (e: IllegalArgumentException) {
        throw GradleException(e.message ?: "bad versionName '$name'", e)
    }

android {
    namespace = "io.github.mohammedelsayedahmed.hopscreen"
    // API 37.1: the minor API level form of AGP 9 (#144). Keep in step with
    // .github/actions/setup-android/action.yml.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.mohammedelsayedahmed.hopscreen"
        minSdk = 29
        targetSdk = 36
        versionName = buildVersionName
        versionCode = versionCodeOf(buildVersionName)
        buildConfigField("String", "GIT_SHA", "\"${gitSha()}\"")
        buildConfigField("String", "GIT_BRANCH", "\"${gitBranch().replace("\\", "").replace("\"", "")}\"")
        buildConfigField("String", "BUILD_TIME", "\"${commitTimeUtc()}\"")
        buildConfigField("boolean", "GIT_DIRTY", "${gitDirty()}")
        buildConfigField("String", "BUILD_LABEL", buildLabelLiteral())
    }

    // Two ways to distribute the same app (docs/agdr/AgDR-0011-github-and-play-flavors.md). Same applicationId and
    // same version for both. The GitHub flavor updates itself from GitHub Releases: its update code is in
    // src/github. The Play flavor has no update code at all, because Google Play updates the app: src/play only
    // holds a seam that does nothing. Releases and previews build the GitHub flavor.
    // Each flavor has its own usage key (AgDR-0019). release.yml and preview.yml pass -PusageKeyGithub from the
    // repository variable USAGE_KEY_GITHUB. v1.1.0 has no play key, so the play flavor has no usage counts.
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            buildConfigField("String", "USAGE_KEY", usageKeyLiteral("usageKeyGithub"))
        }
        create("play") {
            dimension = "distribution"
            buildConfigField("String", "USAGE_KEY", usageKeyLiteral("usageKeyPlay"))
        }
    }

    sourceSets {
        // The unit tests compile the version scheme from buildSrc, the file that the build runs.
        getByName("test").kotlin.directories.add("../buildSrc/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/versioning")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    signingConfigs {
        // Committed on purpose (see .gitignore) so every debug build --
        // local, CI, anyone's machine -- signs with the same key. Without
        // this, each environment's auto-generated ~/.android/debug.keystore
        // differs, so swapping a locally-built APK for a CI-built one (or
        // vice versa) fails to install with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeys != null) create("release") {
            storeFile = file(releaseKeys.getProperty("storeFile"))
            storePassword = releaseKeys.getProperty("storePassword")
            keyAlias = releaseKeys.getProperty("keyAlias")
            keyPassword = releaseKeys.getProperty("keyPassword")
        }
    }

    buildTypes {
        // A debug build never sends with USAGE_KEY. It sends only with -PusageTestKey, and says isDebug: true.
        debug {
            buildConfigField("String", "USAGE_TEST_KEY", usageKeyLiteral("usageTestKey"))
        }
        release {
            buildConfigField("String", "USAGE_TEST_KEY", "\"\"")
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.14.0")
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // material3 1.4 no longer brings the icon set along. The screens use the core icons only.
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.13.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.25.0")
    // The Android jar only stubs org.json, so a unit test that parses JSON needs the real one.
    testImplementation("org.json:json:20260814")
}

// UsageCountsDocTest reads docs/usage-counts.md (AgDR-0019, #173). Gradle does not see a file that a test reads, so a
// change to that page alone would take the test results from the cache. As an input, it runs the unit tests again.
tasks.withType<Test>().configureEach {
    inputs.file(rootProject.file("docs/usage-counts.md")).withPathSensitivity(PathSensitivity.RELATIVE)
}
