# The link service takes the location type for a driver who sends the location to the car

**Ticket**: #267
**Date**: 2026-12-29
**Status**: accepted (PR for #267). **Nobody has tried it in a car or on a real phone.**

## Context

- "Send location to the car" (AgDR-0017) reads the phone's location while the car link runs, and sends it to a car that asks for it.
- The phone lies in the car with its screen off, and it is often locked. The car link runs in a foreground service.
- A foreground service has types. Android gives an app in the background the location only while its service runs with the type `location`.
- The link service asked for `connectedDevice` and `microphone`. It asked for `location` only for a wireless start up to Android 12.
- So a locked phone gave the app no new location, and the car got none or an old one. A proof on the emulator shows it (see Evidence).
- The start of this service is the most sensitive part of the app. A type that Android refuses ends the start with an exception while the driver plugs in.
- Android refuses the types `microphone` and `location` to a start from the background. The service already falls back for the microphone, and it asks one more time when an app screen is in front (AgDR-0022).

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Change nothing | The start stays as it is for everybody. | The setting does not work on a locked phone. |
| Ask for `location` at every start | One rule. | It changes the start for every driver, also for one who does not use the setting. Android refuses the type without the location permission. |
| Ask for the permission "all the time" | The location comes without the type. | A new permission, which the driver must give in the phone's settings. The app does not need it. |
| **Ask for `location` only with the setting and the permission, and fall back when Android refuses** | Every other driver keeps the calls of before. The microphone is never lost because of the location. | Up to three calls at the start in place of two. |

The order of the calls when Android refuses:

| Option | For | Against |
|--------|-----|---------|
| All types, then `connectedDevice` alone | Two calls, as before. | A refusal that is only about the location takes the microphone away too. Android Auto's assistant then hears silence. |
| **All types, then without `location`, then `connectedDevice` alone** | The microphone stays when Android allows it. | One more call when Android refuses both. |

## Decision

1. **Who gets the type.** The service asks for `location` only when "Send location to the car" is on and the app has the location permission, precise or rough.
2. **The calls.** `service/LinkServiceTypes.kt` has them as plain code. The service makes them in this order until Android takes one:
   1. all types: `connectedDevice`, `microphone`, `location`
   2. without `location`
   3. `connectedDevice` alone
3. **Every other driver** gets the calls of before, with the same types, the same order and the same log lines. Unit tests hold the types and their order. No unit test holds the log lines: that they are the same comes from reading the code.
4. **Any error of the call with the new type** leads to the next call, not only a refusal. So the new type cannot end a start that worked before. The other calls behave as before: a refusal leads to the next call, and another error reaches the caller.
5. **Later.** When Android refused a type at the start, the service asks one more time when an app screen is in front (AgDR-0022). That call now adds the location type too. If Android refuses the location there again, a second call adds the microphone alone.
6. **The car's voice button** (AgDR-0023) can come before that later call. It asks for all missing types too, and then without the location. So a refused location leaves the microphone. The later call ends only when nothing is missing any more. What the button gets back is about the microphone only.
7. **No new permission.** The manifest already had `FOREGROUND_SERVICE_LOCATION`, the type on the service and both location permissions. The app never asks for the location "all the time".
8. **The log.** Only a driver from point 1 gets the new lines. None of them holds a location:
   - at the start: `location type: taken` or `location type: refused`
   - at the later call: `location type refused again`, with Android's reason
   - at the voice button: `location type added for the voice button`, or `location type refused for the voice button` with Android's reason

   The older lines about a refused start and about the later call can now name the location type too.

## Consequences

- A driver who turns the setting on in a drive gets the type at the next plug-in or wireless start. The service's own reconnects do not ask for the types again.
- When Android refuses the type at the start, the car gets no location from a locked phone until an app screen was in front one time (the later call or the voice button).
- A start with the setting on makes up to three calls in place of two. The calls follow each other at once.
- The notification of the service does not change. Android can show its own sign that an app uses the location.
- `location type: taken` proves nothing on Android 11 to 13. These versions do not refuse the type, but a start from the background can still give no location. AgDR-0023 says the same for the microphone. This comes from Android's source and documentation, not from a test.
- A QDLink car never gets the location (AgDR-0017). The service asks for the type there too, so the type has no use there yet.
- Night mode for Android Auto reads the last known location in the drive. With the type, it should also get an answer on a locked phone. Nobody has tested it.
- Another reader of the location in the drive needs its own condition in `LinkServiceTypes.wantsLocation`.

## Evidence

### The proof on the emulator

A small test app part (not in the repository) started a foreground service with given types and asked for the GPS once a second. It counted the values of each 5 seconds. Emulator with Android 16 (API 36), a PIN, location and microphone permission given, a made-up place in the desert, 2026-12-28.

| Start | Types | Android's answer | Values in 5 seconds, phone locked |
|---|---|---|---|
| Phone unlocked, then locked | `connectedDevice` | taken | 0, after 1 in the 5 seconds in which the phone was locked |
| Phone unlocked, then locked | with `location` | taken | 4 |
| Phone locked, new screen behind the lock screen | `connectedDevice` | taken | 0, after 1 in the first 5 seconds |
| Phone locked, new screen behind the lock screen | with `location` | taken | 4, after 1 in the first 5 seconds |
| Phone locked, new screen behind the lock screen | with `microphone` and `location` | taken | 4, after 1 in the first 5 seconds |
| Phone locked, screen over the lock screen | `connectedDevice` | taken | 0, after 1 in the first 5 seconds |
| Phone locked, screen over the lock screen | with `location` | taken | 2 to 5 |
| Phone locked, screen over the lock screen, service 12 seconds later | with `microphone` and `location` | taken | 3 to 4, after 1 in the first 5 seconds |
| Phone locked, screen behind the lock screen, service 12 seconds later | with `microphone` and `location` | The start of the service itself is refused (the known case of #145) | no service |

In the three starts with the screen over the lock screen that gave values, the screen was on for about 11 seconds and then off. In the other starts it was off.

### The link service itself on the emulator

A throwaway screen (not in the repository) started the real link service for a made-up wireless car, as an app screen does. The service searched for the car for 30 seconds and then ended. In that time, the app's own location reader (`AndroidLocationSource`) counted its values of each 5 seconds, from all providers. Emulator with Android 16, a PIN, 2026-12-29.

| Start | "Send location to the car" | Types of the service, from Android's service list | Values in 5 seconds, phone locked |
|---|---|---|---|
| Phone unlocked, then locked, screen off | on | `connectedDevice`, `microphone`, `location` | 12 to 16 |
| Phone unlocked, then locked, screen off | off | `connectedDevice`, `microphone` | 0 from the third 5 seconds on, after 5 and 8 |
| Phone locked, screen over the lock screen | on | `connectedDevice`, `microphone`, `location` | 11 to 20 |
| Phone locked, new screen behind the lock screen | on | `connectedDevice`, `microphone`, `location` | 9 to 18 |

- The table leaves out the first 5 seconds of the first row (2 values, phone not locked yet) and the 5 seconds in which the service ended (8, 9 and 4 values in the rows with the setting on).
- In the second row, the phone was already locked at the end of the first 5 seconds. In the third row, the screen stayed on.
- The service ended early in a 5-second count. In the last run it ended 0.2 seconds into the count, and the GPS gave its next value 0.4 seconds after the end. So the test reader still got values for a short time after the service ended. Only the first run has a count after that one: 0. The app stops its own reader when the car session ends. The code and a unit test (`CarFeaturesLocationTest`) show this, not the run.
- The run does not show much about logs. A search for the made-up place found nothing in the logcat, but it read only the logcat of the last of the four starts. The search in the app's files read no log of this version: the app's own log was off, and the log file there came from an older build. It also left out the settings folder and the pictures. Nobody has read the new log lines from a run.

### Unit tests

- `LinkServiceTypesTest`: the calls of before for a driver without the setting, taken and refused. Each of the three steps with the setting. An error that is no refusal. The last call without a net. Who gets the type.
- `MicTypeRetryTest`: the later call with and without the location, and the call that follows a refused location. The voice button before the later call: with and without the location, a refused location, and a refused microphone.
- No unit test holds how the service itself uses these calls.

**Not tested:**

- A car and a real phone. Nobody saw a car's position move with a locked phone.
- A real car link, and the cable that goes in with a locked phone. The emulator has no car: the service ran for the 30 seconds of its search.
- Android 10 to 15 and Android 17. Only Android 16 ran, on the emulator.
- Android refusing only the types at a start from the background. The emulator did not show this case. Unit tests cover the calls that follow.
- The later call and the voice button with the location type on a device. Only unit tests cover their calls.
- A Xiaomi phone with its switch for the lock screen off, and a late start of the app.

## Artifacts

- Issue #267
- `service/LinkServiceTypes.kt`, `service/MicTypeRetry.kt`, `service/UsbLinkForegroundService.kt`
- AgDR-0017 (the location for the car), AgDR-0022 (the screen over the lock screen), AgDR-0023 (the voice button)
