<p align="center">
  <a href="#download"><img src="docs/assets/hero-en.png" alt="Hopscreen: your phone, on the big screen. Android Auto on CarbitLink and QDLink car screens. A phone shows the app, and a car screen shows Starting Android Auto." width="100%" /></a>
</p>

<p align="center">
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases/latest"><img src="https://img.shields.io/github/v/release/MohammedEl-sayedAhmed/Hopscreen?color=111214" alt="Latest release" /></a>
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases"><img src="https://img.shields.io/github/downloads/MohammedEl-sayedAhmed/Hopscreen/total?color=111214" alt="Downloads" /></a>
  <a href="#what-you-need"><img src="https://img.shields.io/badge/Android-10%2B-111214?logo=android&logoColor=white" alt="Needs Android 10 or newer" /></a>
  <a href="#will-it-work-in-my-car"><img src="https://img.shields.io/badge/works%20with-CarbitLink%20%7C%20QDLink-111214" alt="Works with CarbitLink and QDLink" /></a>
  <br />
  <a href="#how-to-use"><img src="https://img.shields.io/badge/languages-English%20%7C%20Arabic-111214" alt="In English and Arabic" /></a>
  <a href="docs/guide.md#privacy"><img src="https://img.shields.io/badge/ads-none-111214" alt="No ads" /></a>
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases"><img src="https://img.shields.io/github/v/release/MohammedEl-sayedAhmed/Hopscreen?include_prereleases&filter=*-preview*&label=preview&color=111214" alt="Newest preview" /></a>
  <br />
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/workflows/android-ci.yml"><img src="https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/workflows/android-ci.yml/badge.svg?branch=main" alt="Android CI" /></a>
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/workflows/codeql.yml"><img src="https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/workflows/codeql.yml/badge.svg?branch=main" alt="CodeQL" /></a>
  <a href="https://scorecard.dev/viewer/?uri=github.com/MohammedEl-sayedAhmed/Hopscreen"><img src="https://api.scorecard.dev/projects/github.com/MohammedEl-sayedAhmed/Hopscreen/badge" alt="OpenSSF Scorecard" /></a>
  <br />
  <a href="LICENSE"><img src="https://img.shields.io/github/license/MohammedEl-sayedAhmed/Hopscreen?color=111214" alt="License: GPL-3.0" /></a>
  <a href="docs/building.md"><img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-111214?logo=kotlin&logoColor=white" alt="Written in Kotlin with Jetpack Compose" /></a>
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/commits/main"><img src="https://img.shields.io/github/last-commit/MohammedEl-sayedAhmed/Hopscreen?color=111214" alt="Last commit" /></a>
</p>

Website, in English and Arabic: <https://mohammedel-sayedahmed.github.io/Hopscreen/>

Hopscreen brings Android Auto to cars whose screen only supports CarbitLink (also called EasyConnection) or QDLink phone mirroring.

The app runs on your phone. It starts a local Android Auto session and sends it to the car, over a USB cable or wirelessly over Wi-Fi Direct. Touches on the car screen go back to Android Auto.

## How it works

<p align="center">
  <img src="docs/assets/parts-en.svg" alt="Diagram: on the phone, Android Auto makes the picture and Hopscreen sends it to the car's phone-link app over a USB cable or Wi-Fi Direct. Touches go back to the phone. Sound goes over the phone's own Bluetooth to the car speakers." width="100%" />
</p>

## How to use

