# Usage counts

Hopscreen sends anonymous usage counts to Aptabase, in its EU region. This page lists every event, every field, every value and every pattern that the app can send. The decision is [AgDR-0019](agdr/AgDR-0019-usage-counts-aptabase.md). The privacy page of the website says the same for users, in English and Arabic: <https://mohammedel-sayedahmed.github.io/Hopscreen/privacy/>.

The tables below are the tables of the code (`UsageTables.kt` and `UsagePatterns.kt` in `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/usage/`). The one path to the network, `checked()`, drops an event when its name, a field or a value differs from these tables. The unit test `UsageCountsDocTest` compares this page with the code in both directions. A change to one fails the test until the other changes too.

## Which builds send

- The app from GitHub Releases (the `github` flavor) sends the counts. Previews send them too, with `build: preview`.
- A build sends only when it has a key of Aptabase's EU region. `release.yml` and `preview.yml` pass the repository variable `USAGE_KEY_GITHUB` to Gradle as `-PusageKeyGithub`.
- The `play` flavor has no key in v1.1.0, so it sends nothing. Hopscreen is not on Google Play.
- A local build and a debug build have no key, so they send nothing and show no notice and no switch. A copy of the code that someone else builds sends nothing to the project, unless that person adds the project's public key (`-PusageKeyGithub`). A developer can test with `-PusageTestKey=<key>`. That debug build sends `isDebug: true`.

## When the app sends

- The app counts and sends nothing before the user taps "OK" on the first-start notice. The notice does not open during a car session.
- A tick runs 20 seconds after the app starts and when a car session ends. It queues the events that are due and schedules job 3602.
- Job 3602 sends when the phone has a network that is not roaming. It sends nothing during a car session. It retries after 1 hour, then after a time that doubles each time.
- One request holds at most 25 events. At most 100 events wait on the phone, and the oldest goes first.
- Each event gets its `timestamp` (the send time) and a new random numeric `sessionId` when it is sent. No two events share a `sessionId`.
- The request goes over HTTPS to `https://eu.aptabase.com/api/v0/events`, with the headers `App-Key` (the key) and `User-Agent`. The `User-Agent` is `Android/{osVersion} Hopscreen/{appVersion} {locale}`, for example `Android/14 Hopscreen/1.1.0 ar-EG`.

## Events

Each value is a whole number, a value from a fixed list, or a text that passed a pattern. Each field is in every event of its kind.

### `install`

Sent once, the first time the counts are allowed (at "OK" on the notice). Turning the counts off and on again sends no second `install`. It has no field of its own, only the fields of every event.

### `active_month`

Sent at the first tick in a calendar month (UTC).

