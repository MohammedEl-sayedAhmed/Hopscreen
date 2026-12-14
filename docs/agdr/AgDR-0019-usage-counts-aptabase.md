# Anonymous usage counts through Aptabase, with our own sender

**Ticket**: #162
**Date**: 2026-12-13
**Status**: accepted (PR for #162). It updates [AgDR-0005](AgDR-0005-website.md): the website now sends counts. It keeps [AgDR-0012](AgDR-0012-daily-update-job.md): `JobScheduler`, no WorkManager.

## Context

- Hopscreen sends no usage data today. `CrashMarker.kt` says "there's no telemetry backend". The project does not know how many installs exist, which cars work, or what breaks.
- The owner made these decisions for v1.1.0 on 2026-12-11, in two rounds of picks:
  - Usage counts go to Aptabase, in its EU region. They are on by default.
  - The app sends nothing before a first-start notice. A Settings switch turns the counts off.
  - The project learns which car models run Hopscreen, to list them as tested.
  - Preview builds send counts too, marked `build: preview`.
  - Website page views and download clicks go to a second Aptabase app. The project also counts GitHub release downloads.
- On 2026-12-13 the owner made the two Aptabase apps, "Hopscreen" and "Hopscreen website". Their keys are the repository variables `USAGE_KEY_GITHUB` and `SITE_COUNTS_KEY`.
- The Aptabase account is on the free plan: 20,000 events a month for all its apps. Sedjem uses the same account. It sent 98 events in December up to 2026-12-13.
- The app is not on Google Play (#21). The `play` flavor must send nothing until its Data safety form exists.
- A phone in a car is often offline. Aptabase refuses an event whose timestamp is more than 1 day old (`EventBody.cs` in the Aptabase server source).
- Aptabase publishes no page for its event API. The server source is the reference: `POST https://eu.aptabase.com/api/v0/events`, a JSON array of at most 25 events, with the header `App-Key`.

## Options Considered

### The client in the app

| Option | For | Against |
|--------|-----|---------|
| Aptabase Kotlin SDK (`com.github.aptabase:aptabase-kotlin:0.1.0`, MIT) | About 10 lines to call. | No queue and no retry: a failed post is lost. It stamps each event when the app calls it, so the server refuses a late weekly event. It gives no place for an allow-list check. One session id, kept until 1 hour without an event, links the events of one run. It is on JitPack only, and it puts `androidx.test:monitor` in the release classpath. |
| **Our own sender in `src/main`** | A queue on the phone, and a retry. A timestamp at send time. One check, `checked()`, is the only path to the network. No new dependency. | About 400 lines of Kotlin with tests (estimate). It must follow Aptabase's `v0` API. |

The design also said "the SDK always sends the phone model". The owner now wants the phone model (see "Values that the owner added"), so that point no longer counts. The other points still decide.

### How the app sends

| Option | For | Against |
|--------|-----|---------|
| **One-shot `JobScheduler` job** | A platform API, as in AgDR-0012. The queue is a file, so the job keeps no state. | The job is not persisted, because the `play` manifest must not get `RECEIVE_BOOT_COMPLETED`. The next app start schedules it again. |
| WorkManager | A simple retry API. | A new library with its own database. AgDR-0012 rejected it for the same reason. |

### Where the key lives

| Option | For | Against |
|--------|-----|---------|
| In the source code | Simple. | Local builds and forks send into the owner's data. The secret scan reports it. |
| A GitHub secret | Hidden in CI logs. | It suggests that the key is secret. Anyone can read it in the APK. |
| **A GitHub variable that `release.yml` and `preview.yml` pass to Gradle** | A local build and a fork have no key and send nothing. It is honest: the key is public. | A release built outside CI sends nothing. |

### The default

| Option | For | Against |
|--------|-----|---------|
| **On by default, after a one-time notice, with a switch to turn it off** (the owner's decision) | Counts from most installs. Sedjem does the same. | A strict reading of ePrivacy Article 5(3) needs consent before an app reads data from the phone. France (CNIL) exempts audience measurement with conditions. Germany may not. |
| Off by default (opt-in) | No Article 5(3) risk. | Few drivers would turn it on. |

### Car model values (pick N1)

| Option | For | Against |
|--------|-----|---------|
| A. A fixed list of models in the app | The lowest risk. | It names only cars that the app already knows: one car today. |
| B. The QDLink codes and the project base | Low risk. Every car of one model sends the same codes. | A CarbitLink car gives only its make. |
| **C. B, plus the CarbitLink `carBrand` and `carModel` texts after a strict pattern** (the owner's pick) | It names QDLink and CarbitLink cars. Most cars that owners reported are CarbitLink cars. | The car wrote the text, so the risk is higher than B. |

### The public list of tested cars (pick N2)

| Option | For | Against |
|--------|-----|---------|
| **No 3-install rule. Names by hand, two levels, no counts** (the owner's pick) | A model shows after its first working report. | A model on the list tells that at least one person with that car uses Hopscreen. |
| Show a model only after 3 installs | It is harder to guess who the driver is. | Most models stay hidden for months. |

### Other compatibility values (pick N7)

The design marked 10 values "send" and 6 values "do not send". The owner picked all 16. The next section lists the 6 added values.

## Decision

### Events

The app sends five events. Each value is a whole number, a value from a fixed list, or a text that passed a strict pattern. `checked()` drops any event that differs from the tables in `docs/usage-counts.md`.

| Event | When | What it holds |
|-------|------|---------------|
| `install` | Once, the first time the counts are allowed | Nothing |
| `active_month` | The first run in a calendar month (UTC) | Months since install, flavor, release or preview, update settings, phone maker and model, chip maker, Android Auto version, audio route, picture settings with the custom size, Android Auto picture size, frame-rate setting, encoder maker class, the location setting, and the number of car profiles |
| `week_summary` | The first run after an ISO week (UTC) that had counts | Days used, starts, sessions by link and by protocol, sessions with a picture, minutes, time to the first picture in ranges, link failures, reconnects, "not found" searches, "not responding" pages, crashes, ANRs, log shares and uploads, update installs |
| `crash` | The next start after a crash, at most 3 a week | Exception type from a fixed list, the top frame in Hopscreen's own code, its line, the thread kind, and whether a car session was active |
| `car_month` | The first run after a month ended, one event for each car, at most 5 | Protocol, make from a fixed list, the QDLink codes and project base, the CarbitLink `carBrand` and `carModel` texts, the screen-unit name, the car software version, links that worked, a range of sessions, the best result, and the screen size |

Change on 2026-12-13 (#167): `week_summary` first held the sessions with a low frame rate. The frame counter (`FrameRateCounter`) gives only the rate of the last second and a total since the app start, not an average for one session. So that count left the table.

How the app counts (#167), where the table above leaves the meaning open:

- A session runs from the link start (a cable session or a wireless search starts) to the link end. A replug, or a reconnect that the service makes in the meantime, is part of the same session.
- `sessions` and the counts by link and by protocol: the first streaming phase of a session. `to_stream_*`: the seconds from the link start to that phase.
- `reconnects`: each later streaming phase in the same session.
- `link_failures`: a session that ends before the streaming phase (before the picture). "Stop" (in the notification) and "Disconnect" (on Home) before the picture are not link failures: both send the stop action of the service, and `Usage.linkStopped()` marks the session before the link ends. An unplug before the picture is a link failure. A wireless search that found no car, or found Wi-Fi off, is not one either. `wireless_not_found` counts the search that found no car. Change on 2026-12-14 (#173): this line said "a search or a cable session that the user stops" and did not name the unplug.
- `aa_not_responding`: at most once in each session, when the car shows the "Android Auto isn't responding" page. The retry cycles of the same stall add no count.
- `starts`: once for each app process that shows a screen. A process that only runs a job or a receiver counts no start.
- `crashes`, `anrs` and `native_crashes`: from Android's records of the app's exits (Android 11 and newer) that are newer than the last look. The app looks when it shows a screen or a car link starts, and when the user turns the counts on. A look while the counts are not allowed does not count as done. The first allowed look (at "OK" on the first-start notice, or the switch on in Settings) counts nothing and keeps the time of the newest exit. So a crash after "OK" is counted at the next start. Android 10 counts none.
- `crash` (#168): the crash handler writes the five values to a small file, only while the counts are allowed. It makes no request. The next start queues the event and deletes the file. `type` is the exception's class, or its nearest parent class, in the list. An exception of `android.media.MediaCodec` is `MediaCodecException`. The cause of the exception is not used. `frame` and `line` come from the top frame of a class in the app's package. When that frame does not fit the pattern, the event holds `frame: none` and `line: 0`. `thread` comes from the thread name: `job` is the update job and the `usage` thread. The limit of 3 a week counts the events that enter the queue in the ISO week (UTC) of the start that queues them. The switch "off" keeps that number, so turning the counts off and on again does not reset the limit of 3 in the week. The fields of every event (`appVersion`, `osVersion`, `locale` and the others) come from the next start that queues the event, not from the run that crashed. After an update between the crash and the next start, `appVersion` is the new version. The crash event adds nothing to `crashes`.
- `update_installs`: at the next update check after the downloaded update is installed. With the automatic check off, the count can come late or not at all. This count does not mark a day of use, because the daily job can make it with no use of the app.
- `log_uploads`: 0 until the log upload exists (#171).
- `aa_resolution`: the picture size of the last Android Auto session. Before the first Android Auto session, the app sends the size that the settings ask for.
- `car_month` (#169): the phone keeps the values of each car in `usage.json`, by month (UTC) and by the SHA-256 of `CarCodes.key` (64 hex characters, so a car that sends very long codes cannot make the file large). No event holds the key or its hash. A file of an older version that holds raw keys still loads; each raw key becomes its hash. A session counts for a car when the car says who it is in it (QDLink `CAR_INFO`, CarbitLink `CLIENT_INFO`). When the same car says it again in the same session, the session counts once. A car that speaks outside a session counts nothing. A session counts in the month (UTC) in which the car said who it is. Later changes of that session, such as its result, go to that month's record, also after UTC midnight at the end of the month. Once a tick has queued the `car_month` events of a month, the phone keeps no change for that month or an earlier one, so no car gets a second event and no queued event changes. Clock limit (#169, PR #186): after a tick queued the `car_month` events of a month, also a wrong future month (the phone clock set ahead, then back), the phone keeps no car values for that month or an earlier one until the real date passes it. `result` is the best result of the car's sessions in the month. `cable` and `wireless` are 1 when one of these sessions used that link. The codes, the texts and `car_sw` come from the car's last session in the month. `make` and `project` come from the row of the QDLink app's car table when the phone has one, else from Hopscreen's own list (`KnownCars`). When the row's value becomes `other` or `none` and the list has a real value, the value from the list stays. For a CarbitLink car, `carBrand` gives `make` when it names a make of the list. `screen` and `portrait` come from the first screen size of a session: QDLink `CAR_INFO`, else the car's capture request. With the same number of sessions, the better result goes first. The phone keeps at most 20 cars in a month. The switch "off" deletes the car values with the week counts.

Fields of every event: `osName` `Android`, `osVersion`, `locale`, `appVersion`, `engineName` `android-sdk`, `engineVersion` (the SDK level), `sdkVersion` `hopscreen-usage@1`, and `isDebug`. The app sends no `appBuildNumber`.

The best result of a car in a month is `picture` when the car showed the picture at least once (`carShowsPicture`). It is `streamed` when a session reached the streaming phase with no proof of the picture, and `failed` when no session reached it. `picture` is the "worked" signal.

The text pattern: the app trims the text, makes it upper case and joins runs of spaces. The result must match `[A-Z0-9][A-Z0-9 +.-]{0,23}` and must hold no run of 5 or more digits. It must also hold no 7 or more digits that only spaces, dots, hyphens or plus signs split (a phone number), and no 8 or more hex digits in a row with both digits and letters, also inside a longer word (an ID or a hash, such as a `HUID`). An empty text becomes `none`. A text that fails becomes `other`. A code that fails its pattern becomes `none`. The QDLink codes and the project base also refuse a run of 5 digits and such hex digits. The phone-number, hex and code rules are from #164.

### Values that the owner added (pick N7)

| Value | Event and prop | Form |
|-------|----------------|------|
| Phone model (`Build.MODEL`) | `active_month.phone_model` | The text pattern, or `other` |
| Chip maker | `active_month.chip` | `Build.SOC_MANUFACTURER` (Android 12 and newer), mapped to `qualcomm`, `mediatek`, `samsung`, `google`, `hisilicon`, `unisoc` or `other`. `unknown` below Android 12. |
| Custom picture size | `active_month.custom_width`, `custom_height` | Whole numbers from 0 to 4,096. Both are 0 when the size is automatic. |
| Seconds until the first picture | `week_summary.to_stream_0_9`, `to_stream_10_29`, `to_stream_30_59`, `to_stream_60_plus` | Counts of sessions, by the seconds from the link start to the streaming phase. The app takes the time from `ConnectionStateHolder` changes, not on the link thread. |
| Screen-unit name (`HUName`) | `car_month.hu_name` | The text pattern, or `other`. `none` for a QDLink car, because only CarbitLink cars send `HUName`. |
| Car software version | `car_month.car_sw` | From QDLink `CAR_INFO`: `PlatformVersion`, or `Version` when `PlatformVersion` is empty. It must match `[0-9A-Z][0-9A-Z.-]{0,15}`, and hold no run of 5 or more digits and no hex digits of the text pattern, or it becomes `other` (both rules are from #164: see "Free text from the car"). `none` for a CarbitLink car. |

### Never sent

`checked()` has no field for these values, so they never leave the phone:

- The car's IDs: `HUID`, `CarUUID`, `ProjectID`, and the hash in `CarCodes.key`. The car's own name field (`CarName`). USB accessory strings.
- `CarCodes.ownName`. In the code it holds the CarbitLink `carBrand` and `carModel` and also the QDLink `CarName`. The sender reads `carBrand` and `carModel` from the CarbitLink client info, each through the text pattern.
- Location, speed, heading, altitude and time zone.
- App names, media titles, navigation targets, contacts, call data, or anything that Android Auto shows.
- Exception messages, full stack traces and log lines. The `crash` event holds only the top frame in Hopscreen's own code and its line.
- The time or length of one session. Only week totals leave the phone.

### Sending

- Callers only add to a queue. One single-thread executor, `usage`, does the work. No usage code runs on a link, video or audio thread, with one exception: the crash handler. `Usage.crashed()` runs on the crashing thread, which can be a link, video or audio thread, because the process can end before another thread runs (#168). It only writes the small crash file.
- A tick runs 20 seconds after app start and when a car session ends. It queues what is due and schedules the job.
- Job id 3602 is one-shot, not persisted, and needs a network that is not roaming. Its backoff is 1 hour, exponential.
- The job sends nothing while `isCarSessionActive` is true. That rule moves from `src/github` to `src/main`, so both flavors use it.
- One request holds at most 25 events. Timeout 10 seconds. The sender follows no redirect.
- Each event gets its `timestamp` and a new numeric `sessionId` at send time. Aptabase reads a numeric id as the seconds since 1970 times 100,000,000, plus a random part below 100,000,000. It refuses an id that starts more than 7 days ago or more than 10 minutes ahead (`EventBody.ValidateNumericSessionId`).
- In a batch, the server answers 200 with `{}` and no `error` for an event that it refuses (`EventsController.cs`). The sender cannot see that refusal, so a unit test pins the form of each event field.
- HTTP 200 without `error`: sent. HTTP 200 with `error`, or another 4xx: dropped, because a resend changes nothing. No answer, 408, 429 or 5xx: kept for the retry.
- The queue holds at most 100 events. The oldest event goes first. The queue and the counts are in `filesDir/usage.json`, written through a temp file and a rename. Backup already excludes every file.

### Key and flavors

- `BuildConfig.USAGE_KEY` comes from the Gradle property `usageKeyGithub` or `usageKeyPlay`. `release.yml` and `preview.yml` pass `vars.USAGE_KEY_GITHUB`. v1.1.0 has no `play` key.
- An empty key, or a key that does not match `A-EU-[A-Za-z0-9]{1,64}`, turns the feature off: no counts, no requests, no notice and no switch.
- A debug build never sends. A developer can test with `-PusageTestKey=<key>`. That build sends `isDebug: true`, and Aptabase keeps debug events apart.
- Unit tests use a stand-in transport on the loopback address.

### Notice and switch

- One dialog at app start, shown once, to new installs and to installs that update to v1.1.0. It does not open during a car session.
- The dialog holds a short text, a "Details" part, a link to the privacy page and one button, "OK". The short text says that the counts are on and that the user can turn them off in Settings, Privacy. The dialog closes only with "OK". Counting starts after "OK".
- "Details" names the groups of values that leave, including the phone model, the car's make and model, the screen-unit name and the car software version. It ends with "The privacy notice lists each value." The privacy page lists each value before the release that shows the notice (#173).
- Change on 2026-12-13 (#166): this record first said that "Details" names each kind of value. The review found that the approved text left out about 15 values, such as app starts, "not responding" pages and the link type. The owner compared a full list in "Details" with groups plus a list on the privacy page, and picked the groups.
- The switch "Send anonymous usage counts" sits in Settings, group "Privacy". Off deletes the queue, the week counts and the car values, and cancels the job. It keeps the install day, so a later switch-on counts no second install. It also keeps the number of `crash` events of the week, so the weekly limit of 3 still holds after a switch-on (#168).
- Change on 2026-12-13 (#166): the first design put the switch on the dialog too. The owner compared three forms on the emulator mock-ups: the switch on the dialog, "Allow" and "Don't allow" buttons, and "OK" only. The owner picked "OK" only. The counts stay on by default after the notice, as this record decides. The design had listed "the switch sits on the notice itself" as one thing that lowers the ePrivacy risk; the text on the notice that names the Settings switch takes its place, and the risk is somewhat higher.
- The Arabic texts follow AgDR-0016 (bidi isolates).

### Website

- `site/counts.js` is a port of Sedjem's script. It sends `page_view` and `download` events with fixed values. It sets no cookie and stores nothing. It sends nothing with Do Not Track or Global Privacy Control, in an automated browser, or on another host.
- The values (#172), as the privacy page lists them. `page_view`: `page` (home, help, privacy, 404), `lang` (en, ar), `device` (phone, tablet, desktop), `theme` (light, dark, system), `referrer` (the host of the site that linked here) and `source` (none, linkedin, x, facebook, reddit, youtube, telegram, whatsapp, email; read from `?source=`, `?ref=`, `?src=` or `utm_source=`). `download`: `file` (apk), `place` (header, download), `page` and `lang`. Each event also holds the browser's language, the system in one word, the app version that the page offers, and a random number for the page visit that the browser does not keep. The script sends each event alone to `/api/v0/event`.
- `pages.yml` passes `vars.SITE_COUNTS_KEY` to `build.py --counts-key`. Without a key, `build.py` leaves the script out, so a pull-request build sends nothing.
- The CSP of `base.html` and `404.html` adds `connect-src https://eu.aptabase.com`.
- `site/tests/test_site.py` refuses `fetch(`, `sendBeacon` and any `https://` address in a script, and any `http` in the CSP. The website build ticket changes those tests to allow `https://eu.aptabase.com` only, and nothing else.

### Download counts

- `.github/scripts/repo_stats.py`, run once a day by `stats.yml`, reads the releases list through the REST API. It saves each asset's `download_count` to `downloads.csv` on a `stats` branch. The totals count the `.apk` files only, not `SHA256SUMS.txt`.
- A download is not an install. The in-app updater downloads each new APK from the same address (AgDR-0012). The `install` event counts new installs.
- Updated by #174: the same run also keeps clones, page views, referrers, stars and forks, as the Sedjem script does. GitHub keeps clones and views for 14 days only. To read them, the run needs a fine-grained token for this repository only, with "Administration: Read-only" access, in the `STATS_TOKEN` secret. The token can read the repository settings but cannot change anything. A run that cannot read the traffic saves the rest and then fails, so a lost day shows. Without the token, the downloads, stars and forks are still kept.

### Totals and the tested-cars list

- The owner exports the Aptabase data by hand once a month. The exports stay out of the repository.
- `tools/usage_totals.py` makes the public totals. A country, a version or a car make shows only with at least 3 installs in the month. It skips any event that the app or the site could not have sent.
- The tested-cars list has no 3-install rule. `tools/car_names.toml` maps a car key to a public name. The owner writes each line by hand.
- An entry holds the protocol, the links, the best result and a level: `reported` for 1 or 2 events with `picture`, `confirmed` for 3 or more. It holds no count, country, month, phone or Android version.
- A value without a name is printed on the owner's screen only. It never goes into the repository.
- The README and the website show the list with the line "Reported by the app. The project did not test each car."

## Consequences

- **Article 5(3) risk.** Notice and opt-out fit the GDPR basis of legitimate interest (Article 6(1)(f)). They do not meet a strict reading of ePrivacy Article 5(3) in a state without an audience-measurement exemption. The owner decided "on by default" and carries this risk. A change to opt-in is one default value.
- **The added values make an install easier to single out.** The phone model, the screen-unit name, the car software version and the custom size can each be rare. Aptabase adds the country and the region from the IP address. It also adds a code that changes each day and links the events of one day (`DailyUserHasher.cs`). For the app, the code is made from the IP address, the Android version, the app version and the phone's language, which the app sends as its `User-Agent` (`UsageWire.userAgent`). For the website, it is made from the IP address, the system and the browser's language (`EventsController.cs`). So while Hopscreen has few installs, one row of the owner's export can be one install. No row holds a name or an ID that lasts more than one day. The exports stay off the repository and off public pages. The privacy page and `docs/usage-counts.md` list each of these values.
- **Free text from the car.** No log sample shows yet what CarbitLink cars send as `HUName`, or whether a driver can change it. Our test car (QDLink) sends `Version` "2.0" and an empty `PlatformVersion`. The patterns turn a long number or a name in another script into `other`. Look at the real values in the first monthly export.
- **False events.** Anyone can send events with the public key. The totals skip events that the app could not send, and the owner names each public car by hand. The owner can delete the Aptabase app and use a new app and key in the next release. For an unknown key, the server answers 200 with `error` and drops the events (`ResolveAppKeyAttribute.cs`).
- **Allowance.** An install with one car sends about 8 events a month. The 20,000 events of the free plan, shared with Sedjem and the website, cover about 2,000 such installs (estimate). The limit is for the whole account, so an overrun also affects Sedjem. In the server source, the first month over the limit hides the dashboard and keeps the events. The server drops events at 120% of the limit, or in a second month in a row over it (`OveruseRules`, `AccountLock.cs`). This is not verified for the hosted service.
- **Retention.** Aptabase keeps events for up to 5 years (`EventRow.cs`). The privacy page says so, and it also names the region and the daily code.
- No new library and no new permission. The `play` build sends nothing in v1.1.0.
- Code comments that become false change in the same pull requests: `CrashMarker.kt`, `HopscreenApplication.kt`, and the first comment of `data_extraction_rules.xml` ("Nothing of the app leaves the phone").
- A test compares `docs/usage-counts.md` with the tables in the code, in both directions.
- **Rollback.** Build a release without `usageKeyGithub`: it sends nothing and shows no switch. To stop installed versions, the owner deletes the Aptabase app. The server then answers 200 with `error`, and the sender drops each batch. Remove `SITE_COUNTS_KEY` to stop the website counts.

## Artifacts

- Ticket #162, and the v1.1.0 build tickets that follow it
- Repository variables `USAGE_KEY_GITHUB` and `SITE_COUNTS_KEY`, and the repository secret `STATS_TOKEN`
- `.github/scripts/repo_stats.py` and `.github/workflows/stats.yml` (#174)
- The `usage` package in `src/main`: the event tables, `checked()`, `usage.json` and the month and week logic (#164)
- The sender, job 3602, the build keys (`usageKeyGithub`, `usageKeyPlay`, `usageTestKey`) and the key check in `build-apk.yml` (#165)
- The first-start notice (`ui/UsageNotice.kt`) and the switch in Settings, Privacy (#166)
- Aptabase server source (`EventsController.cs`, `EventBody.cs`, `ResolveAppKeyAttribute.cs`): <https://github.com/aptabase/aptabase>
- Aptabase privacy policy and DPA: <https://aptabase.com/legal/privacy>, <https://aptabase.com/legal/dpa>
- `docs/usage-counts.md` and the privacy page of the website (#173). `UsageCountsDocTest` compares `docs/usage-counts.md` with the tables in the code.
- `site/counts.js` (#172)
- To come: `tools/usage_totals.py`, `tools/car_names.toml`
