# Check the car screen on an emulator at GitHub

**Ticket**: #252, for the steps of #240. #260 added Home, the song card, the bar and three more groups. #257 added a call and two more groups. #263 added Settings and one more group. #261 added the speed and the trip, and one more group.
**Date**: 2026-12-28
**Status**: accepted (PR for #252)

## Context

- The new car screen (#240) needs checks on a real Android system: the pictures of each page, touches, and no break in the video when a page opens. Until now they ran by hand on one laptop, from files that were not in the repository.
- Each run needs about 4 GB of free memory there, and a pull request does not show if the checks still pass.
- GitHub's machines are free for a public repository. The emulator needs `/dev/kvm` there, the processor's help for virtual machines. Without it, the emulator is too slow.
- The runner's normal user cannot open `/dev/kvm`. A probe on `ubuntu-24.04` showed `crw-rw---- root kvm`, and the user is not in the group `kvm`.

## Options Considered

### Where the checks run

| Option | For | Against |
|--------|-----|---------|
| **An emulator at GitHub** | Runs by itself for each pull request, needs nothing of the owner's laptop. | Slow, and its speed changes. No graphics card. |
| The laptop, by hand | A person sees the result at once. | Takes the memory that the owner needs, and is easily forgotten. |
| Real phones at a paid service | Real phones. | Costs money, needs a secret, and sends the app to another company. |

### How the emulator gets `/dev/kvm`

| Option | For | Against |
|--------|-----|---------|
| A step as root on the machine that opens the device for every user | GitHub's own advice, short. | A root step in a workflow was not wanted. It changes the whole machine. |
| **A job container that gets this device** | A documented setting of GitHub Actions (`options: --device`). Our steps change nothing on the machine. | A second job, and the user inside the container is root. GitHub also gives it the Docker socket of the machine. `harden-runner` does not support container jobs. |
| A container that a step starts with `docker run --device /dev/kvm` | It gets no Docker socket, and `harden-runner` could stay in the job. | Not tried. All emulator steps then go into one script, and we hand over the files and stop the container ourselves. |
| No virtual machine help | No rights at all. | Too slow for the checks. |

### Who starts the emulator

| Option | For | Against |
|--------|-----|---------|
| **Plain steps with Google's own tools** | No new outside part. About 30 lines that we can read. | We keep them up to date ourselves. |
| A ready-made emulator action | Shorter. | One more outside part with its own updates. It also expects a machine where `/dev/kvm` is open. |

### Which Android

| Option | For | Against |
|--------|-----|---------|
| **Android 16, the plain image** | The app's `targetSdk`. The image has no Google apps, so nothing updates itself during the checks, and the download is 0.8 GB. | No Android Auto. The program plays that part anyway. |
| Android 16 with Google's apps | Closer to a phone. | 1.9 GB, and the apps work in the background after each start. |
| Android 10 as a second one | The oldest version that the app supports. #241 had a fault only there. | Twice the machines. It can come later. |

### How the sections share the machines

| Option | For | Against |
|--------|-----|---------|
| One machine for all | Simple. | One run took up to 9 min 33 s of its 12 minutes, and each step of #240 brings new sections. |
| **Some groups at the same time: named ones, and "all the others"** | Each group is short. A new section always runs, because it is in "all the others" until somebody moves it. | An emulator to start for each group. |
| A named list for each group | Easy to read. | A section that is in no list never runs, and nobody sees it. |

## Decision

1. The check program is in `app/src/androidTest/`. It uses only `android.app.Instrumentation`, no test library. Each section is one file and one line in `CarScreenChecks.kt`.
2. The workflow `car-screen.yml` builds both APKs once, like Android CI does. The emulator jobs get them, run in a container, and have no Gradle. The last job, "Car screen", gives the pull request one answer: it is green only when every group passed. Android CI compiles the check program for every change, so a rename in the app cannot break it unseen.
3. **The container** is `eclipse-temurin:17-jdk-noble` with a fixed digest. We add only `/dev/kvm`: no `--privileged`, no added capability. **The user inside the container is root, and the container is no wall.** GitHub gives every job container the Docker socket of the machine, so root in it can take over the machine. The normal user of our other jobs can do that too, because it is in the group `docker`. The machine holds no secret, the token can only read, and GitHub deletes the machine after the job.
4. The emulator jobs have no `harden-runner`, because that action does not support container jobs. They have `contents: read`, no secret and no saved token. The build job has `harden-runner`. The last job runs one short step of our own, has no rights and downloads nothing.
5. **A green check means that the program reached its end and that nothing failed.** `am instrument` ends with status 0 also after a crash. So the program writes a last line with its numbers of PASS and FAIL, and `car_screen_result.py` compares them with the lines in the output. No last line, other numbers, no PASS or one FAIL: the job fails.
6. The script works only on an emulator, because the checks change the clock and the language and remove the app first.
7. The pictures stay for 14 days as a download, with one sheet for each screen size. Everybody can download them, so they hold only made-up data.
8. The check is not required. A pull request that does not touch the car screen does not start it, and a required check that never starts would block the merge.
9. **Nine groups.** `pages` runs pages, cover, encoder, language and touch. `home`, `song`, `bar`, `call`, `callpictures`, `settings` and `speed` run the one section with their name. `rest` runs every section that is in no other group: today only rate, so the next steps of #240 have room. One red group does not stop the other one. A run by hand with named sections uses one machine.
10. The Gradle cache is the one of Android CI, read only. The check program adds no library, so this workflow saves nothing of its own.

## Consequences

- The container costs about 35 seconds: 7 s to start it, 11 s for the packages, and the rest for the hand-over of the APKs. The groups start at the same time, so they do not add up.
- On one machine, a run took 9 min 41 s, and the next one 11 min 45 s, so the speed of the machines changes by a fifth. In the first run, the emulator was ready after 40 s, and the sections took: rate 118 s, pages 83 s, cover 72 s, encoder 36 s, language 25 s, touch 12 s. With the first five groups, one run took: bar 252 s, pages 202 s, home 191 s, rate 125 s, song 116 s.
- A run stops after 20 minutes of work: 8 for the build, 11 for the groups and 1 for the last job. The wait for a free machine comes on top.
- The program has 400 s at GitHub. The job ends after 11 minutes (660 s), and the logs and the pictures of a hang stay only when the program ends before that. In all runs so far, the program started 87 to 211 s after its job, so it ended in time. This is no guarantee, because the script gives the emulator up to 300 s. When the program starts later than about 250 s, a hang loses `logcat.txt` and the pictures. Change both limits together.
- Before the bar had its own group, rate and bar together took 397 s of the 400 s. When `rest` gets too long, give a section its own group: its name goes into the matrix and into `OWN_GROUP` in the workflow.
- The emulator reaches about 16 pictures per second, not 30. So a limit for a time or a rate must be wide. The rate check fails only below 70 % of the old car screen. A smaller loss shows only on a phone.
- Google's tools (`cmdline-tools`) have a fixed version and a checksum. The emulator and the Android image are always the newest ones, because `sdkmanager` offers no older ones. An update there can break the check with no change in our code.
- Dependabot keeps the actions current. The digest of the container and the version of `cmdline-tools` need an update by hand.
- Without `harden-runner`, nobody records which servers the emulator jobs talk to. They get no secret that they could lose.
- A car, a real phone, Android Auto itself, the real decoder and Android 10 to 15 are not covered. `docs/building.md` says how to run the checks on a computer, also with another Android image.

## Evidence

- [The first full run](https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/runs/52346220515): 71 checks passed in all six sections, on one machine.
- [A run where only the group `rest` was broken on purpose](https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/runs/52360642688): `rest` failed, `pages` passed, and "Car screen" failed.
- [A run that was broken on purpose](https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/runs/52348186231), with one job for each case. It is from before the split into two groups. Every job failed, for the right reason:

  | What was broken | What the job said |
  |---|---|
  | One check fails | The FAIL line |
  | The app crashes | "The app crashed" and "The program did not reach its end" |
  | The program hangs | "The program was stopped after 60 s" (400 s in a normal run) |
  | The program ends too early, with no error | "The program did not reach its end" |
  | The emulator does not start | "The emulator did not start in 60 s" (300 s in a normal run) |

- [A run with two faults on purpose](https://github.com/MohammedEl-sayedAhmed/Hopscreen/actions/runs/52389396105), on a branch that is removed again. The other three groups passed.
  - The app wrote each message with a song into its logs, as text. The section `song` found the title, the artist, the album and the cover in the app's log and in the system log.
  - Home covered the video while it drew for the first time. The section `home` saw it in 1 of 13 pictures.

GitHub deletes the logs of a run after some time.

## Artifacts

- Issues #252 and #240
- `app/src/androidTest/`, `.github/workflows/car-screen.yml`
- `.github/scripts/car_screen_checks.sh`, `car_screen_result.py` and its tests
- `docs/building.md`, "Check the car screen"
