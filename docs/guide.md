# Hopscreen user guide

![Hopscreen: your phone, on the big screen. A phone shows the app, and a car screen shows Starting Android Auto.](assets/hero-en.png)

Read this guide in Arabic: [دليل الاستخدام بالعربي](guide.ar.md)

This guide shows how to install Hopscreen, set it up and use it in your car.

## Contents

- [What Hopscreen does](#what-hopscreen-does)
- [What you need](#what-you-need)
- [Install](#install)
- [First setup](#first-setup)
- [Connect with a cable](#connect-with-a-cable)
- [Connect without a cable](#connect-without-a-cable)
- [Open the car's phone-link app](#open-the-cars-phone-link-app)
- [Every drive](#every-drive)
- [Use the voice button on the wheel](#use-the-voice-button-on-the-wheel)
- [The Home screen](#the-home-screen)
- [Settings](#settings)
- [If something goes wrong](#if-something-goes-wrong)
- [Privacy](#privacy)
- [Words in this guide](#words-in-this-guide)

## What Hopscreen does

Hopscreen shows Android Auto on a car screen that only supports CarbitLink or QDLink phone mirroring.
CarbitLink is also called EasyConnection.

Hopscreen runs on your phone.
It does not replace Android Auto.
It uses the Android Auto app that is on your phone.

1. Android Auto makes the picture on your phone.
2. Hopscreen sends the picture to the phone-link app on the car screen.
3. The car sends your touches back to the phone.

![Diagram: on the phone, Android Auto makes the picture and Hopscreen sends it to the car's phone-link app over a USB cable or Wi-Fi Direct. Touches go back to the phone. Sound goes over the phone's own Bluetooth to the car speakers.](assets/parts-en.svg)

Your phone plays music, navigation voice and calls over its own Bluetooth to the car.
So keep the phone paired with the car.

## What you need

- An Android 10 or newer phone with the Android Auto app.
- A car whose screen has CarbitLink, EasyConnection or QDLink.
- A USB data cable, or Wi-Fi turned on for a connection without a cable.
- The phone paired with the car over Bluetooth, for the sound.

A connection without a cable works with CarbitLink only.
QDLink cars work with a cable only.

The README lists the cars that owners reported: [Will it work in my car?](../README.md#will-it-work-in-my-car)

## Install

1. Open the [latest release](https://github.com/MohammedEl-sayedAhmed/Hopscreen/releases/latest) on your phone.
2. Download the APK file.
3. Open the downloaded file.
4. If Android asks, allow "Install unknown apps" for the app that opened the file.
   That app is your browser or your Files app.
5. Tap **Install**.

Did you build Hopscreen yourself, as a debug build?
Uninstall it first.
Android refuses to install a release over a debug build, because the two have different signing keys.
Releases and previews have the same key, so a newer one installs over an older one.

Each release also has the file `SHA256SUMS.txt`.
Use it to check the file that you downloaded.

After you install it, the app checks for updates by itself.
See [Settings](#settings).

## First setup

The first time you open Hopscreen, it shows four steps.
The app moves to the next step by itself when a step is done.

![Flow chart of the four setup steps: allow notifications, location and microphone. Turn on Android Auto developer mode. Start Android Auto's server. Connect to your car. Then Home opens.](assets/setup-en.svg)

### Step 1: Allow notifications, location and microphone

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/setup1-en-dark.webp"><img src="assets/setup1-en-light.webp" alt="Setup step 1 of 4: Allow notifications, location and microphone, with an Allow button." width="216" height="480"></picture>

1. Tap **Allow**.
2. Allow each permission that Android asks for.

Hopscreen uses each permission for one thing:

- **Notifications** tell you when Android Auto needs a tap.
- **Location** sets night mode. See [Privacy](#privacy).
- **The microphone** is for voice.

Did you refuse a permission?
Tap **Allow** again.
Hopscreen opens its page in the Android settings.
Allow the permission there.

### Step 2: Turn on Android Auto developer mode

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/setup2-en-dark.webp"><img src="assets/setup2-en-light.webp" alt="Setup step 2 of 4: Turn on Android Auto developer mode. In Android Auto settings, tap Version 10 times. Buttons: Open Android Auto, and I did this." width="216" height="480"></picture>

1. Tap **Open Android Auto**. The Android Auto settings open.
2. Tap **Version** 10 times.
3. Go back to Hopscreen.
4. Tap **I did this**.

Developer mode is a part of Android Auto.
It is not an official feature, so an Android Auto update can break it.

### Step 3: Start Android Auto's server

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/setup3-en-dark.webp"><img src="assets/setup3-en-light.webp" alt="Setup step 3 of 4: Start Android Auto's server. Tap the three-dot menu, then Start head unit server. Button: Open Android Auto." width="216" height="480"></picture>

1. Tap **Open Android Auto**.
2. Tap **⋮**, the three-dot menu.
3. Tap **Start head unit server**.
4. Go back to Hopscreen.

Hopscreen moves to step 4 when the server runs.

The server stops when your phone restarts.
Start it again in the same way.
See ["Android Auto needs a tap"](#android-auto-needs-a-tap).

### Step 4: Connect to your car

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/setup4-en-dark.webp"><img src="assets/setup4-en-light.webp" alt="Setup step 4 of 4: Connect to your car. Plug in, then choose Hopscreen and Always. Or connect without a cable. Button: Connect without a cable." width="216" height="480"></picture>

Connect in one of two ways:

- [Connect with a cable](#connect-with-a-cable)
- [Connect without a cable](#connect-without-a-cable)

Setup is done when the car connects for the first time.
Then the Home screen opens.

## Connect with a cable

1. Wait until the phone is on the car's Bluetooth.
2. Plug the phone into the car's USB port. Use a data cable.
3. The first time, Android asks which app to open. Choose **Hopscreen**, then **Always**.
4. Wait until Home says "Phone linked".
5. Look at the car screen. If it still shows its own home page, [open the car's phone-link app](#open-the-cars-phone-link-app).

Android Auto shows on the car screen.
Home says "Android Auto is on your car screen."

![Flow: with a cable, plug in and, the first time, choose Hopscreen and Always. Without a cable, keep the car on its phone-link page, open Hopscreen and, the first time, tap Connect without a cable and your car. Home then says Phone linked. If the car still shows its own home page, open its phone-link app. Then Android Auto is on the car screen.](assets/connect-en.svg)

## Connect without a cable

This connection uses Wi-Fi Direct.
It works with CarbitLink only.
Your phone does not have to join a Wi-Fi network.

1. Turn on Wi-Fi on your phone.
2. On the car screen, open the phone-link page. Keep the car screen on that page.
3. In Hopscreen, tap **Connect without a cable**. The **Nearby cars** screen opens.
4. If Android asks, allow **Nearby devices**. Android 10 to 12 use precise location instead.
5. Tap your car in the list.

Hopscreen remembers this car.
The next time, open Hopscreen and it connects by itself.

Is your car not in the list?
Make sure that the car screen is on and shows the phone-link page.

## Open the car's phone-link app

On some cars, the car screen stays on its own home page after the phone connects.
A car with QDLink is one example.
Home then says "Phone linked. If the car screen shows nothing, open QDLink on the car."

1. Look at the car screen.
2. Open the car's phone-link app.

<img src="assets/car-link-en.svg" alt="Drawing of a car's own home page with app tiles. One tile, named QDLink, is marked: open the phone-link app." width="640">

Android Auto shows inside that app.
The name of the app is different from car to car: QDLink, CarbitLink or EasyConnection.

On these cars, do this on every drive.

## Every drive

- **With a cable:** plug in. If the car screen shows its own home page, open the car's phone-link app.
- **Without a cable:** keep the car on its phone-link page, then open Hopscreen. It finds your car and connects. You can close the app after that.

You can plug in the cable during a connection without a cable.
Hopscreen changes to the cable, and Android Auto does not restart.

Use only one app that connects your phone to the car's screen.
See [Two apps answer the same car](#two-apps-answer-the-same-car).

## Use the voice button on the wheel

This needs Hopscreen 1.2.0 or later.

1. Press the voice button on the wheel. Android Auto's assistant opens on the car screen.
2. Say what you want, for example "Call Sara" or "Navigate home".

This also works when the phone is locked.

The phone must be on the car's Bluetooth, and the car must send the button over Bluetooth.
Not every car does that.

When Hopscreen is not connected to the car, the voice button of a headset opens the phone's own voice app.
If your phone has two or more other voice apps, it can ask which one to open.

### Turn on the voice button

1. In Hopscreen, open **Settings**, then **Advanced**, then **Sound and mic**.
2. Turn on **Voice button opens Android Auto**.
3. If Hopscreen says "Choose Hopscreen, then Always", tap **Choose**.
4. In the phone's list, choose **Hopscreen**, then **Always**.

You do this one time.

### Calls with a locked phone

Gemini makes a call from a locked phone only when you allow it.

1. Open the **Gemini** app on your phone.
2. Tap **Menu**, then your profile picture, then **Settings**.
3. Tap **Gemini on lock screen**.
4. Turn on **Use Gemini without unlocking**.
5. Turn on **Make calls and send messages without unlocking**.

These steps come from Google's help page. We did not test them.
The names can be different on your phone.

### The voice button on a Xiaomi phone

Xiaomi, Redmi and POCO phones have a switch for screens over the lock screen.
It is off for a new app.
Without it, the assistant can open and hear nothing when the phone is locked.

1. Open the page of Hopscreen in the phone's settings.
2. Tap **Other permissions**.
3. Turn on **Show on Lock screen**.

## The Home screen

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/home-ready-en-dark.webp"><img src="assets/home-ready-en-light.webp" alt="Home screen: Ready to drive. Plug into the car, or go wireless. Chips: Server, Link, Car. Button: Connect without a cable." width="216" height="480"></picture>
<picture><source media="(prefers-color-scheme: dark)" srcset="assets/home-needs-tap-en-dark.webp"><img src="assets/home-needs-tap-en-light.webp" alt="Home screen: Start Android Auto. Its server is off. One tap fixes it. Button: Open Android Auto." width="216" height="480"></picture>

The picture at the top shows what your car shows now.
The card below it says what to do.

| Home says | Meaning | What you do |
|-----------|---------|-------------|
| Ready to drive | The server runs. No car is connected. | Plug in, or tap **Connect without a cable**. |
| Start Android Auto | Android Auto's server is off. | Tap **Open Android Auto**, then **⋮**, then **Start head unit server**. |
| Phone linked | The phone and the car are connected. The car does not show the picture yet. | Open the car's phone-link app. |
| Android Auto is on your car screen. | The car shows Android Auto. | Drive. |
| Turn on Wi-Fi | A connection without a cable needs Wi-Fi. | Tap **Wi-Fi settings** and turn on Wi-Fi. |
| Can't find your car | Hopscreen did not find the car over Wi-Fi Direct. | See [Hopscreen can't find your car](#hopscreen-cant-find-your-car). |

The three chips **Server**, **Link** and **Car** show the state of each part.

Hopscreen can ask "Is this your car?" with the name that the car gave.
Tap **Yes**, or tap **Change** and type another name.

**Send logs** makes a file of the app's logs for a person who helps you.
See [Privacy](#privacy).

## Settings

Tap the gear on the Home screen.

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/settings-en-dark.webp"><img src="assets/settings-en-light.webp" alt="Settings screen. Privacy: Send location to the car, off. App: Check for updates, Help, About. For experts: Advanced." width="216" height="480"></picture>
<picture><source media="(prefers-color-scheme: dark)" srcset="assets/advanced-en-dark.webp"><img src="assets/advanced-en-light.webp" alt="Advanced screen: Car picture, Sound and mic, Updates." width="216" height="480"></picture>

| Setting | What it does |
|---------|--------------|
| **Your car** | Shows the car that Hopscreen remembers for a connection without a cable. Tap **Forget** to remove it. This row shows only when there is such a car. |
| **Send location to the car** | Off at first. When it is on and the car asks, Hopscreen sends your position, speed, altitude and heading, and the time of the reading. |
| **Send anonymous usage counts** | On after the first-start notice. Hopscreen sends a few anonymous counts a month, such as your phone and car models. Turn it off to stop them and delete the counts that the phone keeps. Only in the app from GitHub Releases. |
| **Check for updates** | Looks for a newer version now. |
| **Help** | Short fixes, and **Run setup again**. |
| **About** | The version, the licence and the source code. |
| **Advanced** | Settings for experts. See the next table. |

The settings in **Advanced**:

| Screen | Setting | What it does |
|--------|---------|--------------|
| **Car picture** | **Size on the car screen** | **Small**, **Medium**, **Large** or **Number**. It sets how large Android Auto draws text, buttons and cards. **Small** is the setting at first and leaves the most room for the map. Choose **Medium** or **Large** when the text is too small. With **Number** you type the DPI: a higher number draws everything larger. This needs Hopscreen 1.2.0 or later. |
| | **Picture quality** | **Auto**, **720p** or **1080p**. Auto uses 1080p on wide car screens and 720p on small ones. |
| | **Fit to screen** | **Best fit** draws to the shape of the car screen. **Whole picture** shows everything, with black bars. **Fill the screen** cuts off the edges. |
| | **Car screen shape** | **Auto**, **Wide** or **Tall**. Change it only if it is wrong. |
| | **Car profiles** | Saves these settings and loads them again, for each car. |
| **Sound and mic** | **Mic and speaker** | **Phone's own Bluetooth** is the setting at first. **Bluetooth if connected** uses a connected Bluetooth device. **Phone speaker and mic** always uses the phone. |
| | **Voice button opens Android Auto** | Off at first. The voice button on the wheel opens the assistant on the car screen. See [Use the voice button on the wheel](#use-the-voice-button-on-the-wheel). |
| **Updates** | **Check automatically** | Checks once a day and when the app opens. Downloads on Wi-Fi. Tells you only when a newer version is ready. |
| | **Update channel** | **Stable** offers tested releases only. **Preview** also offers the newest preview, which can have bugs. |
| | **Check now** | Looks for a newer version now. |

When you change a picture setting during a drive, Android Auto connects again with the new setting.

The update settings are in the app from GitHub Releases.

## If something goes wrong

The **Help** screen in the app has the same short fixes.

<picture><source media="(prefers-color-scheme: dark)" srcset="assets/help-en-dark.webp"><img src="assets/help-en-light.webp" alt="Help screen with four cards: Phone linked, car shows its own page. The car screen shows nothing. Android Auto needs a tap. My phone asks which app to open." width="216" height="480"></picture>

### "Android Auto needs a tap"

Android Auto's server stops when your phone restarts.
The car screen then shows this page:

<img src="assets/car-waiting-en.svg" alt="Drawing of the car screen with Hopscreen's page: Start Android Auto on your phone. Open Android Auto, then tap the three-dot menu and Start head unit server." width="640">

1. On the phone, tap the notification "Android Auto needs a tap".
2. Tap **⋮**.
3. Tap **Start head unit server**.

### The car screen stays on "Starting Android Auto…"

After a few seconds, and at most about a minute, the car screen and a phone notification say "Android Auto isn't responding".

1. Tap the notification.
2. Tap **⋮**.
3. Tap **Stop head unit server**.
4. Tap **Start head unit server**.

### The car screen says "Android Auto is closed"

You left Android Auto.
Tap **Open Android Auto** on the car screen.

### The car screen shows nothing

1. Check the USB cable. It must be a data cable.
2. Open Android Auto on the phone.
3. Tap **⋮**, then **Start head unit server**.

### Everything on the car screen is too small or too large

Open **Settings**, then **Advanced**, then **Car picture**, and look at **Size on the car screen**.

- **Too small:** choose **Medium** or **Large**.
- **Too large:** choose **Small**.
- **Still too large:** choose **Number** and type a lower number.

This needs Hopscreen 1.2.0 or later.

### You plugged in while the phone was locked

Android can stop Hopscreen from starting while the phone is locked.
Hopscreen keeps the start.

1. Unlock the phone.
2. If Hopscreen is not on the screen, open it.

Hopscreen then starts the connection by itself.
If the car screen stays blank, pull the cable and plug it in again.
A notification on the phone can also ask you to do this: "Plug the cable in again".

### Home says "Phone linked", and the car shows its own page

[Open the car's phone-link app](#open-the-cars-phone-link-app).

### The phone asks which app to open

Choose **Hopscreen**, then **Always**.
The phone does not ask again.

### The QDLink app opens on the phone

1. Open the Android settings.
2. Go to **Apps**, then **QDLink**, then **Open by default**.
3. Clear the default.
4. Plug in again.
5. Choose **Hopscreen**, then **Always**.

### Two apps answer the same car

Use only one app that connects your phone to the car's screen.
Hopscreen is such an app.
The QDLink or CarbitLink app on your phone is another example.
When two of them run, both answer the same car, and the connection fails.

This is not about Android Auto.
Hopscreen uses Android Auto, so keep the Android Auto app on your phone.

### Hopscreen can't find your car

1. Make sure that the car screen is on and shows the phone-link page.
2. Make sure that Wi-Fi is on.
3. Keep the phone close by.
4. Tap **Try again**.

To pick a different car, tap **Choose another car**.

### There is no sound from the car

1. Make sure that the phone is paired with the car over Bluetooth.
2. Open **Settings**, then **Advanced**, then **Sound and mic**.
3. Choose **Phone's own Bluetooth**.

### The music stops by itself after a few seconds

This can happen when the car's Bluetooth connects after the cable.

1. Pull the cable out of the phone.
2. Wait until the phone is on the car's Bluetooth.
3. Plug the cable in again.

### The voice button opens the assistant on the phone, or does nothing

1. Make sure that the phone is on the car's Bluetooth.
2. If the car screen says "Android Auto is closed", tap **Open Android Auto** there.
3. In Hopscreen, open **Settings**, then **Advanced**, then **Sound and mic**.
4. Make sure that **Voice button opens Android Auto** is on.
5. If Hopscreen asks you to choose, choose **Hopscreen**, then **Always**. The phone can forget your choice when you install another voice app. Until you choose again, the button can open the phone's list of apps.

Did Hopscreen turn the setting off again?
Then the phone did not save your choice.
If the phone's list has no **Always**, the voice button cannot work on this phone.

### "Hey Google" stops early when the phone is locked

When the phone's own assistant stops early, Hopscreen opens Android Auto's assistant on the car screen, and you say your request again.
This needs Android 16 with the December 2025 update or newer, and Hopscreen 1.2.0 or later.

### Start again

1. Open **Settings**, then **Help**.
2. Tap **Run setup again**.

### Ask for help

1. Tap **Send logs** on the Home screen.
2. Save the file, or send it to the person who helps you.
3. Open an [issue](https://github.com/MohammedEl-sayedAhmed/Hopscreen/issues) and say what you see.

An issue is public.
The logs hold your phone's model, your car's name and the name of your music app, so look before you attach them.

## Privacy

Hopscreen has no account and no ads. The app from GitHub Releases sends a few anonymous usage counts, which you can turn off (see **Usage counts** below).

- **Location.** Hopscreen uses your location for night mode. That stays on your phone.
- **Location to the car.** Hopscreen sends no location to the car unless you turn on **Send location to the car**. Then, when the car asks, it sends your position, speed, altitude and heading, and the time of the reading. Hopscreen does not save them.
- **Microphone.** Hopscreen uses the microphone for voice in Android Auto.
- **Your phone's name.** The car link tells the car the brand and the model of your phone.
- **Updates.** The app from GitHub Releases asks GitHub for the newest release. It does that once a day and when the app opens. You can turn that off in **Settings**, **Advanced**, **Updates**.
- **Logs.** The app keeps logs on your phone. They leave the phone only when you tap **Send logs** and choose where to send them.
- **Usage counts.** The app from GitHub Releases sends a few anonymous counts a month to Aptabase, in the EU, such as your phone and car models. It sends no location and no ID. The first time you open the app, a notice tells you what it sends; tap **Details** for the kinds of values. The privacy page lists each value. Turn the counts off in **Settings**, **Send anonymous usage counts**.
- **Backup.** Hopscreen's data is not in the Android cloud backup. It does not move to a new phone with the Android device transfer. On a new phone, do the setup again.

## Words in this guide

| Word | Meaning |
|------|---------|
| Android Auto | The app on your phone that shows maps, music and calls for the car. |
| Phone-link app | The app on the car screen that shows a phone's picture. Its name is CarbitLink, EasyConnection or QDLink. |
| Phone-link page | The page of that app on the car screen. |
| Head unit | The car's screen unit. Android Auto uses this word in its menu. |
| Head unit server | A part of Android Auto that Hopscreen connects to. You start it from the **⋮** menu. |
| Developer mode | Hidden settings of Android Auto. They hold the head unit server. |
| Wi-Fi Direct | A Wi-Fi connection from the phone straight to the car, with no network. |
| APK | The file that installs an Android app. |
| DPI | A number for how large Android Auto draws text and buttons. A higher number draws everything larger. |
