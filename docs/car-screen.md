# Build sheet: our own car screen

This sheet gives the sizes, colours and states of four parts: the bar, Home, the call strip and Settings.
The owner approved it on 2026-12-28. No part of it was tested in a car. The drawings that it speaks of are not in the repository.

The code is in `carui/`. `CarUi.kt` holds the units, colours and text styles. The window under it is in [AgDR-0028](agdr/AgDR-0028-one-car-window-with-our-own-layer.md).

## What is built

The switch "New car screen" in Developer tools turns it on. It is off by default.

| Part | State |
|---|---|
| Home: clock, All apps, start guide, music buttons, "nothing plays" (#250) | Built |
| Home: the song with its cover and its colours (#251) | Built |
| The bar, and Android Auto beside it (#253) | Built. See [AgDR-0031](agdr/AgDR-0031-android-auto-beside-our-own-bar.md) |
| A call: the call card on Home, the call strip, and the Phone button of the bar (#257) | Built. Nobody has tried Answer, Decline and Hang up in a real call. See [AgDR-0034](agdr/AgDR-0034-a-call-through-android-auto.md) |
| Home: the next prayer beside the clock (#258) | Built. The driver turns it on in the phone app: Settings, Car screen, Home page |
| Home: speed and trip (#261) | Built. See [AgDR-0033](agdr/AgDR-0033-speed-and-trip-from-the-phone-gps.md). The driver types the two numbers of the cost in the phone app: Settings, Car screen, Home page |
| Settings, and its card on Home (#263) | Built. See [AgDR-0036](agdr/AgDR-0036-settings-on-the-car-screen.md) |
| Home: widget, the prayer under the widget | Not built. A card that is not built does not show |

A second switch, "Show Android Auto's own bar", takes our bar away and gives Android Auto the whole screen. Home then has no Settings card, because the way back is a button of our bar.

Where the code differs from the sheet:

- **"Nothing plays"** has three buttons, not one. Previous and next are the same as before Android Auto.
- **The colours from the cover** have a fixed lightness, the one of the example below. Only the hue and the strength come from the cover, so no colour needs a correction. The hue is the one with the largest area. A cover without a colour gives greys.
- **The song and the artist** follow the rule "Long texts of a song" under the music card.
- **Three looks of the song have no drawing.** No cover: a note in a raised square, with card, ink and track. A length that is not known: no line and no times. Paused or stopped: the play icon on accent.
- **A gap between two songs** keeps the playing look for 2 seconds. A stop that goes on shows after about 2.5 seconds, because the song data first waits 0.5 seconds for the end of a song change.
- **The progress** is drawn again twice a second, and only while Home shows.
- **The line of the start guide** is the text that the app had before: "Open Android Auto, then tap". It has one line on both layouts.
- **Three states of the guide have no drawing.** "Starting": the title and a moving line of 360 x 8 (narrow 280). "Closed": the title and one ink button, 120 high (narrow 104). "Not responding": two marked rows, at y 140 and y 236 in the phone drawing.
- **The date** has the form of the phone's language, for example "Monday, December 28".
- **Fonts** are the phone's own ones.
- **The bar:** Maps, Phone and Voice are off until Android Auto's first picture shows, also while "Starting" stands there. Music leads to Home until then.
- **No button looks selected** after "All apps", at the start of Android Auto, and when a key did not go out.
- **The Hopscreen mark** is 44 wide, and its picture has an empty edge around it.
- **The size of the picture** is rounded to whole pixels. Beside it, one more pixel of Android Auto can lie under our frame. A video that is scaled up, for example "720p" on 1760 x 720, can lose up to about 2 pixels there.
- **Day or night** is the value that Android Auto gets: the look that the driver chose, or the sun's one with "Auto". With "Auto", it is night until the phone knows a location. When the location goes off later, the last look stays.
- **A screen that is not designed** shows the page from before.
- **A call button takes no press for one second** after a press, and after another call or other buttons came to its place. Hang up comes where Answer stood. Of two calls, the second one takes the place of the first when that one ends. So a finger that was on its way never ends the wrong call.
- **The strip hides on one page of Android Auto only:** the Phone page that the driver opened with our bar. The app does not know a page that the driver opens inside Android Auto. With Android Auto's own bar, the strip shows on every page.
- **The strip needs a picture of Android Auto.** Before the first one, it does not show.
- **A number on the strip** gets smaller than 28 where 28 is too wide, down to 20. On the narrow strip, this is so beside a call time above one hour.
- **A number or "Unknown number" on the call card** has the size and the weight of a name.
- **Settings is open in the place of Home.** The bar shows the time, the cover of the song and the call time there, as over Android Auto. Settings stays open when Android Auto ends. A new session of Android Auto comes to the front and closes it.
- **No size looks selected** when the driver typed a number on the phone. A tap on a size then takes the place of the number.
- **A new size** counts when the next session of Android Auto starts. A session that only lost its connection for a moment keeps its size.
- **A choice in the first 500 ms** after the page opened does nothing. The second tap of a double tap on the Settings card could choose "Night" otherwise.
- **The look** is also in the phone app: Settings, Car screen. It counts only with the switch "New car screen".
- **A call never changes the page.** A driver on Maps sees a ringing call on the Phone button and in Android Auto's own card.
- **The next prayer** follows the rules "Next prayer" under the clock card. The sheet gives only its sizes and its place.

## Units and other screen sizes

All numbers are **units** on a screen of 1760 x 720. On that screen, 1 unit is 1 px.

| Step | Rule |
|---|---|
| Scale | `s = screen height / 720`. Multiply every number by `s`. |
| Width in units | `W = screen width / s`. For 1760 x 720, W is 1760. For 1024 x 600, W is 1229. |
| Wide layout | W is 1700 or more. |
| Narrow layout | W is from 1200 to 1699. Use the "Narrow" columns. |
| Not designed | W below 1200, and portrait screens. |

- The left part keeps its size. The right part takes the rest of the width.
- On the narrow layout, the smallest text is 28 units and the smallest touch target is 100 units (previous and next before Android Auto). In px:

  | Screen | Text | Touch target |
  |---|---|---|
  | 1280 x 720 | 28 | 100 |
  | 1024 x 600 | 23 | 83 |
  | 800 x 480 | 19 | 67 |

- A text that does not fit in its place gets smaller, down to 70% of its size.
- The narrow layout was drawn at 1024 x 600. Home was also drawn at 1280 x 720.

## Shared rules

| Item | Value |
|---|---|
| Page edge, gap between cards | 20 |
| Card corner | 40 |
| Font | Roboto. Arabic: Noto Sans Arabic UI |
| Weights | 400 normal, 500 clock, speed and button labels, 600 to 700 titles and values |
| Digits | Latin digits of equal width, in both languages |
| Icons | Material Symbols Outlined (Apache 2.0). Filled when selected |
| Motion | None, except the song progress |
| Shadows, gradients, blur | None |

**Arabic:** the cards on Home and the rows in Settings mirror. These parts do not mirror: the bar, the call strip, the music buttons, the song progress and the clock.

## Colours

| Token | Day | Night | Use |
|---|---|---|---|
| ground | #E9E9EC | #111214 | Page and bar |
| card | #FFFFFF | #1D1E22 | Cards, Voice button |
| raised | #EFEFF1 | #2A2B30 | Choice group, avatar |
| text | #111214 | #F4F4F5 | Main text and icons |
| text2 | #4D4E53 | #B4B5BB | Second text |
| ink / on-ink | #111214 / #FFFFFF | #F4F4F5 / #111214 | Selected button, play without a cover |
| off | #7F8087 | #6F7077 | Button that does not work yet |
| track | #D3D3D8 | #3A3B41 | Lines between rows |
| yes | #18794A | #1C7D4E | Call state, Answer. White on it |
| no | #C5302F | #C93A38 | Hang up, Decline. White on it |
| glass | #111214 at 66% | the same | Call strip. White on it |
| widget layer | none | #000000 at 30% | Over the widget box |

**Colours from the song cover.** These values belong to the example cover:

| Token | Day | Night | Rule |
|---|---|---|---|
| tint (music card) | #D6E8E3 | #17302D | Very light by day, very dark by night |
| accent / on-accent | #0E5A54 / #FFFFFF | #8ED6C9 / #0B2623 | accent on tint, and on-accent on accent: at least 4.5:1 |
| tint track | #A9C6BF | #345450 | accent on it: at least 3:1 |
| tint text2 | #38504C | #A9C5BF | On tint: at least 4.5:1 |

Calculate them for each song and correct them until they pass. Without a cover, use card, ink and track.

## 1. The bar

The bar covers Android Auto's own bar. It is on every page and stays at the left.

| Part | x, y | Size | Text or icon |
|---|---|---|---|
| Bar | 0, 0 | 120 x 720 | ground |
| Top slot | 0, 20 | 120 x 76 | Time 36, weight 600. On Home: the Hopscreen mark, 44 x 48 |
| Home | 14, 124 | 92 x 92, corner 30 | `home` 52 |
| Maps | 14, 230 | the same | `location_on` 52 |
| Music | 14, 336 | the same | `music_note` 52 |
| Phone | 14, 442 | the same | `call` 52 |
| Voice | 14, 608 | 92 x 92, round | `mic` 52, on card |

Narrow: each button is 102 x 102, at x 9 and 5 higher.

| State | Look |
|---|---|
| Selected | ink with an on-ink icon, filled |
| Music plays, and the page has no music card | Music shows the cover, 68 x 68, corner 20 |
| Phone rings | Phone is yes with white. A ring of 4 in yes, 5 away from the button |
| Call runs | Phone is yes with white |
| Call runs, and the page shows no call card or strip | The same, with icon 44 and the call time 28, weight 600 |
| Android Auto has not started | Maps, Phone and Voice use off |

**Android Auto's picture** lies at x 140, y 20, with the size W - 160 by 680 and corner 40.
Android Auto's own bar is 80 dp wide: 89 at the size "Small", 107 at "Medium" and 121 at "Large". So Android Auto's area starts at x 51, 33 or 19, and our bar hides that bar.

## 2. Home

### Cards

| Card | Wide: x, y, size | Narrow: x, y, size |
|---|---|---|
| Music | 140, 20, 700 x 680 | 140, 20, 440 x 680 |
| Clock | 860, 20, 880 x 360 | 600, 20, (W - 620) x 360 |
| Speed and trip | 860, 400, 670 x 300 | 600, 400, (W - 790) x 300 |
| All apps | 1550, 400, 190 x 140 | W - 170, 400, 150 x 140 |
| Settings | 1550, 560, 190 x 140 | W - 170, 560, 150 x 140 |

### Music card

| Part | Wide | Narrow |
|---|---|---|
| Cover | 240, at 40, 40 in the card, corner 24 | 210, at 32, 32 |
| Song | 50, weight 700, beside the cover. Arabic: 46 | 42, under the cover |
| Artist | 36 | 32 |
| Progress line | 8 high, at y 338 in the card, 40 from both sides | at y 390, 32 from both sides |
| Times | 28, 12 under the line | the same |
| Play or pause | 156 round, accent, 44 above the card's lower edge | 128, 32 above |
| Previous, next | 116 round target, icon 72, gap 56 | 102, icon 63, gap 18 |

**Long texts of a song.** Most real titles are longer than the one in the drawing.

| Text | Wide | Narrow |
|---|---|---|
| Song | Up to two lines at 50 (Arabic 46). If two lines are not enough, smaller, down to 42. Then "…" | One line, 42 down to 34. Then "…". Two lines would reach the progress line |
| Artist | One line, 36 down to 30. Then "…" | One line, 32 down to 28. Then "…" |

- The song and the artist stay centred beside the cover as one block. Two lines, the gap and the artist fit into the 240 of the cover.
- Each text starts at the side of its own language and runs in its direction: an Arabic title at the right, also on an English page. So a mixed title, such as an Arabic name with "(Live)", keeps the order of its words.
- A text is Arabic when its first letter is. An Arabic text gets the higher line of Arabic letters: 1.45 beside the cover, and 1.3 under the cover of the narrow layout, with 12 between the cover and the song.

### Clock card

| Part | Wide | Narrow |
|---|---|---|
| Clock area | First 440 of the card, centred | First 290 |
| Time | 150, weight 500 | 100 |
| Date | 34, text2, 16 under the time | 28, short form ("Mon 28 Dec") |
| Widget box | 416 x 208, 20 from the top and the outer edge, corner 28 | Width is the smaller of 416 and W - 934. Height is half |
| Next prayer | Under the box, centred in the space that is left | the same |
| Prayer icon | `mosque` 60 | 44 |
| Prayer name and time | 44, weight 600 | 32 |
| Time left | 32, text2 | 28 |

### Next prayer

The phone calculates the times itself and sends nothing ([AgDR-0032](agdr/AgDR-0032-prayer-times.md)).

| Item | Rule |
|---|---|
| Texts | "Dhuhr 11:57" and "in 1 h 33 min". Below one hour: "in 32 min". Whole hours: "in 2 h". In the minute of the prayer: "now" |
| Arabic | "الظهر 11:57" and "بعد ساعة و33 دقيقة", with the plural forms of Arabic. In the minute of the prayer: "الآن" |
| Time | 12 or 24 hours like the clock beside it, in the phone's time zone |
| After Isha | Fajr of the next day |
| Change | Together with the clock's minute. A new setting on the phone shows at the next minute |
| Icon and text | 20 apart (narrow 12). The text ends 32 before the card's edge (narrow 20) |
| A long name | Gets smaller, down to 70%, like every text |
| Arabic on the narrow layout | 36, as in English. The sheet gives no other size |
| Hidden | The driver has it off, the phone knows no place, or the sun does not rise or set on that day. Then the clock stays where it is |
| Friday | The name stays "Dhuhr" |

The place is the phone's last known one, so it can be old. Android can refuse it while the phone is locked, and then the card uses the last one that it read.

### The widget box

| Case | Rule |
|---|---|
| Widget about 2:1 | Box 416 x 208 (about 378 x 189 dp at 1.1 px per dp) |
| Widget 3:1 or flatter | Box 416 x 104. Prayer: icon 68, text 48 and 34. Narrow: 48, 34 and 28 |
| Widget does not accept the size | Centre it in the box. Do not stretch it |
| Night | Put the widget layer over it |
| Touch | None in the first version. A tap on the box does nothing |
| No widget chosen | No box and no hint. Prayer beside the clock, centred in the height: icon 66, text 54 (Arabic 50) and 36, at 460 in the card. Narrow: 48, 36 and 28, at 298 |

The widget keeps its own colours and font, so we cannot promise its contrast. The driver chooses it on the phone.

### Speed and trip

| Part | Wide | Narrow |
|---|---|---|
| Speed | 156, weight 500, centred in the first 440 | 112, first 200 |
| km/h | 34, text2 | 28 |
| Trip text starts at | 416 in the card | 208 |
| "This trip" | 32, text2 | 28 |
| Distance, time, cost | 42, weight 600, one per line | 34 |

The cost always has the sign ≈.

The rules of the card ([AgDR-0033](agdr/AgDR-0033-speed-and-trip-from-the-phone-gps.md)):

- The speed is the one that the phone's GPS measures, in whole km/h. Below 3 km/h it is 0, and it leaves 0 only above 5 km/h.
- After 5 seconds with no value, the speed is "–".
- The trip starts with the connection to the car. A connection that comes back in less than 10 minutes goes on with the trip.
- The distance has one decimal below 100 km, and none from there on. The time is "26 min", "3 h" or "3 h 5 min". It includes stops.
- The cost shows only when the driver typed the fuel use and the price. It is a whole number with the name of the currency.
- On the narrow card, a speed of three digits is a little smaller, so that it keeps 12 from the edge of the card and 20 from the trip.
- "km/h" stands under the speed, with a gap of 8 (narrow 6). The lines of the trip have a gap of 11 (narrow 8), and none in Arabic.

### All apps and Settings

Icon 50 (`apps`, `tune`), label 28, weight 500. The whole card is the target.

### States

| State | What changes |
|---|---|
| Nothing plays | Music card uses card. Title 52, hint 34, one play button of 168 in ink |
| Phone rings | The call card takes the place of the music card, with "Calling you", Decline and Answer |
| Call runs | The call card with the call time and one Hang up button |
| Android Auto has not started | The start guide takes the place of the music card. The music buttons take the place of speed and trip. All apps uses off |
| No speed yet | Show "–" in place of the number |
| No location permission | Hide the prayer. Show "–" for the speed, and hide the trip. The speed and the trip need the precise location |

The last two states are rules only. There is no picture of them.
The clock card and the two small cards keep their places and sizes in every state.

### Call card

It has the place and size of the music card: 700 x 680, narrow 440 x 680. It uses card. All y values start at the top of the card.

| Part | Wide | Narrow (not drawn) |
|---|---|---|
| Avatar | 184 round, raised, y 52, centred. Icon `person` 106 | 160 round, y 40. Icon 92 |
| Name | 76, weight 700, 24 under the avatar, one line | 56, 20 under the avatar |
| "Calling you" or call time | 44, text2, 6 under the name | 36 |
| Buttons | y 488, 152 high, corner 40, 40 from the side edges. Text 40, icon 58 | 104 high, corner 40, 32 from the side edges. Text 36, icon 48 |
| Decline and Answer | Side by side, each 300 wide, gap 20 | Answer at y 424, Decline at y 544 |
| Hang up | 620 wide | 376 wide, y 544 |

### Start guide

It has the place and size of the music card. It uses card. All y values start at the top of the card.

| Part | Wide | Narrow (not drawn) |
|---|---|---|
| Title, two lines, centred | "Start Android Auto on your phone", 56, weight 700, y 44 | 42 |
| Line under it | "Open Android Auto, tap the three dots, then", 32, text2, 16 under the title | 28, two lines |
| Phone drawing | 540 x 380, y 300, centred. The card's lower edge cuts it | 392 x 380 |
| Phone outline | 3 in text2, upper corners 52 | the same |
| Three dots | Ring of 76, border 4 in text, 32 from the right, y 30 in the drawing. Icon `more_vert` 58 | the same |
| Menu | raised, corner 24, from 97 to 32 before the right edge, y 124 in the drawing | from 24 |
| Marked row | "Start head unit server", 32, weight 500, on-ink on ink. 84 high, corner 18, 16 inside the menu, y 194 in the drawing | text 28 |

The menu text stays in English in every language. The drawing does not mirror.

### Music buttons before Android Auto

They have the place and size of the speed card: 670 x 300, narrow (W - 790) x 300. They are centred in it.

| Part | Wide | Narrow |
|---|---|---|
| Play or pause | 156 round, on-ink on ink, icon `play_pause` 112 | 120, icon 86 |
| Previous, next | 124 round target, icon 77 | 100, icon 62 |
| Gap | 52 | 20 |

## 3. The call strip on Maps

It shows only while a call runs. For an incoming call, Android Auto shows its own card, and we draw nothing on the map.

| Part | Wide | Narrow |
|---|---|---|
| Strip | x W - 744, y 40, 704 x 104, corner 52 | x is the larger of 640 and W - 744. It ends 40 from the right edge of the screen. The same height |
| Name | 42, weight 700, 40 from the left | the same |
| Number without a name | 34, weight 600 | 30 |
| Call time | 38, weight 500 | the same |
| Hang up | 260 x 84 round, 10 from the right. Icon 44, text 34 | 120 x 102, 1 from the right, icon only |
| Gap | 24, and 32 before the button | the same |

| Case | Rule |
|---|---|
| Name does not fit | Make it 34, then cut the end with "…" |
| Arabic name | Right to left, so the cut is at its left end. The strip does not mirror |
| Number | Always left to right. Never cut it. Make it smaller, down to 28 |
| Hidden number | "Unknown number", 34 |

- White on the glass has at least 6.0:1, also over pure white. There is no blur.
- Google's search field ends at about x 618. The strip must start at x 640 or later.

## 4. Settings

One card: x 140, y 20, size W - 160 by 680. It has two rows, each 340 high. A line of 2 in track lies between them.
Home is the selected button in the bar, and it goes back.

| Row | Second line | Control | First value |
|---|---|---|---|
| Android Auto size | Counts at the next connection | Small, Medium, Large | Small |
| Look | Auto follows day and night | Auto, Day, Night | Auto |

"Show Android Auto's own bar" is a setting in the phone app only. When it is on, the driver cannot reach this page.

| Part | Value |
|---|---|
| Row text | 56 from the start edge. Title 44, weight 600. Second line 32, text2 |
| Control | 48 from the end edge |
| Choice group | raised, corner 36, inner edge 8 |
| Choice | 208 x 112, corner 28, text 36, weight 500. Narrow: 164 x 112 |
| Selected choice | ink with on-ink |

## Contrast

Calculated from the colours above:

| Pair | Day | Night |
|---|---|---|
| text2 on card | 8.3 | 8.1 |
| text2 on raised | 7.2 | 6.9 |
| White on yes | 5.4 | 5.1 |
| White on no | 5.5 | 5.1 |
| Example accent on tint | 6.3 | 8.4 |
| off on ground | 3.3 | 3.8 |

Text needs 4.5:1 (WCAG AA). The token off is for buttons that do not work, so 3:1 is our own limit.
