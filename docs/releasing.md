# How to make a release

A release is a tag. Pushing a tag `vX.Y.Z` starts [`release.yml`](../.github/workflows/release.yml). It builds the signed APK and publishes a GitHub release. The website then offers the new version.

The app has two build flavors, `github` and `play` ([AgDR-0011](agdr/AgDR-0011-github-and-play-flavors.md)). A release and a preview build the `github` flavor only (`assembleGithubRelease`). Its APK is `app/build/outputs/apk/github/release/*.apk`. The `play` flavor has no update code and is not published here. The Play release is a later ticket (#21).

## One-time setup (the owner)

The release key never enters the repository. Make it on your own machine and keep a backup that is not on that machine.

1. Make the key. Pick a long password.

   ```bash
   keytool -genkeypair -storetype PKCS12 -keystore hopscreen-release.p12 -alias hopscreen \
     -keyalg RSA -keysize 4096 -validity 10950
   ```

2. Add four repository secrets (Settings, Secrets and variables, Actions). `gh secret set NAME` asks for the value, or reads it from standard input, so no secret goes into your shell history.

   | Secret | Holds | Command |
   |---|---|---|
   | `HOPSCREEN_KEYSTORE_BASE64` | The keystore, base64 on one line | `base64 -w0 hopscreen-release.p12 \| gh secret set HOPSCREEN_KEYSTORE_BASE64` |
   | `HOPSCREEN_KEYSTORE_PASSWORD` | The keystore password | `gh secret set HOPSCREEN_KEYSTORE_PASSWORD` |
   | `HOPSCREEN_KEY_ALIAS` | The key alias, `hopscreen` | `gh secret set HOPSCREEN_KEY_ALIAS` |
   | `HOPSCREEN_KEY_PASSWORD` | The key password. For PKCS12 it is the same as the keystore password. | `gh secret set HOPSCREEN_KEY_PASSWORD` |

3. Set the repository variable `USAGE_KEY_GITHUB` (Settings, Secrets and variables, Actions, Variables) to the key of the Aptabase app "Hopscreen" ([AgDR-0019](agdr/AgDR-0019-usage-counts-aptabase.md)). It is a variable and not a secret, because the key is in every APK. Without it, releases and previews still build, with a warning, and send no usage counts.

4. Keep the keystore file and both passwords in your backup. Without the key, no later release can update the installed app. Never commit the file. `.gitignore` blocks `*.p12`, `*.pfx`, `*.jks`, `*.keystore` and `keystore.properties`. The Release checks workflow fails a pull request that tracks one.

The release stops in seconds, with the missing names in the message, when a secret is not set. It also stops when the key does not open with the password and alias, and when the APK is not signed with that key.

### Repository variables

Two repository variables hold the keys of the Aptabase apps ([AgDR-0019](agdr/AgDR-0019-usage-counts-aptabase.md)). They are variables and not secrets, because the keys are public: anyone can read them in the APK and in the website's pages. [`usage-counts.md`](usage-counts.md) lists what the counts hold.

| Variable | Used by | Without it |
|---|---|---|
| `USAGE_KEY_GITHUB` | `release.yml` and `preview.yml` pass it to [`build-apk.yml`](../.github/workflows/build-apk.yml), which passes it to Gradle as `-PusageKeyGithub`. | The APK builds with a warning and sends no usage counts. |
| `SITE_COUNTS_KEY` | [`pages.yml`](../.github/workflows/pages.yml) passes it to `site/build.py --counts-key`, only in a build that deploys from `main`. | The website builds without `counts.js` and counts nothing. |

The `play` flavor has no key variable yet. Its builds send no usage counts.

The step "Check the usage key in the APK" of `build-apk.yml` checks each release and preview build:

- No `USAGE_KEY_GITHUB`: a warning, and the build goes on.
- A value that is not an EU key of Aptabase (`A-EU-` and 1 to 64 letters or digits): the build stops.
- The `classes*.dex` files of the APK do not hold the key: the build stops.
- The APK holds the key: the run's summary says "The APK holds the usage key."

## Make a release

1. Set `appVersionName` in `app/build.gradle.kts`. The scheme is in [AgDR-0006](agdr/AgDR-0006-version-scheme.md), updated by [AgDR-0009](agdr/AgDR-0009-preview-version-codes.md).
2. Write `docs/releases/vX.Y.Z.md`. It has a short summary, then `## What's new`, then `## Fixes`. Write `None in this release.` when a section has nothing. The release adds the **Download** section itself: one APK, the install steps, and for `v1.0.0` the one uninstall that earlier test builds need.
3. Merge both to `main` in a pull request. Wait for its checks.
4. Tag the merge commit and push the tag.

   ```bash
   git tag v1.0.0 <commit on main>
   git push origin v1.0.0
   ```

5. Watch the run in Actions. When it ends, check the Releases page: one `.apk` and `SHA256SUMS.txt`. The Pages workflow starts by itself, and the website offers the new version a few minutes later.

The run stops with the reason when the tag is not `v` plus `appVersionName`, when the tagged commit is not on `main`, or when the notes file is missing or malformed. A release that is already published is never replaced. After a failed run, delete the tag (`git push origin :refs/tags/vX.Y.Z`), fix the cause and tag again.

## Dry run

Run the workflow by hand on any branch. It builds an unsigned APK, `SHA256SUMS.txt` and the notes, and publishes nothing. It needs no secrets. The files are in the run's `release` artifact for 7 days, and the notes show in the run's summary.

```bash
gh workflow run release.yml --ref <branch>
```

## How it works

| Job | What it does | Secrets | Token |
|---|---|---|---|
| `check` | Checks the tag, the version, the notes and the tracked files. Tests the release script. | none | read |
| `build` | Calls [`build-apk.yml`](../.github/workflows/build-apk.yml), the build that `preview.yml` also calls. Its one job writes the keystore and `keystore.properties` on the runner, runs the unit tests, builds and signs the APK of the `github` flavor, checks the signature and the version in the APK, checks that the APK holds the usage key from `USAGE_KEY_GITHUB` (a warning when the variable is not set), checks that the APK was built from a clean checkout (`BuildConfig.GIT_DIRTY` is false, so a dirty APK stops the release), writes `SHA256SUMS.txt` and the notes, and deletes both signing files. It does not write the Gradle cache. | all four | read |
| `publish` | Creates a draft release, checks that it has exactly one `.apk` and `SHA256SUMS.txt`, then publishes it. | none | write contents |
| `site` | Starts the Pages workflow on `main`. A release published with the workflow's own token starts no other workflow, so the `release` trigger of `pages.yml` does not fire. A started workflow is the one trigger that the token may use. | none | write actions |

## Previews

A preview is a build of `main` that you can install without waiting for a release. [`preview.yml`](../.github/workflows/preview.yml) makes one once a day, and you can start one by hand. A preview is a GitHub pre-release. It is not a stable release.

- **When it builds.** The workflow takes the newest commit on `main` whose Android CI run passed. It builds nothing when the newest stable release or the newest preview already holds that commit, or when no recent commit has passed CI.
- **Its version.** `X.Y.(Z+1)-preview.N`. X.Y.Z is the newest stable release. N is the number of commits on `main` since that release's tag, from 1 to 98. When N would pass 98, the run stops with the message to make a release first. A release resets N.
- **Its files.** The tag is `vX.Y.(Z+1)-preview.N`, on the built commit. The assets are `Hopscreen-<version>.apk` and `SHA256SUMS.txt`. The notes list the commits since the release. The APK is signed with the release key, so it installs over a release without an uninstall, and the next release installs over it.
- **Never the latest.** The pre-release is published with `--latest=false`, and GitHub skips pre-releases for `releases/latest`. So the README Download link, the app's update check and the website still show the newest stable release only. The website reads `releases/latest` (`.github/workflows/pages.yml`) and `site/build.py` also refuses a pre-release or a tag that is not `vX.Y.Z`.
- **Start one by hand.** Run it on `main` (a run on another branch stops at once). It builds only when there is something new.

  ```bash
  gh workflow run preview.yml
  ```

- **Pruning.** After each run, also a run that built nothing, the workflow deletes the previews that are older than 7 days, with their tags. It keeps the newest preview, however old, and it never touches a stable release.
- **Order.** The version code decides which build Android accepts as an update ([AgDR-0009](agdr/AgDR-0009-preview-version-codes.md)). With a release 1.0.0, its previews and the next releases, the codes rise in this order: `1.0.0`, `1.0.1-preview.1` to `1.0.1-preview.98`, `1.0.1`, `1.0.2-preview.1`, `1.0.2`. A preview of 1.0.2 can install over release 1.0.1, and release 1.0.2 can install over any of its previews. A phone that has a preview cannot go back to an older build without an uninstall.

The preview run uses the same four signing secrets as a release, in the same single job ([`build-apk.yml`](../.github/workflows/build-apk.yml)). GitHub stops scheduled workflows after 60 days with no activity in the repository. Then start one by hand to wake the schedule. A Maven Central HTTP 429 can fail one build. The next day tries again, and a run by hand works too.

### How the preview workflow works

| Job | What it does | Secrets | Token |
|---|---|---|---|
| `plan` | Tests the preview script, then decides whether to build, with which commit and version. It builds only a commit whose build files (`.github/`, `buildSrc/`, the Gradle files) equal those of `main`, because the workflow file comes from `main` and the scripts from the built commit. | none | read |
| `build` | Calls `build-apk.yml`, the build that `release.yml` also calls: the same signed release build, with the preview name passed to Gradle as `-PpreviewVersion`. It checks that the APK says the same version and that it was built from a clean checkout (a dirty APK stops the preview). | all four | read |
| `publish` | Creates a draft pre-release, checks that it has exactly the APK and `SHA256SUMS.txt`, publishes it, and checks that it is a pre-release on the built commit and not the latest release. | none | write contents |
| `prune` | Tests the preview script, then deletes previews older than 7 days with their tags (the tag first), except the newest. | none | write contents |

`release.yml` ignores tags that end in `-preview.N`.
