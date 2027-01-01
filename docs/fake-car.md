# The fake car

The fake car is a command-line tool in `tools/fake_car/`. It runs on a Linux laptop and plays a QDLink car on the USB cable. With it, you can test the phone side of the car link with no car.

The laptop is the USB host, as the car is. The phone is the USB accessory. The tool starts Android Open Accessory (AOA) mode with the strings `Neusoft` and `QDriveLink`. Android then offers the accessory to Hopscreen, and Hopscreen opens the car link. The tool plays the car side of the start sequence in [protocol.md](protocol.md), reads the video, and writes a report.

Every car value in the tool is made up. The tool holds no recorded car or phone identity.

## What you need

- A Linux laptop with Python 3.10 or later and `libusb-1.0`. The tool needs no Python package.
- Write access to the phone's USB device node. A udev rule for Android phones gives it. `adb` needs the same rule.
- A phone with a **debug build** of Hopscreen and with USB debugging on. A debug build sends no usage counts. A release build with the usage counts on would count each fake session as a session with a made-up car.
- A normal USB data cable.

## Run it

Run the tool from the root of the repo:

```bash
python3 tools/fake_car normal
```

- With one phone on the laptop, the tool finds it: it takes the one USB device that has an `adb` interface.
- With more phones, name one with `--serial <adb serial>` or `--usb <VID:PID>`. For `replug`, use `--serial`: after the reset, the phone can come back with another USB ID.
- The first time, Android asks "Open Hopscreen to handle QDriveLink?". Tick "Always open Hopscreen when QDriveLink is connected" and tap OK. After that, a start needs no tap. The car waits for the phone during the question, so the first report shows a late first message.
- Stop a run with Ctrl+C. The tool still prints the report and releases the USB device.

At the end, the tool resets the USB port and says what the phone did. With `--stay`, the tool leaves the phone in accessory mode. The next run then starts with no AOA request. The app's session of the run before can still be open then. The car sends no heartbeat before a new start, so the app can end that session and start a new one. In one run on the test phone, the phone stopped sending after 16 s and started again at 22 s.

What a test phone with Android 12 did:

- The reset ends accessory mode, as a pulled cable does. The app gets an I/O error within 0.03 s and ends the session within 0.4 s. Android reports the accessory as detached after 0.4 to 0.8 s. The phone is back in its normal USB mode 1 to 2 s after the reset, and `adb` works again with no question on the phone.
- The phone comes back in its default USB mode. A phone that was in file transfer mode before the run is not in it after the run.
- `adb` works while the phone is in accessory mode (USB ID `18d1:2d01`). You can take screenshots and read the app's log during a session.
- The tool reads the kernel's list of USB devices. It does not talk to `adb`. We have no run on a locked phone yet.

`python3 tools/fake_car --help` lists the scenarios. `python3 tools/fake_car <scenario> --help` lists the options of one scenario.

## Scenarios

