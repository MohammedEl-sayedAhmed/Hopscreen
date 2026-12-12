<p align="center">
  <a href="#download"><img src="docs/assets/hero-en.png" alt="Hopscreen: your phone, on the big screen. Android Auto on CarbitLink and QDLink car screens. A phone shows the app, and a car screen shows Starting Android Auto." width="100%" /></a>
</p>

<p align="center">
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/stargazers"><img src="https://img.shields.io/github/stars/MohammedEl-sayedAhmed/Hopscreen?style=flat&color=111214" alt="Stars" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/MohammedEl-sayedAhmed/Hopscreen?color=111214" alt="License: GPL-3.0" /></a>
</p>

Website, in English and Arabic: <https://mohammedel-sayedahmed.github.io/Hopscreen/>

Hopscreen brings Android Auto to cars whose screen only supports CarbitLink (also called EasyConnection) or QDLink phone mirroring.

The app runs on your phone. It starts a local Android Auto session and sends it to the car, over a USB cable or wirelessly over Wi-Fi Direct. Touches on the car screen go back to Android Auto.

## How to use

1. [Download](#download) the app and install it.
2. Do the four setup steps that the app shows.
3. Plug the phone into the car, or tap Connect without a cable.

The user guide shows every step with pictures:

- [User guide in English](docs/guide.md)
- [دليل الاستخدام بالعربي](docs/guide.ar.md)

## Screenshots

The app on your phone, in light and dark (the picture follows your GitHub theme):

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup1-en-dark.webp"><img src="site/shots/setup1-en-light.webp" alt="Setup screen: allow notifications, location and the microphone, with an Allow button." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup2-en-dark.webp"><img src="site/shots/setup2-en-light.webp" alt="Setup screen: turn on Android Auto developer mode by tapping Version ten times." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup3-en-dark.webp"><img src="site/shots/setup3-en-light.webp" alt="Setup screen: start Android Auto&#x27;s server from the three-dot menu with Start head unit server." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/setup4-en-dark.webp"><img src="site/shots/setup4-en-light.webp" alt="Setup screen: connect to your car, plugged in or without a cable." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/home-en-dark.webp"><img src="site/shots/home-en-light.webp" alt="Home screen: Ready to drive, with what your car shows now." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/settings-en-dark.webp"><img src="site/shots/settings-en-light.webp" alt="Settings screen: check for updates, Help, About and Advanced." width="150" height="333" /></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/help-en-dark.webp"><img src="site/shots/help-en-light.webp" alt="Help screen: fixes for a car screen that shows nothing, Android Auto needing a tap, and the phone asking which app to open." width="150" height="333" /></picture>
</p>

The two pages the car screen shows:

<p align="center">
  <img src="site/shots/car-waiting-en-dark.webp" alt="Car screen: Start Android Auto on your phone. Open Android Auto, then tap the three-dot menu and Start head unit server." width="400" height="180" />
  <img src="site/shots/car-closed-en-dark.webp" alt="Car screen: Android Auto is closed, with an Open Android Auto button." width="400" height="180" />
</p>

## Download

Download the APK of the [latest release](../../releases/latest). Each release also has `SHA256SUMS.txt`, so you can check the file you downloaded. After you install it, the app checks for updates by itself. To build the app yourself, see [Building](#building).

If Hopscreen works in your car, star this repo. It helps other owners find it.

## Will it work in my car?

Hopscreen has been tested in one car so far, the 2027 Geely Emgrand. Owners have reported its car link working on the other cars in this list:

- **Reported working:** 2027 Geely Emgrand (QDLink over cable; tested with Hopscreen, December 2026), 2026 Geely Emgrand (Egypt, head unit EC-KY-4350; CarbitLink over cable and wireless, QDLink over cable), Geely Atlas Pro 2023 (CarbitLink, cable), Livan X3 Pro (CarbitLink), Chery Tiggo 8 (QDLink), BAIC BJ30, Changan CS35 Plus, and one other CarbitLink head unit over cable.
- **Likely to work:** cars from Geely, Chery, Jetour, BAIC, JAC, GAC and Proton whose screen has CarbitLink, EasyConnection or a "phone link" app. This list comes from adapter listings and owner guides, not from our own tests.
- **Tried it in your car?** Open an [issue](../../issues) with the car model and year, the name of the phone-link app on the car screen, cable or wireless, and whether it worked.

## What you need

- An Android 10 or newer phone with Android Auto
- A car whose screen has CarbitLink, EasyConnection or QDLink
- A USB data cable, or Wi-Fi turned on for wireless

## Setup

Install the APK first:

- Open the downloaded APK. If Android asks, allow "Install unknown apps" for the app you opened it from (your browser or Files app), then tap Install.
- Have an earlier test build of Hopscreen on your phone? Uninstall it first. The first release is signed with a different key than test builds, so Android refuses to install it over them. Later updates install normally.

The app then walks you through the rest the first time:

1. Allow notifications, location and the microphone. The app uses location for night mode, on the phone only. It sends your position, speed, altitude and heading, and the time of the reading, to the car only if you turn on **Send location to the car** in Settings. Wireless also needs Nearby devices on Android 13 or newer, or precise location on Android 10 to 12. The Nearby cars screen asks for it when it opens.
2. Turn on Android Auto developer mode: open Android Auto settings and tap Version 10 times.
3. Start Android Auto's server: tap ⋮, then Start head unit server.
4. Connect to your car:
   - **Cable:** plug the phone into the car's USB port, then choose Hopscreen and Always.
   - **Wireless:** tap Connect without a cable, then tap your car. Keep the car screen on the phone-link page.

Do not run another app that connects your phone to the car's screen while Hopscreen is on. Both apps answer the same car, so the connection fails.

## Every drive

- **Cable:** plug in. On some cars, such as a car with a QDLink head unit, you then open the car's phone-link app (for example QDLink) on the car screen. Android Auto shows there. Home says "Phone linked" until the car shows the picture.
- **Wireless:** open Hopscreen. It finds your car and connects. You can close the app after that.

Plugging in the cable while connected wirelessly switches over without restarting Android Auto. Music, navigation voice and calls play through the phone's Bluetooth to the car, so keep the phone paired with the car.

## If something goes wrong

- **"Android Auto needs a tap":** Android Auto's server stops when the phone restarts. Tap the notification, then ⋮ and Start head unit server.
- **Stuck on "Starting Android Auto…":** after about a minute, the car screen and a phone notification say "Android Auto isn't responding". Tap the notification, then ⋮, then Stop head unit server, then Start head unit server.
- **The QDLink app opens instead:** go to Settings → Apps → QDLink → Open by default, clear it, then plug in again and choose Hopscreen.
- **Can't find your car:** make sure the car screen is on and showing the phone-link page, Wi-Fi is on, and the phone is close by.

## Known limits

- Android Auto's developer mode is not an official feature, so an Android Auto update can break it.
- QDLink cars work over cable only.

## Building

Needs JDK 17 and the Android SDK.

```bash
./gradlew assembleGithubDebug
./gradlew testGithubDebugUnitTest testPlayDebugUnitTest
```

The second command runs the unit tests of both flavors. CI runs the same tasks.

The app has two flavors with the same app ID: `github`, which updates itself from GitHub Releases, and `play`, which has no update code. `assemblePlayDebug` builds the second one. See [AgDR-0011](docs/agdr/AgDR-0011-github-and-play-flavors.md).

The version is `appVersionName` in `app/build.gradle.kts`. The build computes `versionCode` from it. The scheme is in [AgDR-0006](docs/agdr/AgDR-0006-version-scheme.md), updated by [AgDR-0009](docs/agdr/AgDR-0009-preview-version-codes.md) for previews.

Release builds are signed only when `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) is in the project root. It is gitignored.

To make a release, see [How to make a release](docs/releasing.md).

## Credits

Hopscreen is based on [AA Bridge](https://github.com/alimorgaan/AA-Bridge) by Ali Morgan, which is based on [CarAALink](https://github.com/JObersi10/CarAALink) by JObersi10. The Android Auto head unit certificate and private key come from aasdk, see [PROVENANCE.md](app/src/main/assets/aa/PROVENANCE.md).

This repository holds the imported code as one commit. The full history of that code is in the AA Bridge and CarAALink repositories.

- Copyright (C) 2026 Mohammed Ammar, for the Hopscreen changes
- Copyright (C) 2026 Ali Morgan, for AA Bridge
- Copyright (C) 2026 JObersi10, for CarAALink

## License

GPL-3.0, see [LICENSE](LICENSE).

Android Auto is a trademark of Google LLC. Hopscreen is not affiliated with Google or the makers of CarbitLink or QDLink.
