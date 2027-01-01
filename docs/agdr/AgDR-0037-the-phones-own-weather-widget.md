# The phone's own weather widget stands on Home

**Ticket**: #262, step 8 of #240
**Date**: 2027-01-01
**Status**: accepted (PR for #262). **Nobody has tried it with a real weather app, on a real phone or in a car.** The switch "New car screen" is off by default.

## Context

- The driver wants to see the weather on Home.
- A weather service needs the place of the phone. Hopscreen sends the place to no service on the internet.
- Many phones have a weather app that offers a widget for the phone's home screen.
- Android lets any app show a widget of another app, after the user agreed once. The widget's own app draws it and keeps it up to date.

## Options Considered

### Where the weather comes from

| Option | For | Against |
|--------|-----|---------|
| A weather service of our own | Our fonts and colours. | The place leaves the phone. It needs a key, a contract and a server that answers. |
| **The widget of an app on the phone** | Hopscreen sends nothing. The driver knows the app already. | Its colours and contrast are its own. Some makers draw their widgets only in their own home screen. |

### How the phone page finds weather apps

| Option | For | Against |
|--------|-----|---------|
| A fixed list of apps | Exact. | Never complete. |
| All widgets in one list | Nothing is missing. | The list is long, and the weather stands somewhere in it. |
| **A word in one of the names, a short list of known apps, and "Other widgets" for the rest** | The right ones come first, and nothing is missing. | A wrong guess puts a widget into the other list. |

### What the car shows when the widget does not work

| Option | For | Against |
|--------|-----|---------|
| Android's own error text or grey picture | No work. | The driver reads an error while driving. |
| **No box. One sentence on the phone** | Home looks as it does without a widget. | The driver learns the reason only on the phone. |

## Decision

1. **Hopscreen hosts one widget** (`HomeWidget`). It stores the name and the number of the widget, and if the car saw nothing of it. Android keeps the widget itself over a restart and over an update.
2. **The view is built in the car's window**, so the widget gets the density, the language, and the day or night of the car's screen. Its app hears the size of its place in dp.
3. **Two boxes.** A widget of 2.5:1 or flatter gets the flat one. A widget is never stretched over the largest size that it names. Android names this size from version 12 on, and it counts only for a widget that can change its size in that direction.
4. **By night, a black layer of 30% lies over the widget.** It covers the widget and not the empty part of the box.
5. **The widget takes no touch.** A button in it would open its app on the phone.
6. **The box is see-through until the widget draws something of its own.** Android's error text, its grey picture for a stopped app, and the widget's waiting picture do not count.
7. **After 10 seconds without a drawing**, the phone page says that the widget shows nothing. A later drawing still shows, and it takes the sentence away.
8. **Home listens while its window lives**, also below Android Auto. So the widget is up to date when Home opens. The listener belongs to the box and not to one widget. When the last listener ends, the host forgets every view, and a widget that the driver just chose would stand still.
9. **Nothing that the widget shows is read or logged.** The settings part of the log has the name of the chosen widget.
10. **A new choice counts only when it is complete.** After a "no" to Android's question, or after a setup page that the driver leaves, the old widget stays. The page on the phone deletes widget numbers that no choice uses.
11. **The manifest asks to see apps that offer a widget.** Without that, Android 11 and later hide most of them from the list.

## Consequences

- We cannot promise the contrast or the size of the text in the box.
- The box needs the first drawing of the widget's app. Android 16 starts an app that was never opened when its widget is chosen, as the check at GitHub shows. For an app that is stopped later, Android shows its grey picture, and the box goes away until that app runs again.
- The car reads a new choice, or a widget that is gone, with its next minute.
- When the driver removes the widget's app, the choice is lost. The page then asks for a new one.
- **Known limit:** the preview page in Developer tools tells the widget its own size. When a car is connected at the same time, the car's box keeps the drawing for the phone's size until Home builds a new view.
- The number of our widget host (262) must never change, or Android forgets the widget.

## Evidence

- Unit tests cover which widgets count as weather, the two boxes, the size in dp, and the sentence for each state.
- The section `widget` of the check program uses made-up widgets that Android sees as another app (AgDR-0030). They are Java, because their process has no Kotlin library.

**Not tested:** a real weather app, the setup page of a real widget, a real phone, a restart of the phone, an update of Hopscreen, and a car.

**A drive must show** that the widget of a real weather app gets new values while Android Auto is in front, and that a light widget does not dazzle by night.

## Artifacts

- Issues #262 and #240, `docs/car-screen.md`
- `carui/HomeWidget.kt`, `carui/WidgetInBox.kt`, `carui/WidgetBox.kt`, `carui/WeatherWidgets.kt` and `ui/CarWidgetScreen.kt`
- `WidgetBoxTest.kt`, `WeatherWidgetsTest.kt`, and the section `widget` of the check program