| Command | What the car does | What it proves |
|---------|-------------------|----------------|
| `normal` | The start sequence, a heartbeat every 3 s, and it reads the video until the time is over. | The phone opens the link, answers the start sequence and sends video. The report gives the time to the first picture and the frame rate. |
| `stops-reading` | A normal start. Then, 5 s after the first picture, it stops reading. It still sends heartbeats. With `--no-heartbeats`, it also stops sending. | The phone's write watchdog: 20 s while the car still sends, 10 s when the car is also silent. A car that does not read cannot see the phone start again. The app's log shows the restarts. |
| `silent` | It reads, and it sends nothing. With `--after S`, it has a normal start and stops sending S seconds after the first picture. | The phone's watchdog for a car that never sends `CAR_INFO` (12 s), or for a car that goes silent (15 s). The report shows when the phone stops and when it starts again. |
| `replug` | A normal session of 15 s (`--after`). Then the tool resets the USB port, waits 3 s (`--gap`), and starts accessory mode again. `--times N` makes N re-plugs. The reset ends accessory mode on the phone, as a pulled cable does. The 5 V line stays up. | The phone's path after a pulled cable and a new plug-in: the read error, the end of the session, the detach and the new start. The tool prints one report for each link, with the time to the first picture. |
| `touch` | A normal session with a tap in the middle of the car screen and a drag from left to right. `--tap X,Y` and `--drag X1,Y1,X2,Y2` set other points. | The phone reads touch messages and passes them to the car screen. Check the result on the phone or in the app's log. |
| `late-answer` | The case of ticket 158. When the phone's first message comes more than 10 s after the accessory start, the car answers the start, takes 3 pictures, and then stops reading and sending. A late car never asks for a key frame. With `--limit 0`, every start is late. | What the phone does when the car stops serving the link after a late start: the write watchdog and the restarts that get no answer. |
| `late-bluetooth` | The sign of a late Bluetooth connection. A normal session. Then, 10 s after the first picture (`--after`), the car sends `BT_ADDR` with `NeedAutoConnect` 0, as when its Bluetooth music link comes up. | The app sees the late connection when the phone also gets a new Bluetooth music output in the run. Music that then stops by itself brings the notice "Plug the cable in again". The video goes on. |
| `wait-bluetooth` | The case of ticket 282. Two links, as `replug`, with 20 s for each. In the first one, turn on a paired Bluetooth headset a few seconds after the start. It is on in the second one. | The report says for each link when the first message came, if the phone waited, and how many messages came before AppStatus. The first link must show a wait and 0 messages, the second one no wait (see below). |

Options for every scenario:

| Option | Meaning |
|--------|---------|
| `--duration S` | How long the car runs. The default is 20 to 45 s, by scenario. |
| `--size WxH`, `--fps N`, `--bitrate N` | The car screen and the video that the car asks for. The default is 1760x720, 60 and 3801600. |
| `--page open`, `--page never`, `--page S` | The QDLink page on the car. `open` (the default): the car asks for a key frame right after the first picture. `S`: the driver opens the page S seconds after the first picture. `never`: the car never asks. |
| `--bt-status N`, `--need-auto-connect 0` or `1` | The two numbers in the car's `BT_ADDR` message. The default is 0 and 1. |
| `--save-video FILE` | Write the H.264 stream to a file. |
| `--verbose` | Print every message with its JSON text. |
| `--stay` | Leave the phone in accessory mode at the end. |
| `--wait S` | How long the tool waits for the phone to come back as an accessory. The default is 10 s. |

A time or a count must be a number that is 0 or more. The tool refuses any other value.

## The report

The tool prints one line for each message as it comes, and then the report. Times count from the AOA start request.

```text
Fake car report: normal
  accessory start        AOA request 53 sent at 0.000 s
  first phone message    1.412 s (AppStatus)
  first video frame      1.790 s
  first picture          1.790 s
  video header           1760x720, frame rate 60, bit rate 3801600, interval 2
  pictures               1043 (2 key frames)
  frames per second      57.1 (over 18.2 s of video)
  longest gap            0.102 s, after 9.371 s
  last picture           19.988 s, 0.012 s before the end
  video bytes            4301220 (1.89 Mbit/s)
  USB bytes              5412864 read, 6144 written, 0 junk
  phone starts           1
  phone to car           AppStatus 1, PHONE_INFO 1, UPDATE_NOTIFY 1, VIDEO_SUP_RSP 1, SPEECH_ARGS 1, HEARTBEAT 7, WhitelistAppOn 19, video config 1043, video 1043
  car to phone           CAR_INFO 1, VIDEO_SUP_REQ 1, VIDEO_ARGS 1, VIDEO_CTRL 1, KEY_FRAME_REQ 1, BT_ADDR 1, HEARTBEAT 6
  writes not taken       0
  events
        1.412 s  phone start 1: AppStatus, Android SDK 31
        1.790 s  first picture
  end                    duration reached (20 s), at 20.000 s
```

The numbers in this example are made up.

