# Send the phone's location to the car only when the owner turns it on, and read it only after the car asks

**Ticket**: #3
**Date**: 2026-12-08
**Status**: accepted. The owner chose these rules on a decision page, except two: decision 9 came from the review of PR #113 (#3), and decision 10 came from #114. This record covers the link, the setting, the texts and the Settings screen.

## Context

- The head unit can send `QUERY_GPS` (0x10430) on the PXC main channel. The app answered with the phone's position, speed, altitude, heading and time. The driver was not told. The head unit is third-party hardware, and the driver cannot see what it does with the data.
- The app started the location updates (one a second) at the start of every car session, before any car asked. This included QDLink sessions. QDLink runs over its own transport (`QdTransport`), which has no PXC channel and no location code, so such a car never gets a `QUERY_GPS` answer from the app. The phone read and kept the location for nothing.
- Android Auto does not need this reply. The reply is built only for the car's own phone-link app on the PXC channel. The Android Auto link (`aa/`) never calls `CarFeatures`. The app already answers `{"status":false}` whenever the phone has no fix.
- Night mode does not use this path. `NightMode.kt` reads the last known location by itself, so it does not change.
- No Carbit car is available for a test. What a Carbit head unit does with `{"status":false}` for a long time is not confirmed on a live car. The same reply was already sent whenever the phone had no fix.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **A setting, off by default. Read the location only after the car's first `QUERY_GPS`, only while the setting is on** | The driver decides. A car that never asks (QDLink, Android Auto only) causes no location read at all. No change to what the car gets when the driver opts in. | A car feature that used the phone's position (if one exists) needs the driver to turn the setting on. |
| Setting, on by default | No change for existing users. | The default sends precise location to third-party hardware without telling the driver. This is the issue. |
| Remove the reply | Simplest, and nothing is sent. | A driver who wants the car's own map or clock to use the phone's position has no way to get it. |
| Keep it, only update the text | No code change. | The driver still cannot turn it off. The issue's second acceptance item asks for that. |
| Read the location from session start, as before, but gate the reply | Smaller change. | The phone still reads the location on a QDLink session, and on a car that never asks. |

## Decision

1. New setting "Send location to the car". Stored key `send_location_to_car`, default **off**. It is global, not part of a car profile.
2. While it is off, the reply to `QUERY_GPS` is `{"status":false}`, the same as when the phone has no fix. Nothing else in the reply changes.
3. The location updates (every second, as before) start at the car's **first `QUERY_GPS` of the session**, and only while the setting is on. A session start does not start them. `CarFeatures` has no public `start()`, so the session cannot start them by mistake. A QDLink session never reaches the code that starts them.
4. They stop at the session end, and when the setting is turned off during a session. The session listens for the stored key for this. The old fix is dropped when they stop, so it is not sent after the setting is turned on again. After the session ends, they never start again.
5. **First reply after a start:** the phone's last known location, read at the start (the newest of the providers). A last known fix older than 2 minutes is not used, because it can be hours old and from another place (#114). When there is none, the reply is `{"status":false}`, and the next request gets the first fresh fix. We chose this because the car asks again and a one-second wait costs nothing, and because a reply with the last known fix carries its own `time`, so the car can see its age. We do not wait for a fresh fix before replying: that would hold the PXC thread.
6. Precision stays full: position, speed, altitude, heading and time. The setting is the control. A coarse mode would add a second choice for no stated need. The texts next to the setting, the README and the website name all five, including the time of the reading (#114).
7. Night mode does not change.
8. Without the location permission nothing starts, and the reply is `{"status":false}`. This is as before.
9. When the start fails, the reply is `{"status":false}`, and the app tries to start again only once per new session, or once after the setting goes off and on again. It does not try again at each request.
10. **Move to a new phone (#114):** no app data moves. The app already sets `allowBackup="false"`, but on Android 12 and later a phone-to-phone transfer still copies the data unless `dataExtractionRules` excludes it. So an "on" value of this setting could move to a new phone without the driver turning it on there. `res/xml/data_extraction_rules.xml` now excludes every domain from the cloud backup and from the transfer. The other choices were to exclude only the settings file, or to accept the risk. We chose to exclude everything because it matches `allowBackup="false"`: no app data leaves the phone. The cost is that the settings, the car profiles and the saved car data start fresh on a new phone, and the driver runs the setup again.

## Consequences

- A driver who relied on the car getting the phone's position must turn the setting on once. The text next to the setting says what is sent and to whom.
- The phone reads less location data: none on QDLink, none on a car that never asks, none with the setting off.
- Unit tests cover the reply with the setting on and off, the start at the first request, the stop at the session end, and the stop when the setting turns off. `AndroidLocationSourceTest` covers an old and a fresh last known fix. `LocationSettingWatchTest` covers the session's watch of the setting: register at the start, a change, and at the end the removal of the listener and then the stop. `DataExtractionRulesTest` checks the manifest and the rules file of decision 10. They use a fake location source, because no Carbit car is available. The live behaviour of a Carbit car with `{"status":false}` stays unconfirmed until a car test.