| Field | Values | Meaning |
|---|---|---|
| `month` | pattern `month` | The month, such as `2026-12`. |
| `install_age` | one of `0`, `1`, `2`, `3-5`, `6-11`, `12+` | Calendar months since the install day. |
| `flavor` | one of `github`, `play` | The build flavor. |
| `build` | one of `release`, `preview` | A release, or a preview such as `1.1.0-preview.4`. |
| `update_check` | one of `on`, `off`, `none` | The automatic update check. `none` in the `play` flavor, which has no update code. |
| `update_channel` | one of `stable`, `preview`, `none` | The update channel. `none` in the `play` flavor. |
| `phone` | one of `samsung`, `xiaomi`, `oppo`, `vivo`, `realme`, `honor`, `huawei`, `google`, `oneplus`, `motorola`, `nokia`, `tecno`, `infinix`, `other` | The phone maker (`Build.MANUFACTURER`). Redmi and POCO phones are `xiaomi`. HMD Global phones are `nokia`. |
| `phone_model` | pattern `text`, else `none` or `other` | The phone model (`Build.MODEL`). |
| `chip` | one of `qualcomm`, `mediatek`, `samsung`, `google`, `hisilicon`, `unisoc`, `other`, `unknown` | The chip maker (`Build.SOC_MANUFACTURER`). `unknown` below Android 12 and when the phone does not say. |
| `aa_major` | whole number from `0` to `99` | The first number of the Android Auto version. 0 when Android Auto is not installed or the version is unknown. |
| `aa_minor` | whole number from `0` to `99` | The second number of the Android Auto version. 0 when unknown. |
| `audio_route` | one of `bt_preferred`, `device_only`, `phone_direct` | The sound setting. |
| `resolution` | one of `auto`, `custom` | The picture size setting. |
| `custom_width` | whole number from `0` to `4096` | The custom picture width. 0 when the size is automatic. |
| `custom_height` | whole number from `0` to `4096` | The custom picture height. 0 when the size is automatic. |
| `aa_resolution` | one of `480p`, `720p`, `1080p`, `other` | The picture size of the last Android Auto session, by its short side. Before the first session, the size that the settings ask for. |
| `fps_setting` | one of `30`, `60`, `other` | The frame-rate setting. |
| `encoder` | one of `qcom`, `exynos`, `mtk`, `google-sw`, `hisi`, `unisoc`, `other` | The maker class of the phone's first H.264 encoder. `google-sw` is Android's software encoder. |
| `send_location` | one of `on`, `off` | The setting "Send location to the car". The location itself is never sent. |
| `cars_saved` | one of `0`, `1`, `2`, `3+` | The number of saved car profiles. |

### `week_summary`

Sent at the first tick after an ISO week (UTC) that has counts, one event for each such week. A week with no count sends nothing.

How the app counts:

- A session runs from the link start (a cable session or a wireless search starts) to the link end. A replug, or a reconnect that the service makes in the meantime, is part of the same session.
- The streaming phase is the time in which Android Auto streams the picture to the car.

| Field | Values | Meaning |
|---|---|---|
| `week` | pattern `week` | The ISO week, such as `2026-W51`. |
| `days_used` | whole number from `0` to `7` | Days of the week with a count that marks use. An update install does not mark a day of use. |
| `starts` | whole number from `0` to `10000` | App processes that showed a screen. A process that only runs a job or a receiver counts no start. |
| `sessions` | whole number from `0` to `10000` | Sessions that reached the streaming phase. |
| `sessions_cable` | whole number from `0` to `10000` | Those sessions over a cable. |
| `sessions_wireless` | whole number from `0` to `10000` | Those sessions over Wi-Fi Direct. |
| `sessions_carbitlink` | whole number from `0` to `10000` | Those sessions with a CarbitLink car. |
| `sessions_qdlink` | whole number from `0` to `10000` | Those sessions with a QDLink car. |
| `sessions_picture` | whole number from `0` to `10000` | Sessions in which the car showed the picture (`carShowsPicture`). |
| `minutes` | whole number from `0` to `20160` | Minutes in the streaming phase. |
| `to_stream_0_9` | whole number from `0` to `10000` | Sessions that reached the streaming phase 0 to 9 seconds after the link start. |
| `to_stream_10_29` | whole number from `0` to `10000` | The same, 10 to 29 seconds. |
| `to_stream_30_59` | whole number from `0` to `10000` | The same, 30 to 59 seconds. |
| `to_stream_60_plus` | whole number from `0` to `10000` | The same, 60 seconds or more. |
| `link_failures` | whole number from `0` to `10000` | Sessions that ended before the streaming phase (before the picture). "Stop" and "Disconnect" before the picture are not failures. An unplug before the picture is one. A wireless search that found no car, or found Wi-Fi off, is not one either. |
| `reconnects` | whole number from `0` to `10000` | Each later streaming phase in the same session. |
| `wireless_not_found` | whole number from `0` to `10000` | Wireless searches that found no car. |
| `aa_not_responding` | whole number from `0` to `10000` | Sessions in which the car showed the "Android Auto isn't responding" page. At most one in each session. |
| `crashes` | whole number from `0` to `10000` | Crashes of the app, from Android's records of the app's exits (Android 11 and newer). |
| `anrs` | whole number from `0` to `10000` | Times the app did not respond (ANR), from the same records. |
| `native_crashes` | whole number from `0` to `10000` | Native crashes, from the same records. |
| `log_shares` | whole number from `0` to `10000` | Times "Send logs" opened the share sheet. |
| `log_uploads` | whole number from `0` to `10000` | Always 0: v1.1.0 has no log upload. |
| `update_installs` | whole number from `0` to `10000` | Updates that the app downloaded and that are now installed. The count comes at the next update check. |

