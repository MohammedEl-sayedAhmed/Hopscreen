# A daily update job with JobScheduler

**Ticket**: #36
**Date**: 2026-12-06
**Status**: accepted (PR for #36). It builds on AgDR-0011 (the `github` flavor holds all update code).

## Context

- The app checks for an update only when it opens. A user who does not open the app for weeks never hears about a new release.
- #36 asks for a check about once a day, a background download, and a "Tap to install" notification.
- The check must use the update channel of #87 (Stable or Preview).
- The job, the download and the install permission exist only in the `github` flavor. The `play` build must hold none of them (AgDR-0011).
- The notes from the reviews of #88 and #90 ask for a status check on the download, a check of the APK before it is offered, and no APK left unchecked in external storage.
- Hopscreen shows the car screen over a USB or Wi-Fi Direct link. An update dialog, notification or installer must not appear during a car session.

## Options Considered

### How to run the daily check

| Option | For | Against |
|--------|-----|---------|
| **`JobScheduler` (platform API)** | Part of Android (the app has minSdk 29). No new library. One periodic job with a network constraint, kept after a restart. The system picks the time, so it respects Doze. | A periodic job runs at a time the system chooses, not at a fixed hour. A job needs a `JobService` in the manifest. |
| WorkManager | Wraps `JobScheduler`. Simple retry and chaining API. | A new library (with its own database) for one daily job. The Play flavor would carry it unless the dependency is limited to the `github` flavor. It adds nothing that one periodic job needs here. |
| `AlarmManager` | Exact time. | Needs a boot receiver to survive a restart, and an exact-alarm permission for an exact time. It ignores the network state. |
| Check only at app start (today) | No new code. | The reason for the ticket: no check on days the app is not opened. |

### How to download the APK, and where to keep it

| Option | For | Against |
|--------|-----|---------|
| **`DownloadManager`, then copy to private storage** | Already in the app. It survives the process ending. It waits for an unmetered network by itself (`setAllowedOverMetered(false)`). | It can write only to external storage, so the file lands there first. |
| Download in the job with `HttpURLConnection` | The file is private from the start. | The job would have to wait for Wi-Fi, resume a broken download and survive a long download. The job has a time limit. |
| A second one-shot job that requires an unmetered network | Platform scheduling. | A second job, its own state, and the same download code. |

## Decision

**Job.** One periodic `JobScheduler` job, `UpdateJobService`, id 3601, once a day (`setPeriodic` 24 h), network required (`NETWORK_TYPE_ANY`), persisted. The job exists only in the `github` flavor. The manifest has the service with `BIND_JOB_SERVICE`, `exported="false"`. A run ends itself after 5 s (`JOB_LIMIT_MS`), or when the platform stops it (#188). Both close the connection. An app start that runs its own check has no such limit. An app start that has just scheduled the job leaves its check to the job, so the limit holds for that check too. The cost: a check that needs more than 5 s is cut, and made again at the next app start or on the next day. The slowest good check in our logs took 4.7 s.

- `setPersisted(true)` needs `RECEIVE_BOOT_COMPLETED`. The `github` manifest declares the permission. It declares no boot receiver: the system brings a persisted job back.
- `UpdateJobs.sync` makes the job match the setting "Check for updates automatically". It runs at app start and when the user flips the switch. On means schedule (and keep an existing job that matches), off means cancel. Calling it again changes nothing.
- A force stop removes the job. The next app start schedules it again.
- **Same job (#93).** `sync` keeps a pending job when its service and its spec version (an extra in the job, `SPEC_VERSION`) match. It does not compare the interval, the flags or the network type, because a phone can report them changed. Raise `SPEC_VERSION` when the job's own settings change. `sync` logs why it schedules, or that it kept the job.
- **One check at a time (#93).** `CheckGate` lets one check run in the process. The daily job and the app-start check skip, and log it, when another check runs. "Check now" and the check after a car session wait for their turn. A running "Check now" only looks at GitHub, so a background check that it makes skip leaves the clean-up, the offer of a stored update and the Wi-Fi download to the next background check (the next app start or daily run). A new job usually runs within seconds (0.2 to 1.5 s seen), but the platform does not promise it. `checkIfDue` makes no check of its own when `sync` just scheduled the job. If the new job waits, the next start or the job run makes the check.

**Check.** The job and the app start run the same flow, `runBackgroundCheck`: one GitHub call, the channel of #87 (`chooseOffer`), a download, the APK checks, then the notification. "Check now" keeps its dialog. The check may use any network. It sends the stored `ETag` as `If-None-Match`, so an unchanged list answers 304 with no body. That saves bandwidth. It does not save rate limit: without a token, GitHub counts a 304 like any other call (observed: three calls to a public releases list, one 200 and two 304, lowered the remaining count three times). The app sends no token. The list and its ETag are stored together. Without a stored list the request is sent without `If-None-Match`.

**Network rule.** The background download calls `setAllowedOverMetered(false)` and `setAllowedOverRoaming(false)`. DownloadManager keeps it queued until an unmetered network exists. A download that the user started from "Check now" may use any network.

**Download and storage.**

- `DownloadManager` writes the file to the app's external files folder, with `VISIBILITY_VISIBLE` (progress only, no second "complete" notification).
- On completion the receiver reads the status from `DownloadManager`. The receiver is exported, so any app can send a completion broadcast. A broadcast counts only for the stored download id, and only when the status is no longer pending, running or paused. Only `STATUS_SUCCESSFUL` goes on. The receiver uses `goAsync()` and a thread, because the next step reads the whole APK. One lock covers the check, the completion handling and the offer, so they run one at a time.
- A completion broadcast can be lost (the system sends none to an app that was force-stopped). Each check asks `DownloadManager` for the stored id. A download that no longer runs is handled then, so its version is not blocked for ever. If the question itself fails, the state and the partial file stay.
- A download address must be `https`, on `github.com`, with no user name and no port other than 443, and under this repository's `releases/download/` path after the path is normalized. A `.` or `..` segment (plain or percent-encoded, `%2e` in any case), an encoded slash and a backslash are refused. GitHub redirects it to its asset host and `DownloadManager` follows the redirect, so only the first host is checked. A release asset above 100 MB (the release APK is about 23 MB) is refused before the download. The downloaded file is checked against the same cap before the copy and again on the private copy. A file above the cap makes the version "rejected". The cap stops a runaway file and leaves room to grow. It does not limit the transfer itself.
- An error from `DownloadManager` (for example, when the Download Manager app is disabled) is caught and logged, so no background thread ends the process.
- The file is copied to `filesDir/updates/update.apk` and the external file is deleted. The checks run on the private copy, so nothing can change the file between the check and the install. The `FileProvider` path for `updates/` is now `files-path`.
- The APK checks: same package name, a higher version code than the installed app, and the same signing certificates (SHA-256 of each signer, from `getPackageArchiveInfo` with `GET_SIGNATURES or GET_SIGNING_CERTIFICATES`; Android 10 reads the certificates of an archive only when `GET_SIGNATURES` is set, and `signingInfo` stays the source). A missing `signingInfo` is a failure, on either side. A failed check deletes the file, offers nothing and writes the reason to the diagnostic log. The log shows the first 8 hex digits of each certificate digest. For an error it shows the exception class. It also shows the message, but only for this code's own `IllegalStateException` (such as "HTTP 404"). The message of any other exception can hold a file path or an address with a query, so it stays out of the log (`logReason`). A unit test pins the flags. Android 10 itself is checked only by that test: no API 29 emulator was run.
- The rejected version (a failed APK check, or a file above the size cap) is remembered, so the daily job does not download it again each day. "Check now" tries it again.
- "Check now" for a version whose Wi-Fi-only background download is queued or paused (it waits for Wi-Fi) removes that download and starts one on any network. The toast "Downloading it now on any network" shows only after the new download started. A download that transfers data is never restarted: the user gets the toast "The update is already downloading." A download that another version replaces is removed from `DownloadManager`.
- The stored APK is deleted at the next check after it is installed (the installed version is not lower), when a newer download replaces it, or when the checks fail.

**Car-session gate.** `isCarSessionActive(ConnectionSnapshot)` is true when `link != NONE` (a cable session started, or a wireless search started) or the phase is attached, streaming or reconnecting. It reads `ConnectionStateHolder`, the state that Home shows. While it is true:

- No update dialog opens, and no "Tap to install" notification, failure notice or rejection notice is posted (a failure is only logged).
- No new download starts, so no download progress notification appears. A "Check now" shows a toast and the check runs again when the session ends. A download that started before the session keeps its own system progress notification: the app cannot hide it.
- No installer starts. A tap on an older "Tap to install" notification during a session does nothing visible: the update is marked "not offered" and offered again when the session ends.

A listener on `ConnectionStateHolder` runs the check again when the session ends. It uses no lock of the app (it only starts a thread), so it cannot block the thread that ends the session. The tap on the notification runs on the main thread and takes no update lock either: it writes one preference value. If the process ends first, the next app start or daily job does the same, because the stored state still says "not offered". `AndroidAutoServer.isRunning()` is not used: it tells whether Android Auto's own server port is open, which is not a session of this app.

**Offer.** The notification says "Hopscreen vX.Y.Z is ready. Tap to install." A preview says so and warns about bugs. The tap opens `InstallUpdateActivity` (explicit intent, not exported, `taskAffinity=""`), which starts the system installer. The system asks for "Install unknown apps" first when needed. A failure to start the installer posts "Update download failed".

## Consequences

- No new library and no new permission except `RECEIVE_BOOT_COMPLETED` in the `github` flavor. The `play` build has none of the job, the service or the permission. `check_manifests.py` fails if the `play` manifest declares the job service, the permission or any class of the update package, and fails if the `github` manifest lacks them.
- The system chooses the run time inside the day. Doze can delay a run. The app start check covers a user who opens the app.
- One update APK takes private storage (about the size of the app) until it is installed or replaced.
- A Preview user whose debug or differently signed build gets a preview APK sees nothing from the daily check: the signature check rejects it and the log says why. A rejection after "Check now" posts a notice (outside a car session).
- The check at app start now downloads on Wi-Fi without a dialog. A user who wants the dialog uses "Check now".
- `ReleaseVersion.judgeRelease` and `UpdateVerdict` are removed. `chooseOffer` holds the one not-newer rule.

## Artifacts

- Issue #36, review notes from #88 and #90
- `app/src/github/kotlin/.../update/` (`UpdateJobs.kt`, `UpdateChecker.kt`, `UpdateRules.kt`, `ApkCheck.kt`, `InstallDecision.kt`)
- `app/src/github/AndroidManifest.xml`, `app/src/github/res/xml/file_paths.xml`
- `.github/scripts/check_manifests.py` and its tests