- **First phone message** is the time from the accessory start to the phone's AppStatus block. On the test phone it was about 1 s, and 2 s when the app was not running.
- **First picture** is the first video frame of any content. The app first sends its own "Starting Android Auto" page. On the test phone that came 0.2 to 0.6 s after the first message, and the Android Auto screen 3 to 4 s after that. The tool cannot tell the two apart. Look at the saved video.
- **A picture** is one video frame with an access unit. The phone sends a config frame (SPS and PPS) before each one. The report counts the config frames apart.
- **Frames per second** and **longest gap** come from the times at which the pictures reach the laptop. A pause before a new phone start is not a gap.
- **Last picture** is the time of the last picture, and the time from it to the end of the run. When the car stops reading, the time counts to that stop. The frame rate and the longest gap come only from the pictures that came. A long time here shows a video that stopped and did not start again.
- **Phone starts** counts the AppStatus blocks. A second start means that the phone closed its session and opened the link again. In an older preview with `late-bluetooth`, it can also be the second AppStatus of an open session.
- **Key frame … after AppStatus N** is an event. It comes when the phone sends AppStatus again after a picture. In an open session, pictures come before this key frame. After a new start of the link, none come.
- **Writes not taken** counts car messages that the phone did not read in 0.25 s. This happens while the app has no open session.
- **End** is the reason why the run of the car ended: the time was over, the USB link went away, or you stopped the tool. The car cannot see why the phone closed a session. The app's log has that reason.

## Save the video

```bash
python3 tools/fake_car normal --save-video /tmp/car.h264
ffprobe /tmp/car.h264
ffmpeg -i /tmp/car.h264 -frames:v 1 /tmp/car.png
```

The file is the raw H.264 stream in Annex-B form, as the car gets it. `ffprobe`, `ffmpeg` and `ffplay` read it.

A saved video can show the map and the position of the phone. The output of `--verbose` has the brand and the model of the phone. Do not put them in the repo or in an issue. Git ignores `*.h264` files in this repo.

## What the fake car cannot prove

- **Bluetooth.** Music and calls go over the phone's Bluetooth link to the car. The tool has no Bluetooth side. Its `BT_ADDR` message carries a made-up address. `--bt-status` and `--need-auto-connect` only show what the app logs for these numbers.
- **The wait of ticket 282.** The app waits only for real Bluetooth outputs, for music and for calls. So `wait-bluetooth` needs a paired headset with both, and an earlier run of `normal` with the headset on, because the app waits only after a link that had both. The fake car takes a late first message. It cannot show that a real car takes it, or that a real car then plays the music.
- **The verdict "the phone waited".** The tool gives it for a first message more than 3 s after the accessory start. The cause can also be Android's question on the first run, or a locked phone. The app's log has the lines `late bluetooth:`.
- **The wheel buttons.** The tool sends no key events.
- **The timing of a real head unit.** The tool follows the order and the rough gaps of one recorded car. It reads the video as fast as the laptop can. A real head unit decodes each frame and can read more slowly.
- **Other cars.** The tool speaks only the JSON (5A5A) format of QDLink. It does not speak the older `!BIN` format or CarbitLink.
- **A real pulled cable.** The 5 V line stays up during a port reset, so the phone keeps charging.
- **The limit of ticket 158.** The 10 s limit of `late-answer` is a guess. The tool copies what the car did once. It does not explain why.
- **A late start of the app.** `late-answer` decides on the car's side that a start is late. It cannot make the app start late. On an unlocked phone the app starts in about 1 s. Only Android can hold the app's start back, and it does so on a locked phone.

A change to `link/`, `aa/`, `video/` or `wireless/` still needs a test on a real head unit before a release.

## The files

| File | Content |
|------|---------|
| `tools/fake_car/frames.py` | The wire format: 5A5A frames, the phone's AppStatus block, the video header, touch messages. |
| `tools/fake_car/car.py` | The car: the start sequence, the heartbeat, the scenarios. It has no USB code. |
| `tools/fake_car/report.py` | The numbers and the text of the report. |
| `tools/fake_car/usb.py` | USB: the AOA requests 51, 52 and 53, and the two bulk endpoints, through `libusb-1.0`. |
| `tools/fake_car/cli.py` | The command line. |
| `tools/fake_car/tests/` | Unit tests. A made-up phone on a made-up pipe stands in for USB. |

Run the tests with no phone:

```bash
python3 -m unittest discover -s tools/fake_car/tests -v
```

CI runs them in the `release-checks` workflow.

[AgDR-0025](agdr/AgDR-0025-fake-car-test-tool.md) records why the tool is built this way.