The app looks at the exit records when it shows a screen, when a car link starts, and when the user turns the counts on. The first allowed look counts nothing. Android 10 counts no crash and no ANR.

### `crash`

When the app crashes, the crash handler writes the five fields below to a small file (`usage-crash.json`), only while the counts are allowed. It makes no request. The next start queues the event and deletes the file. So the fields of every event (`appVersion` and the others) come from that next start, not from the run that crashed. At most 3 `crash` events enter the queue in one ISO week (UTC). The `crash` event adds nothing to `crashes`.

| Field | Values | Meaning |
|---|---|---|
| `type` | one of `NullPointerException`, `IllegalStateException`, `IllegalArgumentException`, `IndexOutOfBoundsException`, `ClassCastException`, `ConcurrentModificationException`, `ArithmeticException`, `NumberFormatException`, `SecurityException`, `IOException`, `SocketException`, `SocketTimeoutException`, `SSLException`, `EOFException`, `FileNotFoundException`, `MediaCodecException`, `OutOfMemoryError`, `StackOverflowError`, `TimeoutException`, `RemoteException`, `other` | The class of the exception, or its nearest parent class in the list. An exception of `android.media.MediaCodec` is `MediaCodecException`. The cause of the exception is not used. |
| `frame` | pattern `frame`, else `none` | The top stack frame in Hopscreen's own code, as `Class.method` without the package. `none` when no frame is in Hopscreen's code or the frame does not fit the pattern. |
| `line` | whole number from `0` to `99999` | The line of that frame. 0 when it is not known. |
| `thread` | one of `main`, `link`, `aa`, `video`, `job`, `other` | The kind of thread, from its name. `job` is the update job and the `usage` thread. |
| `in_session` | whole number from `0` to `1` | 1 when a car session was active. |

### `car_month`

Sent at the first tick after a calendar month (UTC) ended: one event for each car that said who it is in a session in that month, for at most 5 cars. The cars with the most sessions go first, then the better result. The phone keeps at most 20 cars in a month.

