# The exit icon opens Home, and Android Auto's video goes on below it

**Ticket**: #250, step 2 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #250). **Nobody has tried it with the real Android Auto or in a car.** The switch "New car screen" is off by default.

## Context

- Android Auto has an exit icon. A tap on it sends a `VIDEO_FOCUS_REQUEST` with mode 2 and reason 0. Until now, Hopscreen then ended the session.
- The new car screen has a Home page of its own. The exit icon is the driver's way to it, until our own bar is built.
- The driver opens Home and goes back many times in a drive, so both must be fast.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| End the session, as today | Known to work. The phone stops its work. | The way back is a new session. That takes seconds, and the map is gone. |
| Give the screen away, and take it back later | The phone stops making pictures while Home shows, which saves work. | The way back needs a key frame, so the driver waits. It is the same message pair as our key frame request (AgDR-0008), and the two could mix. |
| **Keep the video going below Home** | The way back is instant: the newest picture is already there. The connection does not change. | The phone makes and decodes pictures that nobody sees. |

## Decision

1. **Home covers the video.** The answer to the exit icon is "projected": Android Auto keeps the screen. The surface, the decoder and the session stay.
2. **Only the driver's own tap opens Home.** A request before the first picture, a request in our own key frame cycle, and reason 1 (the phone's screen went off) do not open it. These are the rules that protected the session before.
3. **Without Home, the session ends as before.** This is so with the switch off, and on a screen size that has no layout.
4. **Android Auto comes to the front at the start of each session.** Home closes then, also when the driver had opened it.
5. **Home draws once before the driver needs it.** The first drawing of a Compose page is slow (AgDR-0028). So at the start of a session, Home draws its page see-through over the video, and then it hides.
6. **"All apps" closes Home.** Before Android Auto runs, it looks off and does nothing.

## Consequences

- While Home shows, the phone still decodes the video. This costs power and heat. If a drive shows that it matters, the second option can come back for a Home that stays open long.
- Android Auto can answer our "projected" in a way that we do not know, for example with its own exit page below Home. Then All apps would show that page.
- Where Home has a layout, the exit icon no longer ends Android Auto. The driver ends it with the Home or Back key of the car, on the phone, or with the cable. On a screen without a layout, the exit icon still ends it (decision 3).
- The log gets one line when Home opens and one when it closes, with the reason.

## Evidence

From the emulator (Android 16, no graphics card). A small test program took the place of Android Auto. It used the app's own session code over a real encrypted connection. A second one drew moving pictures into the video surface.

| What | Result |
|---|---|
| The exit icon opens Home | 0.7 s the first time, 0.2 to 0.3 s in the 10 times after it |
| The video below Home | 69 new pictures in 4 s |
| All apps | Android Auto is back in at most 0.1 s, at most 5 pictures behind |
| After 11 times | One surface, none lost, the same window. No key frame was requested |
| The request at the start of a session, and reason 1 | Home stays closed, the session goes on |
| Switch off | The exit icon ends the session, as before |

**Seen once, not explained:** in one run, the start guide still showed "Starting" 1.6 s after the state had changed to "Waiting". The next change was right. It did not come back in 145 more changes on the same emulator. The slowest of those took 1.2 s.

**Not tested:** the real Android Auto, a car, a real phone, heat and battery.

**A drive must show** that Android Auto goes on after "projected", and that All apps opens Android Auto's list of apps. Since #253, it no longer brings back the page that was open before.

## Artifacts

- Issues #250 and #240, `docs/car-screen.md`
- `carui/HomeDoor.kt`, `video/LivingCarScreen.kt`, `aa/KeyframeRecoveryPolicy.kt` and `aa/AaSessionProbe.kt`
- `HomeDoorTest.kt` and `FocusCycleWindowTest.kt`
