# The speed and the trip come from the phone's GPS

**Ticket**: #261, step 7 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #261). **Nobody has tried it in a car or on a real phone.** The card shows only while "New car screen" is on.

## Context

- The card "Speed and trip" on Home shows the speed, and the distance, the time and the cost of this trip.
- The phone lies in the car with its screen off, and it is often locked. The car link runs in a foreground service.
- A foreground service has types. Android gives a service the GPS behind the lock screen only with the type `location`.
- AgDR-0035 (#267) gives the link service that type for a driver who uses "Send location to the car". It has the calls, their order and the proof.
- "Send location to the car" (AgDR-0017) reads the same GPS in the same service.
- The start of this service is the most sensitive part of the app. A type that Android refuses ends the start with an exception while the driver plugs in.
- The place, the speed and the trip tell where a person drives. The two numbers of the cost tell what the person pays.

## The question about the locked phone

**Without the type `location`, a locked phone gives the service no GPS value.** AgDR-0035 has the proof from the emulator, and the fix for "Send location to the car" (#267). This step adds the new car screen as the second reason for the type.

## Options Considered

How the service gets the GPS: see AgDR-0035. The same options count here. The card uses the type that #267 adds, and it asks for no permission "all the time".

Where the speed comes from:

| Option | For | Against |
|--------|-----|---------|
| Two places and the time between them | It needs no speed from the GPS. | Two places a second apart are too rough. A standing car shows a speed. |
| Google's location service | Often a place sooner. | A dependency that not every phone has. |
| **The speed that the GPS measures** | The GPS measures it by itself, and better than its places. No dependency. | No value in a tunnel or a garage. |

## Decision

### The service

1. **Who gets the type.** The link service asks for `location` also when "New car screen" is on and the app has the precise location permission. The rough permission is not enough here, because Android takes the speed out of a rough location. `LinkServiceTypes.wantsLocation` has both reasons.
2. **Everything else about the type** is in AgDR-0035: the order of the calls, the fallback and the later call. A driver who uses neither of the two settings keeps the calls of before.
3. **No new permission.** The manifest already had `FOREGROUND_SERVICE_LOCATION` and both location permissions. The app never asks for the location "all the time".

### The reading

4. **One request.** `link/PhoneLocation.kt` is the only place that asks the phone for location updates, one value a second. The card asks for the GPS alone. The reply to the car asks for every provider that is on, as before. Both get the values of one listener.
5. **When it reads.** `drive/DriveReading.kt` reads only while a car link runs, the new car screen has Home, and the app has the precise permission. It stops when the last link ends.
6. **The time of a value** is the time since the phone started. The phone's clock can change in a drive, and it changes nothing here.

### The speed

7. A value counts when it has a speed and its place is at most 50 m rough. When the phone tells how rough the speed is, at most 3 m/s count.
8. Below 3 km/h the card shows 0. It leaves 0 only above 5 km/h. A GPS never says 0 exactly, and one limit would change the number all the time in slow traffic.
9. After 5 seconds with no value that counts, the card shows "–". It never shows an old speed.

### The trip

10. **The distance** is speed times time for values up to 3 seconds apart. A place that jumps adds nothing, and a standing car adds nothing.
11. **A gap of up to 2 minutes**, such as a tunnel, adds the straight line between the two places. The line is shorter by twice the roughness of both places. It counts only up to 60 m/s (216 km/h). A longer gap adds nothing.
12. **The time** counts from the start of the trip. Stops and short breaks are in it.
13. **A break.** When the link comes back in less than 10 minutes, the trip goes on. After a longer break a new trip starts.
14. **In memory only.** No file holds the trip. When Android ends the app, the trip is gone.

### The cost

15. Cost = distance x fuel use / 100 x price, as a whole number of the currency, with the sign ≈.
16. The driver types the two numbers on the Home page in Settings. Without both, the card shows no cost.
17. The name of the currency is that of the phone's region. The driver can type another name of up to 6 characters.
18. The fields take Arabic and Latin digits, and a point or a comma. The card shows Latin digits in every language.
19. The unit is the kilometre. Miles are not in this step.

### Privacy

20. **Nothing reaches a log, a file or an export.** No code of `drive/` writes a log line. The text forms of the values hold no value.
21. The settings log leaves out the two numbers and the name of the currency. Their fields tell the activity log their name only.
22. The log line about the location type (AgDR-0035) holds no value.
23. The values stay in the app's memory. The app sends them nowhere. Only "Send location to the car" sends a place, and only to the car, as before.

## Consequences

- A driver who turns on one of the two settings in a drive gets the type at the next connection.
- When Android refuses the type, the card shows "–" until an app screen was in front one time.
- A phone with the rough location only shows "–" and no trip. The Home page in Settings says so.
- The trip counts a little less than the car: nothing before the first value, and nothing in a gap of more than 2 minutes.
- The time of the trip includes stops and short breaks.
- The GPS runs for the whole drive while Home is the car's screen. That costs battery. The phone is on the cable or on the car's power then.
- A later driving status for Android Auto (#79) can read the same `DriveReading`. Nothing is built for it.
- README.md and docs/guide.md say that the app uses the location for night mode. They say nothing about the speed. They need a new line before "New car screen" leaves Developer tools.

## Evidence

### The proof on the emulator

AgDR-0035 has the tables: a locked phone gives a service no GPS value without the type `location`, and about 4 values in 5 seconds with it. It also has the run of the link service itself with "Send location to the car".

### Unit tests

- `LinkServiceTypesTest`: the new car screen gets the type only with the precise permission. The other tests of the calls are those of #267.
- `PhoneLocationTest`: one listener for the card and the car, the GPS alone for the card, a provider that refuses.
- `SpeedReadingTest`, `TripTest`, `DriveReadingTest`, `PhoneGpsTest` with made-up drives: a town drive with stops, a tunnel, a tunnel of more than 2 minutes, a garage with jumping places, breaks of 5 and 15 minutes, a phone that changes its clock, a link that hands over to a new one.
- `TripCostTest`: the cost, Arabic and Latin digits, the comma, the name of the currency.
- `TripLinesTest`: the lines of the card, with and without a cost, and after more than one hour.
- `SettingsLogTest`: the three settings stay out of the settings log.

### The card on the emulator

One run on the emulator with Android 16, on 2026-12-28. All 99 checks passed.

- The card with a made-up drive on 1760 x 720 by day and by night, and on 1280 x 720, 1024 x 600 and 800 x 480, each in English and Arabic. Nothing is cut and nothing overlaps.
- The card without a value, without a cost, after 100 km and 3 hours, and without the permission.
- A made-up route in the desert through the phone's GPS: the card shows the speed and counts the distance. The speed is gone 5 seconds after the last value.
- The phone's location service lists one request of the app while a link runs and Home shows. It lists none 13 ms after the link ended. The link was made up: the check told the reading that a link started and ended.
- The page in the phone app, with a number typed with a comma.
- The logcat and the app's own log files after the run hold no place, no speed, no distance and none of the typed numbers.

**Not tested:**

- A car and a real phone. No check ran with a real car link.
- Android 10 to 15 and Android 17. Only Android 16 ran, on the emulator.
- Android refusing only the types at a start from the background. The emulator did not show this case. Unit tests cover the calls that follow.
- A Xiaomi phone with its switch for the lock screen off, and a late start of the app.
- The link service itself with "New car screen" on and a locked phone. The run of AgDR-0035 had "Send location to the car" on.
- How exact the distance is against a car's own counter.

## Artifacts

- Issues #261 and #240, `docs/car-screen.md`
- `service/LinkServiceTypes.kt`, `service/UsbLinkForegroundService.kt`
- `link/PhoneLocation.kt`, `drive/`, `carui/DriveCard.kt`, `ui/CarHomeScreen.kt`
- AgDR-0035 (the location type of the link service), AgDR-0017 (the location for the car), AgDR-0022 (the screen over the lock screen)
