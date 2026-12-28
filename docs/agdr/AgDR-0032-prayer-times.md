# The phone calculates the prayer times itself

**Ticket**: #258, step 6 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #258). **Nobody has tried it in a car or on a real phone.** The switch "Prayer times" is off at first, and it shows only while "New car screen" is on.

## Context

- The clock card on Home shows the next prayer, its time and the time left.
- The times depend on the place. A place tells much about a person, and prayer times tell the person's faith.
- The app already reads the phone's last known place for the day and night look. It has no code that sends a place.
- Authorities differ in two points: how deep the sun stands below the horizon at Fajr and at Isha, and how long a shadow is at Asr.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Ask a prayer time service on the web | Little code. The service keeps the methods. | The place and the faith of the driver reach a server on every drive. It needs a network in the car. |
| Add a library that calculates | Tested by many. | A new dependency for about 200 lines of mathematics, and its licence and updates to watch. |
| **Calculate on the phone with our own code** | Nothing leaves the phone. It works without a network. No dependency. | We own the mathematics, so we must test it against published times. |

## Decision

1. **The phone calculates.** `prayer/PrayerTimes.kt` has no Android code. It uses the formulas of "Prayer Times Calculation" (praytimes.org/calculation) and the sun formulas of the Astronomical Almanac ("Approximate Solar Coordinates", U.S. Naval Observatory). The code is written from these formulas, and no code of another project is in it.
2. **The place is the phone's last known one**, the same that the day and night look uses. The app asks for no new permission and for no new place.
3. **The first method is the Egyptian General Authority of Survey**: Fajr at 19.5 degrees, Isha at 17.5. The driver can choose four more:

   | Method | Fajr | Isha |
   |---|---|---|
   | Umm al-Qura, Makkah | 18.5 | 90 minutes after Maghrib, 120 in Ramadan |
   | Muslim World League | 18 | 17 |
   | Islamic Society of North America | 15 | 15 |
   | University of Islamic Sciences, Karachi | 18 | 18 |

4. **Asr begins at shadow 1**, the rule of the Shafi'i, Maliki and Hanbali schools. The driver can choose shadow 2, the Hanafi rule.
5. **Off at first.** Not every driver prays, and a prayer on the screen tells every passenger the driver's faith.
6. **The far north in summer.** There the sun does not reach the angle of Fajr or Isha. Then the night between sunset and sunrise has 60 parts, and Fajr and Isha are as many parts from sunrise and sunset as their angle has degrees (the "angle-based" rule). The same rule limits a time that the angle gives but that is further away than that.
7. **No sunrise or sunset on a day** (the midnight sun and the polar night): no times, and the card shows no prayer.
8. **Each time is on its nearest full minute.** In the minute of a prayer, the card says "now". One minute later it shows the following prayer.
9. **Ramadan follows the Umm al-Qura calendar**, which is the Islamic calendar that Java has. Only the Umm al-Qura method needs it.
10. **Nothing reaches a log.** The place and the times stay inside one function call. The settings log leaves out the method and the Asr rule, and their taps have one name for all choices. The switch itself is logged like every other switch: a log must show why a car had no prayer.

## Consequences

- The app sends nothing new, and the privacy notice needs no change.
- A last known place can be old. After a flight, the times are those of the old place until the phone knows the new one. The day and night look has the same limit.
- The height of the place is not counted. On a mountain, sunset is a little later than the card says.
- The times are those of the calculation, not those of a mosque. A mosque can add minutes of its own.
- The time is shown in the phone's time zone, also when the place lies in another one.
- If an authority changes its angles, the app needs an update.

## Evidence

Unit tests compare the calculation with published times. Each time is at most 2 minutes away; in fact none is more than 1 minute away.

| Method | Place | Source, read on 2026-12-28 | Days |
|---|---|---|---|
| Egyptian General Authority of Survey | Cairo | The authority's own page, `esa.gov.eg/praytimes.aspx` | 11 days of 2026 in all four seasons, with the three days around each clock change |
| Umm al-Qura | Makkah | The service behind the official calendar, `ummulqura.org.sa` | 7 days of 2026, with the first and the last day of Ramadan 1447 and the days beside them |
| Muslim World League | Madrid | `api.aladhan.com`, a site that calculates | 2 days |
| Islamic Society of North America | Chicago | the same site | 2 days |
| Karachi, with Asr at shadow 2 | Karachi | the same site | 2 days |

- The page of the Egyptian authority names no angles, no place and no rounding. The test uses the centre of Cairo.
- The nearest minute fits that page: of the 66 values of Cairo in the test, 57 are the same and 9 are one minute away. Rounding down gives the same value for only 42.
- **For the last three methods, no authority was found** that publishes a timetable and names the method. Their tests show that two calculations agree. They do not show that a mosque of that method agrees.
- Other unit tests cover: Fajr of the next day after Isha, midnight, both days of 2026 when Egypt's clock changes, a phone in another time zone, places near the date line, Stockholm at midsummer and in winter, and Tromso in the midnight sun and the polar night.

**Not tested:** a car, a real phone, a place that is old, and a mosque's own timetable for the last three methods.

## Artifacts

- Issues #258 and #240, `docs/car-screen.md`
- `prayer/PrayerTimes.kt`, `carui/PrayerLine.kt`, `ui/CarHomeScreen.kt`
- `PublishedTimesTest.kt`, `PrayerRulesTest.kt` and `PrayerLineTest.kt`
