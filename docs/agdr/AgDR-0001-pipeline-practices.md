# Pipeline practices taken from sedjem and clipman

**Ticket**: #28
**Date**: 2026-12-04
**Status**: executed

## Context

- Hopscreen is a public Android app. Until #28, CI was one job: build the debug APK, run the unit tests and upload the APK.
- The owner's sedjem and clipman repos run a pipeline that has been tested over many releases. #28 adopts its practices: actions pinned to commit SHAs, `permissions: {}` at the top of each workflow, hardened runners, cancelled superseded runs, CodeQL, dependency review, Scorecard, the footprints check and automatic deletion of merged branches.
- The two repos differ on secret scanning. sedjem relies on GitHub's secret scanning only, because its tests hold stand-in keys that a generic scanner would flag. clipman also runs gitleaks.
- Hopscreen has no stand-in keys. It ships one key on purpose: the public Android Auto head-unit key in `app/src/main/assets/aa/` (see `PROVENANCE.md`). A full-history gitleaks run on 4 Dec 2026 found only that key.
- GitHub's secret scanning and push protection are already on for this repository.
- GitHub cannot read Gradle dependencies from the build files. Without a job that submits the Gradle graph, dependency review sees only the workflow actions.
- `gradle/actions` v6 has two cache providers. "Enhanced" is proprietary, and it is free for public repositories. "Basic" is an open-source wrapper over `actions/cache`.
- sedjem keeps caches out of the workflow that publishes releases, because a cache from an earlier run could reach a release.

## Options Considered

| Question | Options | Chosen |
|----------|---------|--------|
| Secret scanning | (a) GitHub's scanning and push protection only, as sedjem does; (b) those plus a gitleaks job, as clipman does | (b): one known key, listed by fingerprint, and generic patterns that catch keys GitHub's patterns miss |
| Gradle cache | (a) the enhanced provider; (b) the basic provider | (b): it caches the same Gradle downloads, and keeps proprietary parts out of the pipeline |
| Dependency review | (a) review only what GitHub reads (the actions); (b) submit the Gradle graph with `gradle/actions/dependency-submission`, then review | (b): the app's real dependencies are Gradle ones |
| CodeQL | (a) with the baseline ratchet and its guard workflow, as sedjem and clipman have; (b) plain CodeQL first | (b): there are no alerts to accept yet, and the ratchet adds two moving parts |
| JDK and SDK setup | (a) the same steps in each workflow; (b) one local composite action | (b): `.github/actions/setup-android`, so the SDK levels change in one place |

## Decision

- Run gitleaks on every push to `main` and every pull request, next to GitHub's own scanning. `.gitleaksignore` lists the head-unit key by fingerprint only.
- Cache Gradle with `setup-gradle`, `cache-provider: basic`, and validate the wrapper jar.
- Submit the Gradle dependency graph on pushes to `main` and on pull requests from this repository, then run dependency review on pull requests. It fails on a new dependency with a high or critical advisory. The first review found build-tool advisories (triage on #28). The plugin upgrade under #10 fixed them (AgDR-0003), so the review allows no advisory IDs.
- Scan the Kotlin code and the workflows with CodeQL, without a ratchet. Add the ratchet only if a scan finds alerts that are accepted.
- Keep Kotlin on a version that CodeQL supports. CodeQL 2.27.6, the newest release, supports Kotlin below 2.4.30, so Kotlin is 2.4.21, not the 2.5.0 of AgDR-0003.
- Keep the JDK and SDK steps in one composite action.

## Consequences

- A new or changed private key fails the secret scan. After review, its fingerprint goes into `.gitleaksignore`.
- The Gradle cache is written only by runs on `main`. Pull requests read it.
- The release workflow (#20) must not restore a cache, so that nothing from an earlier run reaches a release.
- The submit job needs `contents: write`. It does not run for a pull request from a fork, so the review then sees only the actions.
- Pinned SHAs do not update themselves. #10 adds Dependabot for the actions and for Gradle. Its config must hold Kotlin below 2.4.30 until CodeQL supports newer versions.
- Without a ratchet, the code scanning check on a pull request reports only the alerts that the pull request adds. Alerts already on `main` stay in the Security tab until they are fixed or dismissed.

## Artifacts

- Issue #28 and its pull request
- `.github/workflows/`, `.github/actions/setup-android/action.yml`, `.github/scripts/check_footprints.py`, `.gitleaksignore`
