# The look has one source, and a running session keeps its size

**Ticket**: #263, step 9 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #263). **Nobody has tried it with the real Android Auto or in a car.** The switch "New car screen" is off by default.

## Context

- The new car screen gets a Settings page with two choices: the size of Android Auto, and the look (Auto, Day, Night).
- Android Auto cannot change its size in a running session (AgDR-0027). In the phone app, a new size restarts the session at once.
- The page says "Counts at the next connection", because a restart takes the map away from the driver for some seconds.
- A session connects again by itself after a short loss. It then sent the size from the settings of that moment. The car's screen kept the places of the old size, so our bar would no longer cover Android Auto's own bar.
- `NightMode` already gave one answer to our pages and to Android Auto. The session asked for it every 5 seconds.

## Options Considered

### When a size from the car counts

| Option | For | Against |
|--------|-----|---------|
| Restart at once, as in the phone app | The driver sees the size. | The map goes away while driving. |
| **At the next session. A session keeps the size of its start** | Nothing moves while driving. The picture and its places always fit together. | The driver sees the size only later. |
| At the next connection of any kind, also one after a short loss | A little earlier. | The places on the car's screen must change together with it. |

### Where the look is decided

| Option | For | Against |
|--------|-----|---------|
| Each page and the session read the setting | No change in `NightMode`. | Several places can disagree. |
| **In `NightMode`, before the sun** | Our pages and Android Auto get the same answer. | None found. |

### How Android Auto hears of a new look

| Option | For | Against |
|--------|-----|---------|
| The check every 5 seconds | Nothing new. | Our page changes at once, and the map up to 5 seconds later. |
| **The session also watches the answer** | Both change together. | A second thread sends, so the message needs a lock. |

## Decision

1. **`NightMode` decides.** The driver's look comes first, then the sun. `NightMode.choose` is the only way to change the look, for the car and for the phone.
2. **A session watches the answer** and sends a new one at once. The check every 5 seconds stays, for the sun.
3. **From a choice back to Auto without a location**, both sides get the sun's last answer, or night. Android Auto would otherwise keep the old choice.
4. **The look counts only with the switch "New car screen".** Without the switch, no page shows the choice, so a stored one could not be changed back. After the switch goes off, an old choice does not reach Android Auto either.
5. **A session keeps the size of its start** (`AaSessionProbe.size`), also when it connects again and when a new car link takes it over.
6. **A size from the car asks for no restart**, also when a page of the phone app is open that restarts on a change (`AaReconnectBus.atNextConnection`).
7. **Settings stands in the place of Home** and is no page of Android Auto. The video goes on below it, as in AgDR-0029.
8. **A choice in the first 500 ms after the page opened does nothing.** The top edge of the Settings card and the choice "Night" share a small area. The second tap of a double tap on the card could choose Night there.

## Consequences

- When a new car link takes over a running session, a new size waits until that session ends.
- With "Show Android Auto's own bar", Home has no Settings card, because the way back is gone.
- With a typed number, the page shows no selected size.

## Evidence

- **Unit tests** cover the look, the messages, the way in and out, and that one `AaSessionProbe` keeps its size after a change in the car.
- **The section `settings`** of the check program covers the page on an emulator (AgDR-0030). A made-up phone asks a running session for its services before and after a tap on another size, and gets the same answer. The checks also listen to the stored settings as the phone app does, and count the changes that ask for a restart.

**Not tested:** a session that loses its connection and connects again after a new size, a new car link that takes over such a session, the real Android Auto, a car, a real phone.

**A drive must show** that Android Auto changes its look at once, and that a new size counts at the next start.

## Artifacts

- Issues #263 and #240, `docs/car-screen.md`
- `carui/SettingsPage.kt`, `carui/HomeDoor.kt`, `aa/NightMode.kt`, `aa/AaReconnectBus.kt` and `aa/AaSessionProbe.kt`
- `HomeDoorTest.kt`, `NightModeTest.kt` and `SizeAtNextConnectionTest.kt`, and the section `settings` of the check program
