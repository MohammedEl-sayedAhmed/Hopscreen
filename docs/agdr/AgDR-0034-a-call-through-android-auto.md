# A call comes from Android Auto, and its buttons send Android Auto's keys

**Ticket**: #257, step 5 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #257). **Nobody has tried the keys in a real call.** The switch "New car screen" is off by default.

## Context

- The new car screen shows who calls and for how long, with Answer, Decline and Hang up.
- Android Auto already sends each call to the head unit: its state, the name, the number and the seconds (#242).
- The protocol has key codes for a car's call buttons: 5 for "call" and 6 for "end call". The test buttons of #239 have both. The keys for the pages worked in one car. Nobody pressed these two during a call.
- Key 6 names no call. While one call runs and another one rings, it can reject the ringing one.
- Android Auto shows its own card for a ringing call. Hopscreen cannot remove it.

## Options Considered

### Where the call comes from, and what the buttons do

| Option | For | Against |
|--------|-----|---------|
| **Android Auto's messages and its keys 5 and 6** | No new permission. The name, the number and the time are there already. The app does what a car's own call buttons do. | Nobody has seen that Android Auto obeys these keys from us. A key cannot name a call. |
| Android's telephony service | Android documents it. It works without Android Auto. | It needs the permission to answer calls, and the one to read the call log for the number. Both are sensitive, for the driver and for Google Play. The name needs the contacts too. |

### When the strip shows

| Option | For | Against |
|--------|-----|---------|
| During every call, also a ringing one | The driver always sees it. | Android Auto shows its own card at the same time. Hang up could reject the ringing call. |
| **Only while a call runs and nothing rings, and not on the Phone page** | One place for each call. | During a second call, the driver must use Android Auto's card or Home. |

### How a wrong press is stopped

| Option | For | Against |
|--------|-----|---------|
| No lock | Each press counts. | Hang up comes where Answer stood, so a double tap would answer and hang up. |
| Ask again before each end of a call | Safe. | A second tap while driving. |
| **One second without a press**, after a press and after another call or other buttons, with new buttons each time the calls change | It stops the double tap, a finger that was on its way, and a finger that is already down. | A very fast second press is lost. |

## Decision

1. **The call comes from Android Auto's own messages.** The app asks for no new permission.
2. **Answer sends key 5. Decline and Hang up send key 6.** The app declares both keys while the new car screen is on.
3. **All three go through one function, `AaSessionProbe.sendCallKey`.** If the keys do nothing in a real call, another way takes their place there. The telephony service is then the next one to look at.
4. **A ringing call comes first**, then a call that is not on hold.
5. **The strip hides** while anything rings, on Home, and on the Phone page that the driver opened with our bar. On the Phone page, the call time stands on the Phone button.
6. **A call button takes no press for one second** after a press, after another call or other buttons came to its place, after the number of calls changed, and after Android Auto's exit icon opened Home. The number counts because two hidden callers look the same. After each such change, the button is also a new one. So a finger that is down loses its press, however late it lifts.
7. **A call never changes the page in front.**
8. **The name and the number stay in memory.** The log gets the button, the key and the result.

## Consequences

- Without an Android Auto session, no call shows, and no button works.
- The app sees that a key went out. It does not see whether Android Auto obeyed. The card changes only when Android Auto sends the new state.
- The app does not know a page that the driver opens inside Android Auto. So the strip also shows on the Phone page when the driver opened it there.
- With two running calls, Android Auto decides which one key 6 ends.
- A driver who changes their mind within one second must press again.
- When one hidden call ends and another one starts in the same message, the app sees no change and does not lock the button.

## Evidence

| What | Result |
|---|---|
| The section `call` on the emulator (Android 16, 1760 x 720), before its move into the repository | 25 of 25 checks passed: the strip, the touches, the keys, the lock and one picture each second |
| White on the glass over a pure white picture | 6.02 to 1 |
| White on Hang up | 5.07 to 1 |
| 50 calls that come and go | One video surface, never lost |

In these checks, a made-up part took the place of Android Auto.

**Not tested:** a real call, the real Android Auto, a car.

**A test with a real call (#239) must show** that key 5 answers, that key 6 declines and hangs up, and which call key 6 ends when there are two.

## Artifacts

- Issues #257, #242, #240 and #239, `docs/car-screen.md`
- `carui/CallLook.kt`, `carui/CallCard.kt`, `carui/CarStrip.kt`, `carui/HomeDoor.kt` and `aa/AaKeys.kt`
- `CallLookTest.kt`, `CarStripTest.kt` and `HomeDoorTest.kt`, and the sections `call` and `callpictures` of the check program