| Field | Values | Meaning |
|---|---|---|
| `month` | pattern `month` | The month of the sessions. |
| `protocol` | one of `carbitlink`, `qdlink` | The car's protocol. |
| `make` | one of `chery`, `changan`, `geely`, `faw`, `saic-gm-wuling`, `baic`, `gac`, `qoros`, `dongfeng`, `dongfeng-forthing`, `brilliance`, `proton`, `vinfast`, `maxus`, `leapmotor`, `jetour`, `jac`, `livan`, `other` | The make: from the QDLink app's car table when the phone has a row for the car, else from Hopscreen's own list. For a CarbitLink car, from `carBrand` when it names a make of the list. |
| `maker_code` | pattern `code`, else `none` | QDLink `CarFactory`. `none` for a CarbitLink car. |
| `type_code` | pattern `code`, else `none` | QDLink `CarType`. `none` for a CarbitLink car. |
| `hu_code` | pattern `code`, else `none` | QDLink `HUFactory`, the maker code of the screen unit. `none` for a CarbitLink car. |
| `project` | pattern `project`, else `none` | The project base, such as `SS11`, from the row of the QDLink app's car table when the phone has one, else from Hopscreen's own list (`KnownCars`). `none` for a CarbitLink car. |
| `brand_text` | pattern `text`, else `none` or `other` | CarbitLink `carBrand`. `none` for a QDLink car. |
| `model_text` | pattern `text`, else `none` or `other` | CarbitLink `carModel`. `none` for a QDLink car. |
| `hu_name` | pattern `text`, else `none` or `other` | CarbitLink `HUName`, the name of the screen unit. `none` for a QDLink car. |
| `car_sw` | pattern `version`, else `none` or `other` | The car software version from QDLink `CAR_INFO`: `PlatformVersion`, or `Version` when `PlatformVersion` is empty. `none` for a CarbitLink car or an empty version. |
| `cable` | whole number from `0` to `1` | 1 when a session of the month used the cable. |
| `wireless` | whole number from `0` to `1` | 1 when a session of the month was wireless. |
| `sessions` | one of `1`, `2-5`, `6-20`, `21+` | The car's sessions in the month, as a range. |
| `result` | one of `picture`, `streamed`, `failed` | The best result of the month: `picture` when the car showed the picture at least once, `streamed` when a session reached the streaming phase with no proof of the picture, `failed` when no session reached it. |
| `screen` | one of `800x480`, `1024x600`, `1280x480`, `1280x720`, `1920x720`, `1920x1080`, `other`, `none` | The first screen size of a session, long side first. |
| `portrait` | whole number from `0` to `1` | 1 when the screen is higher than wide. |

The phone keeps the values of each car in `usage.json`, by month and by the SHA-256 of the car's codes. No event holds the codes' key or its hash. A session counts in the month in which the car said who it is. After a tick queued the `car_month` events of a month, also a wrong future month, the phone keeps no car values for that month or an earlier one until the real date passes it.

## Fields of every event

Each event holds these fields as its `systemProps`. The app sends no `deviceModel` and no `appBuildNumber`.

| Field | Values | Meaning |
|---|---|---|
| `osName` | one of `Android` | Always Android. |
| `osVersion` | pattern `os_version` | The Android version (`Build.VERSION.RELEASE`), such as `14`. |
| `locale` | pattern `locale` | The phone's language, with its region when it has one, such as `ar-EG`. |
| `appVersion` | pattern `app_version` | The Hopscreen version, such as `1.1.0` or `1.1.0-preview.4`. |
| `engineName` | one of `android-sdk` | Always `android-sdk`. |
| `engineVersion` | pattern `sdk_level` | The Android API level (`Build.VERSION.SDK_INT`), such as `34`. |
| `sdkVersion` | one of `hopscreen-usage@1` | The version of the app's usage code. |
| `isDebug` | `true` or `false` | `true` only in a debug build with a test key. |

## Patterns

A text from the car or the phone leaves only after its pattern. The app trims the text. For `text`, it also makes the text upper case and joins runs of spaces.

- `text`: `[A-Z0-9][A-Z0-9 +.-]{0,23}`, so 1 to 24 characters. It must also hold no `long_number`, no `phone_number` and no `hex_id`. An empty text becomes `none`. A text that fails becomes `other`.
- `code`: `[0-9A-Z]{1,8}`. It must also hold no `long_number` and no `hex_id`. A code that fails becomes `none`.
- `project`: `[0-9A-Z]{1,12}`. It must also hold no `long_number` and no `hex_id`. A value that fails becomes `none`.
- `version`: `[0-9A-Z][0-9A-Z.-]{0,15}`, so 1 to 16 characters. It must also hold no `long_number` and no `hex_id`. An empty version becomes `none`. A version that fails becomes `other`.
- `frame`: `(?=.{1,120}$)[A-Za-z0-9_.$]+(\.<(cl)?init>)?`. A frame that fails becomes `none`, with `line` 0.
- `month`: `[0-9]{4}-(0[1-9]|1[0-2])`.
- `week`: `[0-9]{4}-W(0[1-9]|[1-4][0-9]|5[0-3])`.
- `os_version`: `[0-9][0-9.]{0,9}`. The app takes the leading digits and dots of the Android version, at most 10 characters, or `0`.
- `locale`: `[a-z]{2,3}(-[A-Z]{2})?`.
- `app_version`: `[0-9]{1,2}\.[0-9]{1,2}\.[0-9]{1,2}(-preview\.[0-9]{1,2})?`.
- `sdk_level`: `[0-9]{2,3}`.

