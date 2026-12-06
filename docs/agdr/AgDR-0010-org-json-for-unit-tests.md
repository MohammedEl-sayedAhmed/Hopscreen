# org.json on the unit-test classpath

**Ticket**: #87
**Date**: 2026-12-06
**Status**: accepted (PR for #87). `UpdateChannel.kt` and `UpdateChannelTest.kt` moved to `app/src/github/` and `app/src/testGithub/` in the flavor split ([AgDR-0011](AgDR-0011-github-and-play-flavors.md), #17). The `org.json` test dependency is unchanged.

## Context

- The update check reads GitHub's release list as JSON with `org.json` (`JSONArray`, `JSONObject`), which Android provides.
- #87 puts the choice of the release to offer in a pure function, `chooseOffer`. Its tests parse release lists in the shape that GitHub sends, so the parser runs in a plain JVM unit test.
- A plain JVM unit test does not run on Android. It sees `android.jar`, which holds only stubs of the Android classes. Each `org.json` method in the stub throws "not mocked". So the parser cannot run in a unit test without a real `org.json`.
- No unit test parsed JSON before this change.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **`org.json:json` on the test classpath** | One line; the tests use the same API as the app; the library is the reference implementation of Android's `org.json` | A new dependency (test only) |
| Robolectric | Real Android classes in unit tests | Large dependency; slow start; many transitive packages for one parser |
| A hand-written parser in the test | No dependency | Tests would check a parser that the app does not run |
| Move the parse out of the test: tests feed ready-made objects, no JSON | No dependency | The tests no longer use the real GitHub shape, so a wrong field name goes unseen |
| `unitTests.isReturnDefaultValues = true` | No dependency | Every stub returns null or 0, so the parser returns nothing and the tests check nothing |

## Decision

- Add `testImplementation("org.json:json:20260814")` to `app/build.gradle.kts`.
- Use `testImplementation` only. It is not on the `implementation` classpath, so it never ships in the APK. The app keeps using the `org.json` classes of the Android system.
- The `org.json` of the test classpath comes before the stubs in `android.jar`, so the tests run real code. `UpdateChannelTest` shows it: 16 of its 18 tests parse release lists.
- Licence: Public Domain. The Maven Central POM of 20260814 lists it, and the project's LICENSE file says so. The POMs of 20180130, 20180813 and 20220320 list "The JSON License", with its "Good, not Evil" clause. The first POM that lists Public Domain is 20220924. Do not go below 20220924. (Read from Maven Central on 2026-12-06.)

## Consequences

- A package of a new kind is on the test classpath. The dependency graph (the `dependency-review` workflow) tracks it like any other package. Its review fails a PR that adds a package with a high or critical advisory, and a Dependabot security alert follows a later advisory.
- The version is an exact pin, so it does not move by itself. The repo has no `dependabot.yml` yet (AgDR-0001 plans one in #10). Until it exists, move the pin by hand when an alert comes or when a test needs a newer parser. When it exists, its Gradle ecosystem covers this line.
- The test copy can differ from the Android copy in small details, such as how a malformed document fails. The tests use well-formed made-up lists, and `optString` and `optJSONObject` in the parser do not throw, so the difference does not matter here. A phone check with a real release covers the rest.

## Artifacts

- Issue #87
- `app/build.gradle.kts`
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/update/UpdateChannel.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/update/UpdateChannelTest.kt`
