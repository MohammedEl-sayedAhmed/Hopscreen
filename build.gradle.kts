buildscript {
    dependencies {
        constraints {
            // AGP 9.5.3, the newest release, still brings these versions with
            // known advisories onto the build classpath. They do not ship in
            // the APK. Each constraint raises one to a patched version (the
            // first one, or the version the build already resolves). Remove a
            // line when AGP brings that version or later.
            classpath("com.google.guava:guava:33.7.2-jre") // GHSA-xxph-c9ww-hj94
            classpath("org.bitbucket.b_c:jose4j:0.9.6") // GHSA-3677-xxcr-wjqv
            // bcprov: GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26. The three
            // Bouncy Castle jars must stay on one version.
            classpath("org.bouncycastle:bcprov-jdk18on:1.85")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.85")
            classpath("org.bouncycastle:bcutil-jdk18on:1.85")
            classpath("org.jdom:jdom2:2.0.6.1") // GHSA-2363-cqg2-863c
            classpath("org.apache.commons:commons-lang3:3.18.0") // GHSA-j288-q9x7-2f5v
            classpath("org.apache.httpcomponents:httpclient:4.5.14") // GHSA-7r82-7xv7-xcpj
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
// Raise the same packages there. Keep this list the same as the one above.
subprojects {
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        dependencyConstraints.addAll(
            listOf(
                "com.google.guava:guava:33.7.2-jre",
                "org.bitbucket.b_c:jose4j:0.9.6",
                "org.bouncycastle:bcprov-jdk18on:1.85",
                "org.bouncycastle:bcpkix-jdk18on:1.85",
                "org.bouncycastle:bcutil-jdk18on:1.85",
                "org.jdom:jdom2:2.0.6.1",
                "org.apache.commons:commons-lang3:3.18.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
            ).map { this@subprojects.dependencies.constraints.create(it) },
        )
    }
}
