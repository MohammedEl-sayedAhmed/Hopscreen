# A fake car in Python on the laptop, with its tests in the release checks

**Ticket**: #203
**Date**: 2026-12-24
**Status**: accepted (PR for #203)

## Context

- Every check of the USB car link needs a real car today (#203). #158 shows only with a real USB host.
- Toward the car, the phone is the USB accessory. A test tool must be the USB host, and it must send the Android Open Accessory (AOA) requests 51, 52 and 53.
- The repo already has Python scripts in `.github/scripts/`. Their offline unit tests run in `release-checks.yml` on every pull request (AgDR-0007). CI installs no Python package, and the repo has no Python dependency list.
- The laptop has the shared library `libusb-1.0`. It has no `pyusb`.
- The drive logs show the order and the gaps of the car's messages. They also hold the identity of a car and a phone, so they stay out of the repo.
- The app's unit tests already replay the car's commands into `QdTransport` with made-up values (`QdRecordedDriveReplayTest`). They cannot reach the USB layer, Android's accessory start or the encoder.

## Options Considered

### What plays the car

| Option | For | Against |
|--------|-----|---------|
| **A command-line tool on a Linux laptop** | Needs only the laptop and the cable that the developer already uses for `adb`. Runs from a script, so a scenario is one command. | Linux only. The laptop is not a head unit: it reads faster, and it has no Bluetooth side. |
| An Android app on a second phone, as the USB host | Close to a head unit in size and power. | Needs a second phone and a host cable. It is a second app to build, install and keep in step. |
| A tool in Kotlin on the JVM that shares `QdFrames` with the app | One copy of the frame code. | A tool that shares the code under test repeats its faults. It also needs a USB library for the JVM and a new Gradle module. |

### How the tool reaches USB

| Option | For | Against |
|--------|-----|---------|
| **`libusb-1.0` through `ctypes`, device list from sysfs** | No Python package. `libusb-1.0` is on most Linux desktops. The tool binds 14 functions. | The bindings are written by hand. A wrong argument type would show only on a real device. |
| `pyusb` | Ready bindings. | A pip package. The repo would get its first Python dependency list, and dependency review would have to cover it. |
| usbfs `ioctl` calls with no library | No library at all. | The request numbers and the structures are per architecture, and written by hand. |

### How the protocol code is tested

| Option | For | Against |
|--------|-----|---------|
| **The car takes its pipe and its clock from outside. The tests give it a made-up phone on a made-up pipe.** | The tests need no USB device and no real time, so they run in CI. A 45 s scenario takes milliseconds. | The made-up phone is a second model of the app's wire behaviour. It can drift from the app. |
| Tests against a real phone only | Tests the real thing. | CI has no phone. |
| Replay of a recorded drive | The real car's bytes. | The recordings hold a car's identity. |

### Where the tests run in CI

| Option | For | Against |
|--------|-----|---------|
| **One more step in the `release-checks` job** | The job already runs offline Python tests on every pull request, with no setup step. No new workflow and no new check to manage. | The workflow's name speaks of releases, and the fake car is a test tool. |
| A new workflow | A name that fits. | One more workflow with its own hardening, pins and concurrency rules, for one command. |
| A step in `android-ci.yml` | Next to the app's unit tests. | That job takes minutes and needs the Android SDK. A Python fault would show late. |

## Decision

1. The fake car is a Python 3 tool in `tools/fake_car/`, with the standard library only. It runs on Linux.
2. It reaches USB through `libusb-1.0` with `ctypes`. It reads the device list from sysfs, so it can find the phone by its serial with no USB request.
3. The protocol code (`frames.py`, `car.py`, `report.py`) has no USB code. `usb.py` holds all of it. The car takes a pipe and a clock from outside.
4. The unit tests run the car against a made-up phone (`tests/fake_phone.py`). The made-up phone follows the wire behaviour of `QdTransport`.
5. Every car value in the tool and in its tests is made up. The shapes (key names, key order, frame headers, gaps) come from the drive logs.
6. `release-checks.yml` gets one step: `python3 -m unittest discover -s tools/fake_car/tests -v`.

## Consequences

- A change to the QDLink wire format in `link/QdTransport.kt` must also reach `tools/fake_car/frames.py` and `tests/fake_phone.py`. The app's tests do not fail when the tool is out of step.
- The tool cannot replace a drive. `docs/fake-car.md` lists what it cannot prove.
- The `ctypes` bindings have no test in CI. They are tested by a run against a real phone.
- CodeQL does not scan Python in this repo, so it does not scan the tool.
- On 2026-12-24, `release-checks` is not a required check. A red fake car test shows on the pull request, and it does not block the merge.

## Artifacts

- Issue #203
- `tools/fake_car/`, `docs/fake-car.md`
- `.github/workflows/release-checks.yml`
