#!/usr/bin/env bash
# Runs the car screen checks (app/src/androidTest, AgDR-0030) on an emulator that was started before, and copies the
# result to a folder: checks.log, logcat.txt and the pictures. The exit status is 0 only when the program ran to its
# end and nothing failed.
#
#   .github/scripts/car_screen_checks.sh OUT_DIR [SECTIONS]
#
# SECTIONS is a list such as "pages,touch". "except:pages,touch" runs all the others. Without it, all sections run.
# SERIAL names the emulator (emulator-5554).
# Build both APKs first: ./gradlew assembleGithubDebug assembleGithubDebugAndroidTest
#
# The checks change the clock and the language of the device and remove Hopscreen from it. So the script works only on
# an emulator.
set -euo pipefail

out=${1:?"usage: car_screen_checks.sh OUT_DIR [SECTIONS]"}
sections=${2:-}
serial=${SERIAL:-emulator-5554}
boot_seconds=${BOOT_SECONDS:-300}
run_seconds=${RUN_SECONDS:-600}
app=io.github.mohammedelsayedahmed.hopscreen
here=$(cd "$(dirname "$0")" && pwd)
apks=$here/../../app/build/outputs/apk

stop() { echo "FAIL $1"; exit 1; }

[[ $serial =~ ^emulator-[0-9]+$ ]] || { echo "\"$serial\" is not an emulator. These checks never run on a phone."; exit 2; }
[[ $sections =~ ^(except:)?[a-z,]*$ ]] || { echo "\"$sections\" is not a list of sections."; exit 2; }
mkdir -p "$out"
rm -rf "$out/checks.log" "$out/logcat.txt" "$out/car-screen"

# Each call has a time limit, because adb waits forever for an emulator that is gone.
device() { timeout 120 adb -s "$serial" "$@"; }

echo "Waiting for Android"
end=$((SECONDS + boot_seconds))
until [ "$(timeout 10 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do
  [ "$SECONDS" -lt "$end" ] || stop "the emulator did not start in $boot_seconds s"
  sleep 3
done
# A new Android works in the background for a while, and the pictures would come late.
for _ in $(seq 1 20); do
  load=$(device shell cat /proc/loadavg | cut -d. -f1)
  [ "$load" -ge 4 ] || break
  sleep 3
done
echo "Android $(device shell getprop ro.build.version.release), load $load, after $SECONDS s"

device shell cmd connectivity airplane-mode enable
device shell settings put global animator_duration_scale 0
device shell settings put global auto_time 0
device shell settings put global hide_error_dialogs 1
# The program sets the language of the phone, and Android has no public way for that.
device shell settings put global hidden_api_policy 1

device uninstall "$app" >/dev/null 2>&1 || true
device install "$apks/github/debug/app-github-debug.apk" || stop "the app was not installed"
device install -r "$apks/androidTest/github/debug/app-github-debug-androidTest.apk" || stop "the check program was not installed"
device logcat -G 16M
device logcat -c

arguments=(-w)
case $sections in
  "") ;;
  except:*) arguments+=(-e except "${sections#except:}") ;;
  *) arguments+=(-e only "$sections") ;;
esac
status=0
timeout "$run_seconds" adb -s "$serial" shell am instrument "${arguments[@]}" \
  "$app.test/$app.carscreen.CarScreenChecks" 2>&1 | tee "$out/checks.log" || status=$?
[ "$status" -ne 124 ] || echo "FAIL the program was stopped after $run_seconds s" | tee -a "$out/checks.log"

# What the run left behind, also after a failure
device logcat -d > "$out/logcat.txt" || echo "no logcat"
device exec-out run-as "$app" tar -cf - -C files car-screen | tar -xf - -C "$out" || echo "no pictures"

python3 "$here/car_screen_result.py" "$out/checks.log"
