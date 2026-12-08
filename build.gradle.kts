buildscript {
    dependencies {
        constraints {
            // AGP 9.5.3, the newest release, still brings versions with known
            // advisories onto the build classpath. They do not ship in the APK.
            // Each constraint raises one package to at least its first patched
            // version. Dependabot may raise a line further (AgDR-0015). Remove
            // a line when AGP brings the first patched version or later by
            // itself.
            classpath("com.google.guava:guava:33.8.0-jre") // GHSA-xxph-c9ww-hj94, first patched 33.7.2-jre
            classpath("org.bitbucket.b_c:jose4j:0.9.7") // GHSA-3677-xxcr-wjqv, first patched 0.9.6
            // GHSA-9pwp-9qqc-pr26 and GHSA-qp49-qgx5-5m26, first patched 1.85
            // (bcprov). The three Bouncy Castle jars must stay on one version.
            classpath("org.bouncycastle:bcprov-jdk18on:1.87")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.87")
            classpath("org.bouncycastle:bcutil-jdk18on:1.87")
            classpath("org.jdom:jdom2:2.0.6.1") // GHSA-2363-cqg2-863c, first patched 2.0.6.1
            classpath("org.apache.commons:commons-lang3:3.22.0") // GHSA-j288-q9x7-2f5v, first patched 3.18.0
            classpath("org.apache.httpcomponents:httpclient:4.5.14") // GHSA-7r82-7xv7-xcpj, first patched 4.5.13
        }
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.android.library") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself. This plugin sets the Kotlin version
    // on the build classpath and runs the Compose compiler. Keep Kotlin
    // below 2.4.30 until CodeQL can scan newer versions (AgDR-0001).
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

// AGP resolves the lint tool in each module, apart from the build classpath.
// Raise the same packages there. Keep this list the same as the one in the
// buildscript block, which names the advisories and the removal rule.
subprojects {
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        dependencyConstraints.addAll(
            listOf(
                "com.google.guava:guava:33.8.0-jre",
                "org.bitbucket.b_c:jose4j:0.9.7",
                "org.bouncycastle:bcprov-jdk18on:1.87",
                "org.bouncycastle:bcpkix-jdk18on:1.87",
                "org.bouncycastle:bcutil-jdk18on:1.87",
                "org.jdom:jdom2:2.0.6.1",
                "org.apache.commons:commons-lang3:3.22.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
            ).map { this@subprojects.dependencies.constraints.create(it) },
        )
    }
}
