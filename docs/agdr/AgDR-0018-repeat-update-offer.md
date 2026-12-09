# Offer a stored update again when it was offered and not installed

**Ticket**: #116
**Date**: 2026-12-08
**Status**: accepted (PR for #116). It adds to AgDR-0012 (the daily update job). Updated for #118: the limit is 20 hours, a failed check has its own reason, and each kind of update notification has its own ID.

## Context

- The app downloads a newer release, checks the APK and posts the "Tap to install" notification (AgDR-0012). The notification goes away when the user taps it.
- The tap opens Android's installer. The user can cancel there. The app does not learn whether the install finished.
- After the first offer the app stored `ready_notified=true`. Every later automatic check then returned without an offer. An automatic check is the check at app start or the daily job.
- A test on 2026-12-08 showed it. The offer came at 17:00:39 and the cancel at 17:01:49. The app start at 17:03:03 offered nothing.
- Only "Check now" or a newer release brought the offer back.
- No update notification may show during a car session (AgDR-0012).

## Options Considered

### How to bring the offer back

| Option | For | Against |
|--------|-----|---------|
| **An automatic check posts the notification again, at most once in 20 hours** | It needs no answer from the installer. It covers a cancelled install and a notification that the user swiped away. It needs one stored time. A plain rule decides, so unit tests cover it. | A user who does not want the update gets one notification a day until a newer release replaces it. |
| Post again at every automatic check | No stored time. | Each app start is an automatic check, so each app start would post a notification. |
| Take the result of the installer and mark the update "not offered" after a cancel | It reacts at the moment of the cancel. | `InstallUpdateActivity` ends when it starts the installer, so it needs a new result path. An offer right after a cancel is unwanted, so a wait time is still needed. It does not cover a swiped notification. |
| Keep the notification after the tap | No new state. | The user can still swipe it away, and then the offer is lost as before. |

### When a repeat is allowed

| Option | For | Against |
|--------|-----|---------|
| **Only when the check read the release list and the channel still offers the stored version** | A release that was withdrawn is not offered again each day. A user who left the Preview channel gets no daily preview offer. | No repeat while the phone is offline at the check. The next check that reads the list makes it. |
| Whenever the stored update is newer than the installed app | It works offline. | The stored update stays until a newer release replaces it. A withdrawn release, or a preview after a change to Stable, would come back every day. |

## Decision

1. The app stores the time of each offer as `ready_notified_at` (wall-clock milliseconds), next to `ready_notified`. An offer is the "Tap to install" notification, or the installer that "Check now" opens.
2. A plain rule, `readyOffer` in `UpdateRules.kt`, decides what a check does with the stored update:
   - The update was not offered yet, or the check is manual ("Check now"): offer it. This is as before.
   - The update was offered 20 hours ago or more, and the release list still offers its version: an automatic check offers it again.
   - The update was offered less than 20 hours ago: do nothing (`TOO_SOON`).
   - The update was offered before, and the check read the list but did not see its version as the newest release of the channel: do nothing (`NOT_LISTED`). The release was withdrawn, or the user changed the channel.
   - The update was offered before, and the check could not read the list (no network, HTTP error): do nothing (`CHECK_FAILED`).
   - What a check passes to the rule comes from `readyAsk`, also in `UpdateRules.kt`. Only the plan `OFFER_READY` (the stored version is the newest release of the channel) passes `STILL_OFFERED`, so only that plan allows a repeat.
3. A state with `ready_notified=true` and no time comes from an older build. The rule counts it as old enough. The next automatic check that reads the list repeats the offer.
4. A stored time that is later than the current time means that the clock was set back. The rule counts it as old enough too. The new offer stores the current time.
5. The other rules stay:
   - Each check first removes a stored update that is not newer than the installed app (`isStale`). So a repeat is always for a newer version.
   - A car session holds a repeat back like a first offer (`offerAction`). The check runs again when the session ends.
   - A newer release replaces the stored update. The new one starts as "not offered", with no time.
   - The stored file passed the APK checks before the app stored it. It stays in private storage, so a repeat offers the same checked file.
   - "Check now" does not change. With "Check for updates automatically" off, no automatic check runs, so no repeat comes.
6. A repeat does not alert again while the earlier "Tap to install" notification is still in the shade (`setOnlyAlertOnce`). When the notification is gone, the repeat alerts like the first offer. `readyNotice` in `UpdateRules.kt` sets this.
7. The log names the reason when a check makes no new offer (`TOO_SOON`, `NOT_LISTED` or `CHECK_FAILED`). It marks a repeat with "(offered again)".
8. The "Tap to install" notification and the failure notice have their own IDs (`UpdateNotice`: 10 and 11). A repeat does not replace a failure notice that still shows. Before #118 both used ID 4, which the shared code also uses for "open the app to reconnect". A test reads the IDs of the shared code and fails on a clash.

### Why 20 hours, not 24

- The daily job (JobScheduler job 3601) uses `setPeriodic` with one day and the default flex. The default flex is the whole period: Android runs the job at most once in each one-day window, at a time it chooses. So two runs can come less than 24 hours apart.
- With a 24-hour limit, a run that comes a few hours early is too soon. The repeat then waits for the run after it, so a repeat from the daily job alone can take about two days.
- With 20 hours, a run that comes up to 4 hours early still repeats the offer. Only a run that comes more than 4 hours early waits for the next one. The v1.0.1 release notes say "at most once a day". 20 hours still fits "about once a day".
- A much shorter limit would let the app starts of one day offer the update more than once.

**The download notification during a car session stays as it is.**

- A download that started before a car session keeps Android's own progress notification during the session. AgDR-0012 records this limit.
- `VISIBILITY_HIDDEN` would hide it. That needs the permission `DOWNLOAD_WITHOUT_NOTIFICATION`, and this change adds no permission.
- The other way is to remove the download when a session starts, and to start it again after the session. This change does not do that, for three reasons:
  - A wireless search counts as a session. The app starts a search when it opens with a remembered car. Each search would throw away a running download.
  - A download that the user started on mobile data would load the same data again.
  - It needs a listener on the session state while a download runs, and a test in a car. A unit test cannot cover it.
- The comment on `download()` in `UpdateChecker.kt` states the limit: the app does not hide the notification.

## Consequences

- A user who cancels the installer, or swipes the notification away, gets the offer again. It comes at the first automatic check that runs 20 hours or more after the last offer.
- Android chooses the time of the daily job inside each day. The daily run that comes 20 hours or more after the last offer repeats it. Most runs are about a day apart, but two runs can be closer, and then the repeat waits one more run. An app start after the 20 hours repeats it at once.
- A user who never installs the update gets about one notification a day. Two settings stop it: "Check for updates automatically" in the app, and the "App updates" notification channel in Android.
- The 20 hours count from the last offer, not from the tap. A user who cancels a day after the offer can get the next offer at the next automatic check.
- Unit tests cover the rule and the stored state. A phone check with a release-signed build is still open. It covers the notification after 20 hours, and the quiet repeat while the old notification shows.
- A "Tap to install" notification that a build before #118 posted (ID 4) is not replaced by a post of this build (ID 10). The update that installs this build makes the stored update stale, so no new offer of that version comes.

## Gaps kept as they are (#118)

**The newest release has no usable APK.**

- Then the check takes the download path. `download()` logs the reason and starts nothing. An older stored update waits, and the check makes no offer of it.
- The app keeps this. The release workflows (`release.yml`, `preview.yml`) publish a release with exactly one APK and check the assets before they publish. A release with no APK is a hand-made release.
- The check sees only the newest release of the channel. It cannot tell whether the older stored release is still listed or was withdrawn. An offer of it could bring back a withdrawn release, which the `NOT_LISTED` rule is there to stop.
- "Check now" still finds the newest release and opens its page.

**The "Install unknown apps" screen on the first tap.**

- Seen once in the emulator test of #117: on a fresh install, the first tap opened Android's "Install unknown apps" screen. After the user allowed it and went back, the app showed Home, not the installer, and the notification was gone.
- The app keeps this here. A fix must check `canRequestPackageInstalls()` before the installer starts and go on to the installer after the settings screen. That flow is Android's own and can differ between Android versions. It needs a test on more than one Android version, and no unit test can cover it.
- The repeat brings the offer back at the first automatic check 20 hours or more after the last offer, and "Check now" offers it at once.

## Artifacts

- Issue #116
- Issue #118
- `app/src/github/kotlin/.../update/UpdateRules.kt` (`readyOffer`, `ReadyOffer`, `REPEAT_OFFER_MS`, `readyAsk`, `ListLook`, `UpdateNotice`, `readyNotice`)
- `app/src/github/kotlin/.../update/UpdateChecker.kt` (`offerWhenFree`, `storedReady`, `markNotified`, `post`)
- `app/src/testGithub/kotlin/.../update/RepeatOfferTest.kt`
