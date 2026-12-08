# Upgrade the build plugins and patch the build classpath

**Ticket**: #10
**Date**: 2026-12-04
**Status**: executed. Kotlin later went to 2.4.21, because CodeQL does not support 2.5.0 yet (AgDR-0001, #28).
**Later change**: since #115, Dependabot may raise the constraints above their first patched versions, and a constraint is removed when AGP brings the first patched version. See AgDR-0015.

## Context

- The first dependency review on the #28 pipeline found 16 packages with advisories. 11 of them have high or critical advisories: Gradle 8.9 itself and 10 jars, among them Netty, Bouncy Castle, Guava and protobuf. The triage is on #28.
- The 10 jars came from the build classpath of the Android Gradle Plugin (AGP) 8.5.2 and the Kotlin plugin 1.9.24. None of them is in the APK: the release runtime classpath has 110 packages and no advisories.
- The owner chose to fix the build tools, not to narrow what the dependency graph tracks.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Submit only the release runtime classpath | The review passes now; it watches what ships | GitHub stops alerting on build tools |
| Keep the full graph, review in warn-only mode | Alerts cover the build tools | Until the upgrade, the review only warns, also for the APK |
| AGP 8.13.2, the last 8.x, plus constraints | Smaller change than AGP 9 | Its classpath is older, so more constraints; the move to AGP 9 still comes later |
| **AGP 9.5.3, Kotlin 2.5.0 and Gradle 9.9.3, plus constraints for what is left** | Newest releases; Netty leaves the classpath; 7 of the 11 packages with high or critical advisories are fixed | Larger build change; four packages still need constraints |

## Decision

- Move to AGP 9.5.3, Kotlin 2.5.0 and Gradle 9.9.3. The wrapper checks the distribution with `distributionSha256Sum`.
- Use AGP 9's built-in Kotlin: remove the `org.jetbrains.kotlin.android` plugin and `kotlinOptions`. The `org.jetbrains.kotlin.plugin.compose` plugin replaces `composeOptions` and sets the Kotlin version.
- Raise four packages that AGP 9.5.3 still brings to their first patched versions, with constraints on the build classpath and on the lint classpath of each module: Guava 33.7.2-jre, jose4j 0.9.6, Bouncy Castle 1.85 (the three jars on one version) and jdom2 2.0.6.1.
- Keep the app's libraries, compile SDK and target SDK as they are. Only `kotlin-stdlib` changes, from 1.9.24 to 2.5.0, because it follows the Kotlin version.

## Consequences

- No package on the build, lint, test or app classpaths has a high or critical advisory. Two medium ones are left (commons-lang3, httpclient).
- Kotlin 2.5 makes `createTempDir()` an error, so two tests use `kotlin.io.path.createTempDirectory()`.
- The APK has the same package, version, SDK levels, manifest and debug signing key. The compiled code and `kotlin-stdlib` change, and Compose with Kotlin 2 turns on strong skipping by default. So the phone test on #15 and #16 should use a build from this change and open each screen.
- The constraints override versions that AGP chose. Debug and release builds, the unit tests and lint run with them. Remove a constraint when AGP brings that version or later.
- AGP 9.5.3 uses build-tools 36.0.0. The CI setup should install that version.
- Lint now runs and reports 1 error and 62 warnings. #9 handles them.

## Artifacts

- Issue #10, and the triage on #28
- `build.gradle.kts`, `app/build.gradle.kts`, `protocol/build.gradle.kts`, `gradle/wrapper/`