1. [Download](#download) the app and install it.
2. Do the four setup steps that the app shows.
3. Plug the phone into the car, or tap Connect without a cable.

The user guide shows every step with pictures:

- [User guide in English](docs/guide.md)
- [دليل الاستخدام بالعربي](docs/guide.ar.md)

Good to know:

- Keep the phone paired with the car's Bluetooth. Music, navigation voice and calls play through it.
- Do not run another app that connects your phone to the car's screen while Hopscreen is on. Both apps answer the same car, so the connection fails.
- The app uses location for night mode, on the phone only. It sends your position, speed, altitude and heading, and the time of the reading, to the car only if you turn on **Send location to the car** in Settings.

## Screenshots

The app on your phone, in light and dark (the picture follows your GitHub theme):

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup1-en-dark.webp"><img src="site/shots/setup1-en-light.webp" alt="Setup screen: allow notifications, location and the microphone, with an Allow button." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup2-en-dark.webp"><img src="site/shots/setup2-en-light.webp" alt="Setup screen: turn on Android Auto developer mode by tapping Version ten times." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup3-en-dark.webp"><img src="site/shots/setup3-en-light.webp" alt="Setup screen: start Android Auto&#x27;s server from the three-dot menu with Start head unit server." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup4-en-dark.webp"><img src="site/shots/setup4-en-light.webp" alt="Setup screen: connect to your car, plugged in or without a cable." width="150" height="333" /></picture>
</p>

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/home-en-dark.webp"><img src="site/shots/home-en-light.webp" alt="Home screen: Ready to drive, with what your car shows now." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/settings-en-dark.webp"><img src="site/shots/settings-en-light.webp" alt="Settings screen: Send location to the car, Check for updates, Help, About and Advanced." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/help-en-dark.webp"><img src="site/shots/help-en-light.webp" alt="Help screen: fixes for a car that shows its own page while the phone is linked, a car screen that shows nothing, Android Auto needing a tap, and the phone asking which app to open." width="150" height="333" /></picture>
</p>

The two pages the car screen shows:

<p align="center">
  <img src="site/shots/car-waiting-en-dark.webp" alt="Car screen: Start Android Auto on your phone. Open Android Auto, then tap the three-dot menu and Start head unit server." width="400" height="180" />
  <img src="site/shots/car-closed-en-dark.webp" alt="Car screen: Android Auto is closed, with an Open Android Auto button." width="400" height="180" />
</p>

## Download

Download the APK of the [latest release](https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases/latest). Each release also has `SHA256SUMS.txt`, so you can check the file you downloaded. After you install it, the app checks for updates by itself.

- Open the downloaded APK. If Android asks, allow "Install unknown apps" for the app you opened it from (your browser or Files app), then tap Install.
- Releases and previews are signed with the same key, so a newer one installs over an older one. A debug build has a different key, whether you built it yourself or got it from CI. If one is on your phone, uninstall it first.

If Hopscreen works in your car, star this repo. It helps other owners find it.

## Will it work in my car?

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/logos/geely-white.svg"><img src="site/logos/geely-dark.svg" alt="Geely" width="67" height="36" /></picture>&nbsp;&nbsp;&nbsp;
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/logos/chery-white.svg"><img src="site/logos/chery-dark.svg" alt="Chery" width="79" height="30" /></picture>&nbsp;&nbsp;&nbsp;
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/logos/baic-white.svg"><img src="site/logos/baic-dark.svg" alt="BAIC" width="96" height="25" /></picture>&nbsp;&nbsp;&nbsp;
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/logos/changan-white.svg"><img src="site/logos/changan-dark.svg" alt="Changan" width="130" height="13" /></picture>
</p>

Hopscreen has been tested in one car so far, the 2027 Geely Emgrand. Owners have reported its car link working on the other cars in this list:

| Car | Link type | Cable or wireless | Status |
|-----|-----------|-------------------|--------|
| 2027 Geely Emgrand | QDLink | Cable | Tested with Hopscreen, December 2026 |
| 2026 Geely Emgrand (Egypt, head unit EC-KY-4350) | CarbitLink | Cable and wireless | Reported working |
| 2026 Geely Emgrand (Egypt, head unit EC-KY-4350) | QDLink | Cable | Reported working |
| Geely Atlas Pro 2023 | CarbitLink | Cable | Reported working |
| Livan X3 Pro | CarbitLink | Not reported | Reported working |
| Chery Tiggo 8 | QDLink | Not reported | Reported working |
| BAIC BJ30 | Not reported | Not reported | Reported working |
| Changan CS35 Plus | Not reported | Not reported | Reported working |
| One other CarbitLink head unit | CarbitLink | Cable | Reported working |

- **Likely to work:** cars from Geely, Chery, Jetour, BAIC, JAC, GAC and Proton whose screen has CarbitLink, EasyConnection or a "phone link" app. This list comes from adapter listings and owner guides, not from our own tests.
- **Tried it in your car?** Open an [issue](https://github.com/MohammedEl-sayedAhmed/Hopscreen/issues) with the car model and year, the name of the phone-link app on the car screen, cable or wireless, and whether it worked.

<sub>The names and logos belong to their owners. Hopscreen is not affiliated with them.</sub>

## What you need

- An Android 10 or newer phone with Android Auto
- A car whose screen has CarbitLink, EasyConnection or QDLink
- A USB data cable, or Wi-Fi turned on for wireless

## If something goes wrong

- **"Android Auto needs a tap":** Android Auto's server stops when the phone restarts. Tap the notification, then ⋮ and Start head unit server.
- **Stuck on "Starting Android Auto…":** after a few seconds, and at most about a minute, the car screen and a phone notification say "Android Auto isn't responding". Tap the notification, then ⋮, then Stop head unit server, then Start head unit server.
- **The QDLink app opens instead:** go to Settings → Apps → QDLink → Open by default, clear it, then plug in again and choose Hopscreen.
- **Can't find your car:** make sure the car screen is on and showing the phone-link page, Wi-Fi is on, and the phone is close by.

## Known limits

- Android Auto's developer mode is not an official feature, so an Android Auto update can break it.
- QDLink cars work over cable only.

## Privacy and usage counts

The app from GitHub Releases sends a few anonymous usage counts to Aptabase, in the EU, after a notice at the first start.
The counts hold no location and no lasting ID. Aptabase keeps them for up to 5 years.
To stop them, turn off **Send anonymous usage counts** in **Settings**, **Privacy**.
The [privacy page](https://mohammedel-sayedahmed.github.io/Hopscreen/privacy/) says what the app and the website send, and where it goes.
[Usage counts](docs/usage-counts.md) lists each event and value, as the code sends them.

## Building

To build the app or make a release, see [Building Hopscreen](docs/building.md).

## Credits

Hopscreen is based on [AA Bridge](https://github.com/alimorgaan/AA-Bridge) by Ali Morgan, which is based on [CarAALink](https://github.com/JObersi10/CarAALink) by JObersi10. The Android Auto head unit certificate and private key come from aasdk, see [PROVENANCE.md](app/src/main/assets/aa/PROVENANCE.md).

This repository holds the imported code as one commit. The full history of that code is in the AA Bridge and CarAALink repositories.

- Copyright (C) 2026 Mohammed Ammar, for the Hopscreen changes
- Copyright (C) 2026 Ali Morgan, for AA Bridge
- Copyright (C) 2026 JObersi10, for CarAALink

## License

GPL-3.0, see [LICENSE](LICENSE).

Android Auto is a trademark of Google LLC. Hopscreen is not affiliated with Google or the makers of CarbitLink or QDLink.