The parts that a value must not hold:

- `long_number`: `[0-9]{5}`. A run of 5 or more digits, such as a serial number.
- `phone_number`: `[0-9](?:[ +.-]*[0-9]){6,}`. 7 or more digits that only spaces, dots, hyphens or plus signs split.
- `hex_id`: `(?=[0-9A-F]*[0-9])(?=[0-9A-F]*[A-F])[0-9A-F]{8,}`. 8 or more hex digits in a row with digits and letters, also inside a longer word, such as an ID or a hash.

## Never sent

`checked()` has no field for these values, so they never leave the phone:

- The car's IDs: `HUID`, `CarUUID`, `ProjectID`, the key of the car's codes and its hash. The car's own name field (`CarName`). USB accessory strings.
- Location, speed, heading, altitude and time zone.
- App names, media titles, navigation targets, contacts, call data, or anything that Android Auto shows.
- Exception messages, full stack traces and log lines.
- The time of a session, or a record of each session. Only the totals of a week leave the phone. In a week with one session, the totals show the minutes of that session.
- The user's name, an account, an email address, a phone number, an advertising ID or any other lasting ID.

## Where the counts go

- The counts go to the Aptabase app "Hopscreen", in Aptabase's EU region (`eu.aptabase.com`).
- Aptabase keeps events for up to 5 years.
- Aptabase finds the country and the region from the IP address of the request.
- Aptabase also makes a code that changes each day and links the events of one day. For the app, it makes the code from the IP address and the `User-Agent`, which holds the Android version, the app version and the phone's language. No event holds a name or an ID that lasts more than one day. But while Hopscreen has few installs, rare values (a phone model, a screen-unit name, a car software version, a custom size) can single out one install.
- Only the project owner can read the counts in Aptabase.

## The switch

- Settings, group "Privacy", "Send anonymous usage counts". It is on after "OK" on the first-start notice.
- Off deletes the queue, the week counts and the car values on the phone, and cancels job 3602. The app then counts and sends nothing.
- Off keeps the install day, the month of the last `active_month`, the month of the last `car_month` events, the number of `crash` events in this week, the `aa_resolution` of the last Android Auto session and the time of the newest app exit that the app looked at. So a later switch-on sends no second `install`, no second `active_month` in the same month, no more than 3 `crash` events in the week, and no count in `crashes`, `anrs` or `native_crashes` for an exit from before.
- Counts that the app already sent stay with Aptabase. They hold no lasting ID, but a rare value can still point to one phone (see "Where the counts go").

## The public key

The keys of the Aptabase apps are public. The app's key (`USAGE_KEY_GITHUB`) is in each APK of the releases and the previews (the `github` flavor). The website's key (`SITE_COUNTS_KEY`) is in each page of the website. They are repository variables, not secrets. Anyone can send events with them, so the public totals skip any event that the app or the site could not have sent. `docs/releasing.md` names the variables and the check that a release build holds the key.

## The public totals

- The owner exports the Aptabase data by hand once a month. The exports stay out of the repository and off public pages.
- The public totals show a country, a version or a car make only when at least 3 installs sent it in that month.
- The list of tested cars names each car by hand after a `car_month` event with `picture`. An entry says `reported` (1 or 2 such events) or `confirmed` (3 or more). It holds no count, country, month, phone or Android version.
- The project also counts the downloads of the APK files of each GitHub release (`.github/scripts/repo_stats.py`). A download is not an install.

## The website

The website sends its own counts, page views and download clicks, to a second Aptabase app. The privacy page lists them, in the section "This website".
